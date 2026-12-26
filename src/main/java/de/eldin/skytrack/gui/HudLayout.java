package de.eldin.skytrack.gui;

import de.eldin.skytrack.config.QuantityPosition;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.tracker.GhostTracker;
import de.eldin.skytrack.util.FormatUtil;

import java.util.ArrayList;
import java.util.List;

/** Lays out the profit HUD in its own units; the canvas scales them to the screen. */
final class HudLayout {
    static final float WIDTH = 208f;
    static final float CORNER = 13f;
    static final float BUTTON_H = 19f, BUTTON_GAP = 5f;

    private static final float PAD = 14f;
    private static final float ROW = 14.5f, CELL = 27f;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int LABEL = 0xFFA9BAB8;
    private static final int SOFT = 0xFFE3EBEA;
    private static final int ORANGE = 0xFFFF7D3C;
    private static final int GOLD = 0xFFFFB03A;
    private static final int RED = 0xFFFF6B6B;
    private static final int GREEN = 0xFF4BE3A0;
    private static final int TRACK = 0x40FFFFFF;
    private static final int LINE = 0x26FFFFFF;
    private static final int GLASS = 0xA8121B1C, SOLID = 0xEE141C1E;

    record Cell(String label, String value, int color, float bar) {}

    record Pet(String name, String level, float progress, String xpPerHour, String nextLevel, String maxLabel, String maxLevel) {}

    record Button(String text, int color, Runnable action) {}

    record Data(String subtitle, boolean paused, float hour, String badge, String profitPerHour,
                List<Cell> cells, Pet pet, List<GhostTracker.ItemRow> items) {}

    record Zone(float x, float y, float w, float h, Runnable action) {}

    private HudLayout() {}

    static float height(SkyTrackConfig config, Data d) {
        int rows = Math.max(1, Math.min(d.items.size(), config.maximumItems + 1));
        return PAD + 40 + 41 + (d.cells.size() + 1) / 2 * CELL + (d.pet != null ? 57 : 0) + 17 + rows * ROW + PAD - 4;
    }

    static void card(Canvas c, SkyTrackConfig config, Data d, float h, boolean blurred) {
        float right = WIDTH - PAD, inner = WIDTH - PAD * 2;
        if (config.showBackground) {
            c.round(0, 0, WIDTH, h, CORNER, blurred ? GLASS : SOLID);
            c.outline(0, 0, WIDTH, h, CORNER, 0x30FFFFFF);
        }

        // Header: the ring fills once per hour of session time
        float y = PAD, cx = PAD + 15, cy = PAD + 15;
        c.arc(cx, cy, 14, 2.4f, 1f, TRACK);
        c.arc(cx, cy, 14, 2.4f, d.hour, d.paused ? RED : ORANGE);
        c.ghost(cx - 8.5f, cy - 8.5f, 17, 0xFFDDF3F5);
        c.text("Ghost Profit", PAD + 38, y + 13, 12.5f, Painter.SEMIBOLD, ORANGE);
        c.text(d.subtitle, PAD + 38, y + 24.5f, 8.6f, Painter.MEDIUM, d.paused ? RED : SOFT);
        float badge = Painter.width(d.badge, 7, Painter.SEMIBOLD) + 10;
        c.round(right - badge, y + 3, badge, 12, 6, 0x1FFFFFFF);
        c.text(d.badge, right - badge + 5, y + 11.5f, 7, Painter.SEMIBOLD, SOFT);
        y += 40;

        c.text("PROFIT / HR", PAD, y + 7, 7.6f, Painter.LABEL, LABEL);
        c.text(d.profitPerHour, PAD, y + 29.5f, 25, Painter.BOLD, WHITE);
        y += 41;

        for (int i = 0; i < d.cells.size(); i++) {
            Cell cell = d.cells.get(i);
            float top = y + i / 2 * CELL, half = inner / 2 - 4;
            String value = RenderUtil.trim(cell.value, half, 10.4f, Painter.SEMIBOLD);
            if (i % 2 == 0) {
                c.text(cell.label, PAD, top + 6, 7, Painter.LABEL, LABEL);
                c.text(value, PAD, top + 17.5f, 10.4f, Painter.SEMIBOLD, cell.color);
                bar(c, PAD, top + 20.5f, half, cell.bar);
            } else {
                c.textRight(cell.label, right, top + 6, 7, Painter.LABEL, LABEL);
                c.textRight(value, right, top + 17.5f, 10.4f, Painter.SEMIBOLD, cell.color);
                bar(c, right - half, top + 20.5f, half, cell.bar);
            }
        }
        y += (d.cells.size() + 1) / 2 * CELL;

        if (d.pet != null) {
            Pet p = d.pet;
            c.fill(PAD, y, right, y + 0.6f, LINE);
            c.text("PET", PAD, y + 11, 7, Painter.LABEL, LABEL);
            c.textRight(p.level, right, y + 11, 8, Painter.SEMIBOLD, GOLD);
            c.text(RenderUtil.trim(p.name, inner, 10.4f, Painter.SEMIBOLD), PAD, y + 22.5f, 10.4f, Painter.SEMIBOLD, WHITE);
            bar(c, PAD, y + 26, inner, p.progress);
            c.text("XP / HR", PAD, y + 38, 6.6f, Painter.LABEL, LABEL);
            c.text(p.xpPerHour, PAD, y + 48, 9, Painter.SEMIBOLD, WHITE);
            c.textCenter("NEXT LVL", WIDTH / 2, y + 38, 6.6f, Painter.LABEL, LABEL);
            c.textCenter(p.nextLevel, WIDTH / 2, y + 48, 9, Painter.SEMIBOLD, WHITE);
            c.textRight(p.maxLabel, right, y + 38, 6.6f, Painter.LABEL, LABEL);
            c.textRight(p.maxLevel, right, y + 48, 9, Painter.SEMIBOLD, GOLD);
            y += 57;
        }

        c.fill(PAD, y, right, y + 0.6f, LINE);
        c.text("TOP ITEMS", PAD, y + 11, 7, Painter.LABEL, LABEL);
        y += 17;
        if (d.items.isEmpty()) {
            c.text("No ghost drops yet", PAD, y + 9, 9, Painter.MEDIUM, LABEL);
            return;
        }
        for (int i = 0; i < d.items.size(); i++, y += ROW) {
            if (i == config.maximumItems) {
                others(c, config, d.items.subList(i, d.items.size()), y, right);
                return;
            }
            item(c, config, d.items.get(i), y, right);
        }
    }

