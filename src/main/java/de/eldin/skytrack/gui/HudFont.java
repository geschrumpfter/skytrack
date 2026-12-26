package de.eldin.skytrack.gui;

/** Text metrics for the settings screens, in the size of vanilla text. */
final class HudFont {
    static final HudFont INSTANCE = new HudFont();
    static final float SIZE = 8.8f;

    int width(String text) {
        return (int) Math.ceil(Painter.width(text, SIZE, Painter.SEMIBOLD));
    }
}
