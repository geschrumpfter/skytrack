package de.eldin.skytrack.gui;

import net.minecraft.world.item.ItemStack;

/** Colors and shared shapes of the settings screens. */
public final class RenderUtil {
    // Sleek dark slate + warm orange accent palette (inspired by Image 4)
    public static final int COL_BACKDROP      = 0x660A0D0E;
    public static final int COL_WINDOW        = 0xF5141A1C;
    public static final int COL_SIDEBAR       = 0xFF111618;
    public static final int COL_CARD          = 0xFF1B2225;
    public static final int COL_CARD_ALT      = 0xFF212A2D;
    public static final int COL_CONTROL       = 0xFF242D31;
    public static final int COL_CONTROL_HOV   = 0xFF2F3B40;
    public static final int COL_BORDER        = 0xFF2F3A3D;
    public static final int COL_DIVIDER       = 0xFF283235;

    public static final int COL_ACCENT        = 0xFFFF7D3C; // Warm orange ring / active accent
    public static final int COL_ACCENT_BRIGHT = 0xFFFF9A5C;
    public static final int COL_ACCENT_BG     = 0x2DFF7D3C;
    public static final int COL_VALUE_ORANGE  = 0xFFFFB347;

    public static final int COL_TEXT          = 0xFFF7FAF9;
    public static final int COL_TEXT_SOFT     = 0xFFDDE5E4;
    public static final int COL_TEXT_MUTED    = 0xFFA3B2B1;
    public static final int COL_TEXT_DIM      = 0xFF7F908F;

    public static final int COL_GREEN         = 0xFF34D399;
    public static final int COL_GREEN_BG      = 0x2A34D399;
    public static final int COL_RED           = 0xFFF87171;
    public static final int COL_RED_BG        = 0x2AF87171;
    public static final int COL_AMBER         = 0xFFFBBF24;
    public static final int COL_AMBER_BG      = 0x2AFBBF24;

    private RenderUtil() {}

    public static void fillRounded(Canvas g, float x, float y, float w, float h, float r, int color) {
        g.round(x, y, w, h, r * 1.3f, color);
    }

    public static void drawCard(Canvas g, float x, float y, float w, float h, float r, int bg, int border) {
        g.round(x, y, w, h, r * 1.3f, bg);
        g.outline(x, y, w, h, r * 1.3f, border);
    }

    public static void drawProgressBar(Canvas g, float x, float y, float w, float h, float progress, int track, int fill) {
        g.round(x, y, w, h, h / 2, track);
        float share = Math.max(0f, Math.min(1f, progress));
        if (share > 0f) g.round(x, y, Math.max(h, w * share), h, h / 2, fill);
    }

    public static void drawToggleSwitch(Canvas g, int x, int y, int w, int h, boolean on, boolean hovered) {
        g.round(x, y, w, h, h / 2f, on ? (hovered ? COL_ACCENT_BRIGHT : COL_ACCENT) : (hovered ? 0xFF3A474B : 0xFF2B3538));
        float knob = h - 4;
        g.round(on ? x + w - knob - 2 : x + 2, y + 2, knob, knob, knob / 2, 0xFFFFFFFF);
    }

    public static void drawText(Canvas g, String text, float x, float y, int color) {
        g.text(text, x, y + 7.1f, HudFont.SIZE, Painter.SEMIBOLD, color);
    }

    public static void drawScaledText(Canvas g, HudFont font, String text, float x, float y, float scale, int color, boolean shadow) {
        // Small print is a bit larger than vanilla would be, for readability
        float size = HudFont.SIZE * (scale < 1f ? Math.max(scale, 0.8f) : scale);
        g.text(text, x, y + 7.1f * size / HudFont.SIZE, size, scale < 1f ? Painter.MEDIUM : Painter.BOLD, color);
    }

    public static void drawScaledItem(Canvas g, ItemStack stack, float x, float y, float scale) {
        g.item(stack, x, y, scale);
    }

    /** Shortens text to maxWidth. */
    public static String trim(HudFont font, String text, int maxWidth) {
        return trim(text, maxWidth, HudFont.SIZE, Painter.SEMIBOLD);
    }

    static String trim(String text, float maxWidth, float size, int weight) {
        if (Painter.width(text, size, weight) <= maxWidth) return text;
        int end = text.length();
        while (end > 0 && Painter.width(text.substring(0, end).stripTrailing() + "…", size, weight) > maxWidth) end--;
        return text.substring(0, end).stripTrailing() + "…";
    }

    public static boolean inside(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
