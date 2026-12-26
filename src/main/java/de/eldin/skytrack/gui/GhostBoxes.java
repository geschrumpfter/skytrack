package de.eldin.skytrack.gui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import de.eldin.skytrack.SkyTrackClient;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Boxes around ghosts in The Mist. Only ghosts in line of sight get one, never through walls.
 *
 * <p>The submit method is called by name, so a change in Minecraft turns the boxes off instead of
 * crashing the game.
 */
public final class GhostBoxes {
    private static final double MAX_DISTANCE = 48.0;
    private static final int GREEN = 0x3DDC97, ORANGE = 0xFFA94D, RED = 0xFF5C5C;

    /** Edges relative to the camera. */
    private record Box(float x0, float y0, float z0, float x1, float y1, float z1, float line, int color) {}

    private static Set<Integer> visible = Set.of();
    private static int ticks;
    private static boolean broken;
    private static Method submit;
    private static Object renderType;

    private GhostBoxes() {}

    private static boolean active(Minecraft client) {
        return !broken && client.player != null && client.level != null
                && SkyTrackClient.getConfig().ghostBoxes && SkyTrackClient.getTracker().isInTheMist();
    }

    /** Checks the line of sight five times per second. */
    public static void tick(Minecraft client) {
        if (!active(client)) {
            visible = Set.of();
            return;
        }
        if (++ticks % 4 != 0) return;
        try {
            Set<Integer> seen = new HashSet<>();
            for (Entity e : client.level.entitiesForRendering()) {
                if (e instanceof Creeper c && c.isAlive() && client.player.hasLineOfSight(c)) seen.add(c.getId());
            }
            visible = seen;
        } catch (RuntimeException | LinkageError e) {
            off(e);
        }
    }

    public static void render(LevelRenderContext context) {
        if (visible.isEmpty()) return;
        try {
            Minecraft client = Minecraft.getInstance();
            if (!active(client)) return;
            List<Box> boxes = boxes(client, context.levelState().cameraRenderState.pos);
            if (boxes.isEmpty()) return;
            if (submit == null) prepare();
            Class<?> type = submit.getParameterTypes()[2];
            Object painter = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> "SkyTrack ghost boxes";
                    };
                }
                for (Object arg : args) if (arg instanceof VertexConsumer vertices) draw(vertices, boxes);
                return null;
            });
            submit.invoke(context.submitNodeCollector(), context.poseStack(), renderType, painter);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            off(e);
        }
    }

    private static void prepare() throws ReflectiveOperationException {
        renderType = Class.forName("net.minecraft.client.renderer.rendertype.RenderTypes").getMethod("debugFilledBox").invoke(null);
        for (Method m : Class.forName("net.minecraft.client.renderer.SubmitNodeCollector").getMethods()) {
            if (m.getName().equals("submitCustomGeometry") && m.getParameterCount() == 3 && m.getParameterTypes()[2].isInterface()) submit = m;
        }
        if (submit == null) throw new NoSuchMethodException("submitCustomGeometry");
    }

    private static List<Box> boxes(Minecraft client, Vec3 camera) {
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        List<Box> out = new ArrayList<>();
        for (Entity e : client.level.entitiesForRendering()) {
            if (!(e instanceof Creeper c) || !c.isAlive() || !visible.contains(c.getId())) continue;
            AABB box = c.getBoundingBox();
            Vec3 now = c.getPosition(partial);
            // From the last tick's position to the smooth one, then relative to the camera
            double dx = now.x - c.getX() - camera.x, dy = now.y - c.getY() - camera.y, dz = now.z - c.getZ() - camera.z;
            double distance = Math.sqrt(Math.pow(now.x - camera.x, 2) + Math.pow(now.y - camera.y, 2) + Math.pow(now.z - camera.z, 2));
            if (distance > MAX_DISTANCE) continue;
            out.add(new Box((float) (box.minX + dx), (float) (box.minY + dy), (float) (box.minZ + dz),
                    (float) (box.maxX + dx), (float) (box.maxY + dy), (float) (box.maxZ + dz),
                    // Thicker with distance, so the line looks the same everywhere
                    (float) Math.max(0.006, distance * 0.0022), color(c.getHealth(), c.getMaxHealth())));
        }
        return out;
    }

    static int color(float health, float max) {
        float share = max > 0f ? health / max : 1f;
        return share <= 0.2f ? RED : share <= 0.5f ? ORANGE : GREEN;
    }

    private static void draw(VertexConsumer v, List<Box> boxes) {
        for (Box b : boxes) {
            float t = b.line / 2;
            int line = 0xFF000000 | b.color, fill = 0x24000000 | b.color;
            cuboid(v, b.x0, b.y0, b.z0, b.x1, b.y1, b.z1, fill);
            for (int i = 0; i < 4; i++) {
                float x = (i & 1) == 0 ? b.x0 : b.x1, y = (i & 1) == 0 ? b.y0 : b.y1, z = (i & 2) == 0 ? b.z0 : b.z1, y2 = (i & 2) == 0 ? b.y0 : b.y1;
                cuboid(v, b.x0 - t, y - t, z - t, b.x1 + t, y + t, z + t, line);
                cuboid(v, x - t, b.y0 - t, z - t, x + t, b.y1 + t, z + t, line);
                cuboid(v, x - t, y2 - t, b.z0 - t, x + t, y2 + t, b.z1 + t, line);
            }
        }
    }

    private static void cuboid(VertexConsumer v, float x0, float y0, float z0, float x1, float y1, float z1, int color) {
        quad(v, color, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
        quad(v, color, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1);
        quad(v, color, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1);
        quad(v, color, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
        quad(v, color, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
        quad(v, color, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0);
    }

    private static void quad(VertexConsumer v, int color, float... p) {
        for (int i = 0; i < 12; i += 3) v.addVertex(p[i], p[i + 1], p[i + 2]).setColor(color);
    }

    private static void off(Throwable t) {
        broken = true;
        visible = Set.of();
        LoggerFactory.getLogger("skytrack").warn("SkyTrack ghost hitboxes are switched off after an error", t);
    }
}
