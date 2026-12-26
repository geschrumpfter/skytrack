package de.eldin.skytrack.config;

public enum QuantityPosition {
    RIGHT("Right"),
    LEFT("Left");

    public final String label;

    QuantityPosition(String label) {
        this.label = label;
    }

    public QuantityPosition toggle() {
        return this == RIGHT ? LEFT : RIGHT;
    }
}
