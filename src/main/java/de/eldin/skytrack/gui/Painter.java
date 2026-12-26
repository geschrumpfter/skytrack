package de.eldin.skytrack.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Paints a list of draw commands with real anti-aliasing. Knows nothing about Minecraft. */
final class Painter {
    enum Op { FILL, ROUND, OUTLINE, ARC, GHOST, TEXT, CLIP, UNCLIP }

    /** a..e: meaning depends on the operation; for TEXT: x, baseline, size, weight. */
    record Cmd(Op op, float a, float b, float c, float d, float e, int color, String text) {}

    static final int MEDIUM = 0, SEMIBOLD = 1, BOLD = 2, LABEL = 3;
    private static final Font[] FONTS = {
            load("poppins-medium"), load("poppins-semibold"), load("poppins-bold"),
            load("poppins-bold").deriveFont(Map.of(TextAttribute.TRACKING, 0.05f))
    };
    private static final Font FALLBACK = new Font(Font.SANS_SERIF, Font.BOLD, 1);
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final float MEASURE = 64f;
    private static final Map<String, Float> WIDTHS = new HashMap<>();

    private Painter() {}

    private static Font load(String name) {
        try (InputStream in = Painter.class.getResourceAsStream("/assets/skytrack/font/" + name + ".ttf")) {
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception e) {
            return new Font(Font.SANS_SERIF, name.endsWith("medium") ? Font.PLAIN : Font.BOLD, 1);
        }
    }

    private static Font pick(String text, int weight) {
        return FONTS[weight].canDisplayUpTo(text) < 0 ? FONTS[weight] : FALLBACK;
    }

    static float width(String text, float size, int weight) {
        if (WIDTHS.size() > 4000) WIDTHS.clear();
        return size / MEASURE * WIDTHS.computeIfAbsent(weight + text, k ->
                (float) pick(text, weight).deriveFont(MEASURE).getStringBounds(text, FRC).getWidth());
    }

    static void paint(Graphics2D g, List<Cmd> cmds, float scale) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Deque<Shape> clips = new ArrayDeque<>();
        for (Cmd c : cmds) {
            g.setColor(new Color(c.color, true));
            float x = c.a * scale, y = c.b * scale, w = c.c * scale, h = c.d * scale, r = c.e * scale;
            switch (c.op) {
                case FILL -> g.fill(new Rectangle2D.Float(x, y, w, h));
                case ROUND -> g.fill(new RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2));
                case OUTLINE -> {
                    float line = Math.max(1f, scale * 0.45f), half = line / 2;
                    g.setStroke(new BasicStroke(line));
                    g.draw(new RoundRectangle2D.Float(x + half, y + half, w - line, h - line, r * 2 - line, r * 2 - line));
                }
                case ARC -> { // center, radius, thickness, share of a full turn
                    float turn = Math.min(1f, c.e);
                    g.setStroke(new BasicStroke(h, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    if (turn >= 0.999f) g.draw(new Ellipse2D.Float(x - w, y - w, w * 2, w * 2));
                    else if (turn > 0f) g.draw(new Arc2D.Float(x - w, y - w, w * 2, w * 2, 90, -360 * turn, Arc2D.OPEN));
                }
                case GHOST -> ghost(g, x, y, w, c.color);
                case TEXT -> {
                    g.setFont(pick(c.text, (int) c.d).deriveFont(w));
                    g.drawString(c.text, x, y);
                }
                case CLIP -> {
                    clips.push(g.getClip() == null ? new Rectangle2D.Float(-1e6f, -1e6f, 2e6f, 2e6f) : g.getClip());
                    g.clip(new Rectangle2D.Float(x, y, w, h));
                }
                case UNCLIP -> g.setClip(clips.pop());
            }
        }
    }

    /** SkyTrack's own ghost: round head, wavy hem, two eyes. */
    private static void ghost(Graphics2D g, float x, float y, float s, int color) {
        Path2D.Float body = new Path2D.Float();
        body.moveTo(x + s * 0.12f, y + s * 0.95f);
        body.lineTo(x + s * 0.12f, y + s * 0.46f);
        body.curveTo(x + s * 0.12f, y - s * 0.10f, x + s * 0.88f, y - s * 0.10f, x + s * 0.88f, y + s * 0.46f);
        body.lineTo(x + s * 0.88f, y + s * 0.95f);
        for (int i = 0; i < 3; i++) {
            float right = x + s * (0.88f - i * 0.2533f), left = right - s * 0.2533f, mid = (right + left) / 2;
            body.quadTo(mid + s * 0.06f, y + s * 0.95f, mid, y + s * 0.80f);
            body.quadTo(mid - s * 0.06f, y + s * 0.95f, left, y + s * 0.95f);
        }
        body.closePath();
        g.fill(body);
        g.setColor(new Color(0xFF1B2A33, true));
        g.fill(new Ellipse2D.Float(x + s * 0.27f, y + s * 0.33f, s * 0.16f, s * 0.23f));
        g.fill(new Ellipse2D.Float(x + s * 0.57f, y + s * 0.33f, s * 0.16f, s * 0.23f));
    }
}
