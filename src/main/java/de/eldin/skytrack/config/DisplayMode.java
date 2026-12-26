package de.eldin.skytrack.config;

public enum DisplayMode {
    SESSION("Session"),
    TOTAL("Total");

    public final String label;

    DisplayMode(String label) {
        this.label = label;
    }

    public DisplayMode toggle() {
        return this == SESSION ? TOTAL : SESSION;
    }
}
