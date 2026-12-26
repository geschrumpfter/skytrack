package de.eldin.skytrack.hit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The marks around the crosshair: a small X for a hit, a longer one with a ring for a crit, and a red X
 * with blood for a kill. Lengths are in units of 1/360 of the screen height.
 */
public final class HitMarker {
    static final double HIT_MS = 220, CRIT_MS = 250, KILL_MS = 750, STREAK_MS = 1200;
    /** A kill within this time counts for the streak. */
    static final double STREAK_WINDOW_MS = 3000;
    private static final int KILL_RED = 0x960F1E, BLOOD = 0xFF1428, SHADOW = 0x140508;
    private static final float DIAGONAL = (float) Math.sqrt(2);
    private static final int FINE = 32; // fill() only takes whole numbers

    private record Drop(float vx, float vy, float size) {}

    private final Random random = new Random();
    private final List<Drop> blood = new ArrayList<>();
    private double hitAt = -1e9, killAt = -1e9;
    private boolean crit;
    private int streak;

    public static double now() {
        return System.nanoTime() / 1e6;
    }

    public void hit(boolean crit, double now) {
        this.crit = crit;
        hitAt = now;
    }

    public void kill(double now) {
        streak = now - killAt <= STREAK_WINDOW_MS ? streak + 1 : 1;
        killAt = now;
        blood.clear();
        for (int i = 0; i < 18; i++) {
            double angle = random.nextDouble() * Math.PI * 2, speed = 12 + random.nextDouble() * 95;
            blood.add(new Drop((float) (Math.cos(angle) * speed), (float) (Math.sin(angle) * speed), 1f + random.nextFloat() * 1.6f));
        }
    }

    public int streak() {
        return streak;
    }

    /** Center and unit are in GUI pixels. */
    public void draw(GuiGraphicsExtractor g, HitConfig config, float x, float y, float unit, double now) {
        float u = unit * config.markerSize / 3f;
        double killAge = now - killAt, hitAge = now - hitAt;
        if (config.killMarker && killAge < KILL_MS) drawKill(g, x, y, u, (float) killAge);
        if (config.hitmarker && hitAge < (crit ? CRIT_MS : HIT_MS)) drawHit(g, config, x, y, u, (float) hitAge);
        if (config.killMarker && config.killStreak && streak > 1 && killAge < STREAK_MS) {
            float t = (float) (killAge / STREAK_MS);
            int color = color(BLOOD, 1f - t * t * t);
            if (color >>> 24 < 8) return;
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x, y - 55f * u);
            // Pops in a bit larger
            float size = u * 1.25f * (1f + 0.35f * Math.max(0f, 1f - (float) killAge / 120f));
            pose.scale(size, size);
            g.centeredText(Minecraft.getInstance().font, "x" + streak, 0, -4, color);
            pose.popMatrix();
        }
    }

    /** Stands in for the crosshair in the settings. */
    public static void crosshair(GuiGraphicsExtractor g, float x, float y, float unit) {
        box(g, x, y, 0f, -4f * unit, 4f * unit, -0.6f * unit, 0.6f * unit, 0xCCFFFFFF);
        box(g, x, y, 0f, -0.6f * unit, 0.6f * unit, -4f * unit, 4f * unit, 0xCCFFFFFF);
    }

    private void drawHit(GuiGraphicsExtractor g, HitConfig config, float x, float y, float u, float age) {
        float t = (float) (age / (crit ? CRIT_MS : HIT_MS)), out = 1f - (1f - t) * (1f - t), alpha = 1f - t * t;
        int rgb = crit ? config.critColor : config.hitColor;
        float from = crit ? 7f + 4.5f * out : 5.5f + 10f * out;
        float length = crit ? 9f + 4f * out : 6f;
        // The red X of a kill takes the place of the X, only the ring stays
        if (!config.killMarker || killAt < hitAt) cross(g, x, y, u, from, from + length, 1.5f, 0.55f, rgb, alpha);
        if (!crit) return;
        float radius = (8f + 36f * out) * u;
        int color = color(rgb, alpha), parts = 56;
        float half = (float) Math.tan(Math.PI / parts) * radius;
        for (int i = 0; i < parts; i++) {
            float angle = (float) (Math.PI * 2 * i / parts);
            // Pieces lie across the radius
            box(g, x, y, angle, radius - 0.6f * u, radius + 0.6f * u, -half, half, color);
        }
    }

    private void drawKill(GuiGraphicsExtractor g, float x, float y, float u, float age) {
        float t = (float) (age / KILL_MS), out = 1f - (float) Math.pow(1f - Math.min(1f, age / 300f), 3);
        float alpha = t < 0.45f ? 1f : 1f - (t - 0.45f) / 0.55f;
        cross(g, x, y, u, 1.5f + 5f * out, 17f + 5f * out, 2.8f, 0.8f, KILL_RED, alpha);
        float s = age / 1000f, moved = (1f - (float) Math.exp(-5f * s)) / 5f, wet = 1f - s / 0.6f;
        if (wet <= 0f) return;
        int color = color(BLOOD, Math.min(1f, wet * 1.5f));
        for (Drop d : blood) {
            float dx = x + d.vx * moved * u, dy = y + (d.vy * moved + 45f * s * s) * u, half = d.size * u * (0.6f + 0.4f * wet);
            box(g, dx, dy, 0f, -half, half, -half, half, color);
        }
    }

    /** Four diagonal lines with a dark edge; from and to are measured along one axis. */
    private static void cross(GuiGraphicsExtractor g, float x, float y, float u, float from, float to, float width, float edge, int rgb, float alpha) {
        int dark = color(SHADOW, alpha * 0.6f), bright = color(rgb, alpha);
        float a = from * DIAGONAL * u, b = to * DIAGONAL * u, half = width / 2 * u, e = edge * u;
        for (int i = 0; i < 4; i++) box(g, x, y, (float) (Math.PI / 4 + i * Math.PI / 2), a - e, b + e, -half - e, half + e, dark);
        for (int i = 0; i < 4; i++) box(g, x, y, (float) (Math.PI / 4 + i * Math.PI / 2), a, b, -half, half, bright);
    }

    private static void box(GuiGraphicsExtractor g, float x, float y, float angle, float x0, float x1, float y0, float y1, int color) {
        if (color >>> 24 < 4) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        if (angle != 0f) pose.rotate(angle);
        pose.scale(1f / FINE, 1f / FINE);
        g.fill(Math.round(x0 * FINE), Math.round(y0 * FINE), Math.round(x1 * FINE), Math.round(y1 * FINE), color);
        pose.popMatrix();
    }

    private static int color(int rgb, float alpha) {
        return Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f) << 24 | rgb & 0xFFFFFF;
    }
}
