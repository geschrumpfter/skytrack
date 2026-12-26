package de.eldin.skytrack.gui;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;
import org.slf4j.LoggerFactory;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Collects draw commands and shows them as one texture. A background thread repaints the texture,
 * and only when the commands differ from the last ones: an unchanged HUD costs one quad per frame,
 * a changed one the upload of a finished picture.
 */
public final class Canvas {
    private static final ExecutorService PAINTER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "skytrack-painter");
        t.setDaemon(true);
        return t;
    });

    private record Item(ItemStack stack, float x, float y, float scale, float[] clip) {}

    /** One picture: what to paint and where its items go. */
    private record Picture(List<Painter.Cmd> cmds, List<Item> items, float scale, int width, int height) {
        boolean sameLook(Picture o) {
            return o != null && scale == o.scale && width == o.width && height == o.height && cmds.equals(o.cmds);
        }
    }

    private final Identifier id;
    private List<Painter.Cmd> cmds = new ArrayList<>();
    private List<Item> items = new ArrayList<>();
    private float[] clip;
    private float originX, originY, scale;
    private int width, height;

    private Picture requested, shown;
    private DynamicTexture texture;
    private int textureWidth, textureHeight;

    // Owned by the painter while painting is true, by the render thread otherwise
    private volatile boolean painting;
    private BufferedImage image;
    private int[] finished;
    private BitSet changedRows;

    public static void warmUp() {
        System.setProperty("java.awt.headless", "true");
        Graphics2D g = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB).createGraphics();
        List<Painter.Cmd> texts = new ArrayList<>();
        for (int weight = 0; weight < 4; weight++) texts.add(new Painter.Cmd(Painter.Op.TEXT, 0, 8, 8, weight, 0, -1, "0Aa"));
        Painter.paint(g, texts, 1f);
        g.dispose();
    }

    public Canvas(String name) {
        id = Identifier.fromNamespaceAndPath("skytrack", "canvas/" + name);
    }

    /** Starts a new picture: area in own units, scale = screen pixels per unit. */
    public void begin(float x, float y, float w, float h, float scale) {
        cmds = new ArrayList<>(cmds.size() + 16);
        items = new ArrayList<>();
        clip = null;
        originX = x;
        originY = y;
        this.scale = scale;
        width = Math.max(1, (int) Math.ceil(w * scale));
        height = Math.max(1, (int) Math.ceil(h * scale));
    }

    private void add(Painter.Op op, float a, float b, float c, float d, float e, int color, String text) {
        cmds.add(new Painter.Cmd(op, a - originX, b - originY, c, d, e, color, text));
    }

    public void fill(float x0, float y0, float x1, float y1, int color) {
        add(Painter.Op.FILL, x0, y0, x1 - x0, y1 - y0, 0, color, null);
    }

    public void round(float x, float y, float w, float h, float r, int color) {
        if (w > 0 && h > 0) add(Painter.Op.ROUND, x, y, w, h, Math.min(r, Math.min(w, h) / 2), color, null);
    }

    public void outline(float x, float y, float w, float h, float r, int color) {
        if (w > 0 && h > 0) add(Painter.Op.OUTLINE, x, y, w, h, Math.min(r, Math.min(w, h) / 2), color, null);
    }

    public void arc(float cx, float cy, float radius, float thickness, float turn, int color) {
        add(Painter.Op.ARC, cx, cy, radius, thickness, turn, color, null);
    }

    public void ghost(float x, float y, float size, int color) {
        add(Painter.Op.GHOST, x, y, size, 0, 0, color, null);
    }

    public void potion(float x, float y, float size, int color) {
        add(Painter.Op.POTION, x, y, size, 0, 0, color, null);
    }

    public void check(float x, float y, float size, int color) {
        add(Painter.Op.CHECK, x, y, size, 0, 0, color, null);
    }

    public void cookie(float x, float y, float size, int color) {
        add(Painter.Op.COOKIE, x, y, size, 0, 0, color, null);
    }

    public void text(String text, float x, float baseline, float size, int weight, int color) {
        if (!text.isEmpty()) add(Painter.Op.TEXT, x, baseline, size, weight, 0, color, text);
    }

    public void textRight(String text, float right, float baseline, float size, int weight, int color) {
        text(text, right - Painter.width(text, size, weight), baseline, size, weight, color);
    }

    public void textCenter(String text, float center, float baseline, float size, int weight, int color) {
        text(text, center - Painter.width(text, size, weight) / 2, baseline, size, weight, color);
    }

    public void item(ItemStack stack, float x, float y, float itemScale) {
        items.add(new Item(stack, x - originX, y - originY, itemScale, clip));
    }

    public void enableScissor(int x0, int y0, int x1, int y1) {
        clip = new float[]{x0 - originX, y0 - originY, x1 - originX, y1 - originY};
        add(Painter.Op.CLIP, x0, y0, x1 - x0, y1 - y0, 0, 0, null);
    }

    public void disableScissor() {
        clip = null;
        add(Painter.Op.UNCLIP, 0, 0, 0, 0, 0, 0, null);
    }

    /** Draws the picture with its top left corner at the given screen pixel. */
    public void show(GuiGraphicsExtractor g, int pixelX, int pixelY) {
        if (!painting) {
            if (requested != shown) upload();
            Picture next = new Picture(cmds, items, scale, width, height);
            if (next.sameLook(shown)) {
                shown = requested = next;
            } else {
                requested = next;
                painting = true;
                PAINTER.execute(() -> paint(next));
            }
        }
        if (shown == null) return;

        float toGui = 1f / Minecraft.getInstance().getWindow().getGuiScale();
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(toGui, toGui);
        g.blit(RenderPipelines.GUI_TEXTURED, id, pixelX, pixelY, 0f, 0f, shown.width, shown.height, textureWidth, textureHeight);
        pose.popMatrix();

        for (Item item : shown.items) {
            if (item.clip != null) {
                float k = shown.scale * toGui, x = pixelX * toGui, y = pixelY * toGui;
                g.enableScissor(Math.round(x + item.clip[0] * k), Math.round(y + item.clip[1] * k),
                        Math.round(x + item.clip[2] * k), Math.round(y + item.clip[3] * k));
            }
            pose.pushMatrix();
            pose.translate((pixelX + item.x * shown.scale) * toGui, (pixelY + item.y * shown.scale) * toGui);
            pose.scale(item.scale * shown.scale * toGui, item.scale * shown.scale * toGui);
            g.item(item.stack, 0, 0);
            pose.popMatrix();
            if (item.clip != null) g.disableScissor();
        }
    }

    /** Painter thread. */
    private void paint(Picture p) {
        try {
            boolean all = image == null || image.getWidth() < p.width || image.getHeight() < p.height;
            if (all) {
                image = new BufferedImage((p.width + 127) / 128 * 128, (p.height + 127) / 128 * 128, BufferedImage.TYPE_INT_ARGB);
                finished = new int[image.getWidth() * image.getHeight()];
            }
            int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            Arrays.fill(pixels, 0);
            Graphics2D g = image.createGraphics();
            Painter.paint(g, p.cmds, p.scale);
            g.dispose();

            int w = image.getWidth();
            changedRows = new BitSet(image.getHeight());
            for (int from = 0, y = 0; from < pixels.length; from += w, y++) {
                if (!all && Arrays.equals(pixels, from, from + w, finished, from, from + w)) continue;
                changedRows.set(y);
                System.arraycopy(pixels, from, finished, from, w);
            }
        } catch (RuntimeException | LinkageError e) {
            changedRows = new BitSet();
            LoggerFactory.getLogger("skytrack").error("SkyTrack could not paint " + id, e);
        } finally {
            painting = false;
        }
    }

    /** Render thread: takes over the finished picture. */
    private void upload() {
        if (image == null) return;
        int w = image.getWidth(), h = image.getHeight();
        if (texture == null || w != textureWidth || h != textureHeight) {
            texture = new DynamicTexture("SkyTrack canvas", w, h, true);
            textureWidth = w;
            textureHeight = h;
            // Replaces and closes the previous texture with this id
            Minecraft.getInstance().getTextureManager().register(id, texture);
        }
        NativeImage target = texture.getPixels();
        for (int y = changedRows.nextSetBit(0); y >= 0; y = changedRows.nextSetBit(y + 1)) {
            for (int x = 0, i = y * w; x < w; x++, i++) target.setPixel(x, y, finished[i]);
        }
        if (!changedRows.isEmpty()) texture.upload();
        shown = requested;
    }
}
