package de.eldin.skytrack.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import de.eldin.skytrack.config.SkyTrackConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Blurs the world behind a rounded panel: copies the finished world image once per frame, then a
 * small shader samples it inside the panel only.
 *
 * <p>The rendering backend is reached by name, so a changed method turns the blur off instead of
 * crashing the game.
 */
public final class GlassBlur {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final String RP = "com.mojang.renderpearl.api.";
    private static final Map<String, Method> METHODS = new HashMap<>();

    private static SkyTrackConfig config;
    private static RenderPipeline pipeline;
    private static Object texture, view, retired, retiredView;
    private static int width, height, goodFrames;
    private static boolean wanted;

    private GlassBlur() {}

    /** Must run while the game starts, so the shader is compiled with all others. */
    public static void init(SkyTrackConfig cfg) {
        config = cfg;
        if (config.blurBackground && !config.blurProven) {
            // Until the blur has worked once: if the game ends without a proper shutdown, leave it off
            if (config.blurStarting) {
                LOGGER.warn("SkyTrack background blur switched off after an unfinished start");
                config.blurBackground = false;
            }
            config.blurStarting = config.blurBackground;
            config.flush();
        }
        if (!config.blurBackground) return;
        try {
            Class<?> pipelines = Class.forName("net.minecraft.client.renderer.RenderPipelines");
            Object snippet = field(pipelines, "GUI_SNIPPET");
            Object snippets = Array.newInstance(snippet.getClass(), 1);
            Array.set(snippets, 0, snippet);
            Object b = callStatic(RenderPipeline.class, "builder", snippets);
            b = call(b, "withLocation", Identifier.fromNamespaceAndPath("skytrack", "pipeline/glass"));
            b = call(b, "withVertexShader", "core/position_color");
            b = call(b, "withFragmentShader", Identifier.fromNamespaceAndPath("skytrack", "core/glass"));
            b = call(b, "withBindGroupLayout", field(Class.forName("net.minecraft.client.renderer.BindGroupLayouts"), "SAMPLER0"));
            b = call(b, "withVertexBinding", 0, field(Class.forName("com.mojang.blaze3d.vertex.DefaultVertexFormat"), "POSITION_COLOR"));
            b = call(b, "withPrimitiveTopology", field(Class.forName(RP + "pipeline.PrimitiveTopology"), "QUADS"));
            pipeline = (RenderPipeline) callStatic(pipelines, "register", call(b, "build"));
        } catch (Throwable t) {
            off(t);
        }
    }

    public static boolean active() {
        return pipeline != null && config.blurBackground;
    }

    /** Called when the world is drawn and the GUI is not. */
    public static void copyWorld() {
        if (!wanted || pipeline == null) return;
        wanted = false;
        try {
            Object target = call(Minecraft.getInstance().gameRenderer, "mainRenderTarget");
            if ((int) field(target, "width") != width || (int) field(target, "height") != height) return;
            Object encoder = call(device(), "createCommandEncoder");
            call(encoder, "copyTextureToTexture", call(target, "getColorTexture"), texture, 0, 0, 0, 0, 0, width, height);
            if (retired != null) {
                call(retiredView, "close");
                call(retired, "close");
                retired = null;
            }
            if (goodFrames < 200 && ++goodFrames == 200) {
                config.blurStarting = false;
                config.blurProven = true;
                config.save();
            }
        } catch (Throwable t) {
            off(t);
        }
    }