    private static void item(Canvas c, SkyTrackConfig config, GhostTracker.ItemRow row, float y, float right) {
        // Ten steps are smooth enough and save repaints
        int flash = Math.round(row.flash() * 10);
        if (flash > 0) c.round(PAD - 5, y - 1.5f, WIDTH - PAD * 2 + 10, 13.5f, 5, flash * 9 << 24 | 0xFF7D3C);
        if (config.showItemIcons) c.item(row.drop().icon(), PAD, y - 0.5f, 0.7f);
        String quantity = row.drop().isCoins ? "" : "x" + FormatUtil.integer(Math.round(row.quantity()));
        line(c, config, row.drop().displayName.replace("Gemstone", "Gem"), quantity, FormatUtil.compact(row.coinValue()), y, right, SOFT);
    }

    private static void others(Canvas c, SkyTrackConfig config, List<GhostTracker.ItemRow> rest, float y, float right) {
        double value = 0;
        long count = 0;
        for (GhostTracker.ItemRow row : rest) {
            value += row.coinValue();
            count += row.drop().isCoins ? 1 : Math.round(row.quantity());
        }
        line(c, config, "Other items", "x" + count, FormatUtil.compact(value), y, right, LABEL);
    }

    private static void line(Canvas c, SkyTrackConfig config, String name, String quantity, String value,
                             float y, float right, int nameColor) {
        float base = y + 8.6f, left = PAD + (config.showItemIcons ? 16 : 0);
        c.textRight(value, right, base, 9, Painter.SEMIBOLD, GOLD);
        float end = right - Math.max(38, Painter.width(value, 9, Painter.SEMIBOLD) + 6);
        if (!quantity.isEmpty()) {
            float w = Painter.width(quantity, 8.4f, Painter.MEDIUM) + 6;
            if (config.quantityPosition == QuantityPosition.LEFT) {
                c.text(quantity, left, base, 8.4f, Painter.MEDIUM, LABEL);
                left += w;
            } else {
                c.textRight(quantity, end, base, 8.4f, Painter.MEDIUM, LABEL);
                end -= w;
            }
        }
        c.text(RenderUtil.trim(name, end - left, 9, Painter.MEDIUM), left, base, 9, Painter.MEDIUM, nameColor);
    }

    private static void bar(Canvas c, float x, float y, float w, float progress) {
        if (progress < 0) return;
        c.round(x, y, w, 2.6f, 1.3f, TRACK);
        if (progress > 0) c.round(x, y, Math.max(2.6f, w * Math.min(1f, progress)), 2.6f, 1.3f, ORANGE);
    }

    /** Four pills below the card. Returns their click areas. */
    static List<Zone> buttons(Canvas c, List<Button> buttons, float top, float mouseX, float mouseY) {
        List<Zone> zones = new ArrayList<>();
        float w = (WIDTH - BUTTON_GAP) / 2;
        for (int i = 0; i < buttons.size(); i++) {
            Button b = buttons.get(i);
            float x = i % 2 * (w + BUTTON_GAP), y = top + i / 2 * (BUTTON_H + BUTTON_GAP);
            boolean hovered = RenderUtil.inside(mouseX, mouseY, x, y, w, BUTTON_H);
            c.round(x, y, w, BUTTON_H, BUTTON_H / 2, hovered ? 0xF02C393B : SOLID);
            c.outline(x, y, w, BUTTON_H, BUTTON_H / 2, hovered ? b.color : 0x30FFFFFF);
            c.textCenter(b.text, x + w / 2, y + 12.6f, 8.8f, Painter.SEMIBOLD, b.color);
            zones.add(new Zone(x, y, w, BUTTON_H, b.action));
        }
        return zones;
    }

    static int red() { return RED; }
    static int green() { return GREEN; }
    static int gold() { return GOLD; }
    static int orange() { return ORANGE; }
    static int white() { return WHITE; }
}