    /** Area in GUI pixels, corner and strength in screen pixels. */
    public static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h, int corner, int strength) {
        if (!active()) return;
        try {
            Object target = call(Minecraft.getInstance().gameRenderer, "mainRenderTarget");
            int tw = (int) field(target, "width"), th = (int) field(target, "height");
            if (texture == null || tw != width || th != height) {
                if (texture != null && retired == null) {
                    retired = texture;
                    retiredView = view;
                }
                Class<?> gpuTexture = Class.forName(RP + "textures.GpuTexture");
                int usage = (int) field(gpuTexture, "USAGE_TEXTURE_BINDING") | (int) field(gpuTexture, "USAGE_COPY_DST");
                texture = call(device(), "createTexture", "SkyTrack blur", usage,
                        field(Class.forName(RP + "GpuFormat"), "RGBA8_UNORM"), tw, th, 1, 1);
                view = call(device(), "createTextureView", texture);
                width = tw;
                height = th;
            }
            Object samplers = callStatic(Class.forName("com.mojang.blaze3d.systems.RenderSystem"), "getSamplerCache");
            Object sampler = call(samplers, "getClampToEdge", field(Class.forName(RP + "textures.FilterMode"), "LINEAR"));
            TextureSetup setup = (TextureSetup) callStatic(TextureSetup.class, "singleTexture", view, sampler);
            call(field(g, "guiRenderState"), "addGuiElement",
                    new Panel(pipeline, setup, x, y, w, h, Math.min(255, corner), Math.min(255, strength)));
            wanted = true;
        } catch (Throwable t) {
            off(t);
        }
    }

    private record Panel(RenderPipeline pipeline, TextureSetup textureSetup, float x, float y, float w, float h,
                         int corner, int strength) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            vertex(vertices, 0, 0);
            vertex(vertices, 0, 1);
            vertex(vertices, 1, 1);
            vertex(vertices, 1, 0);
        }

        private void vertex(VertexConsumer vertices, int right, int bottom) {
            vertices.addVertex(x + w * right, y + h * bottom, 0f)
                    .setColor(corner << 24 | right * 255 << 16 | bottom * 255 << 8 | strength);
        }

        @Override
        public ScreenRectangle scissorArea() {
            return null;
        }

        @Override
        public ScreenRectangle bounds() {
            return new ScreenRectangle((int) x, (int) y, (int) Math.ceil(w) + 1, (int) Math.ceil(h) + 1);
        }
    }

    private static void off(Throwable t) {
        LOGGER.warn("SkyTrack background blur is not available, using a solid background", t);
        pipeline = null;
        wanted = false;
        config.blurStarting = false;
        config.save();
    }

    private static Object device() throws ReflectiveOperationException {
        return callStatic(Class.forName("com.mojang.blaze3d.systems.RenderSystem"), "getDevice");
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Class<?> type = owner instanceof Class<?> c ? c : owner.getClass();
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.getName().equals(name)) continue;
                f.setAccessible(true);
                return f.get(owner instanceof Class<?> ? null : owner);
            }
        }
        return type.getField(name).get(null);
    }

    private static Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        return invoke(target.getClass(), target, name, args);
    }

    private static Object callStatic(Class<?> type, String name, Object... args) throws ReflectiveOperationException {
        return invoke(type, null, name, args);
    }

    private static Object invoke(Class<?> type, Object target, String name, Object[] args) throws ReflectiveOperationException {
        StringBuilder key = new StringBuilder(type.getName()).append('#').append(name);
        for (Object a : args) key.append(',').append(a.getClass().getName());
        Method m = METHODS.get(key.toString());
        if (m == null) {
            m = find(type, name, args);
            if (m == null) throw new NoSuchMethodException(key.toString());
            m.setAccessible(true);
            METHODS.put(key.toString(), m);
        }
        return m.invoke(target, args);
    }

    private static Method find(Class<?> type, String name, Object[] args) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) if (fits(m, name, args)) return m;
        }
        for (Method m : type.getMethods()) if (fits(m, name, args)) return m;
        return null;
    }

    private static boolean fits(Method m, String name, Object[] args) {
        Class<?>[] types = m.getParameterTypes();
        if (!m.getName().equals(name) || types.length != args.length || m.isBridge()) return false;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == int.class ? !(args[i] instanceof Integer) : !types[i].isInstance(args[i])) return false;
        }
        return true;
    }
}
