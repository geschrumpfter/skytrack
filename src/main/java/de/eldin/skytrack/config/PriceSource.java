package de.eldin.skytrack.config;

public enum PriceSource {
    INSTANT_SELL("Instant Sell"),
    SELL_OFFER("Sell Offer"),
    NPC("NPC");

    public final String label;

    PriceSource(String label) {
        this.label = label;
    }

    public PriceSource next() {
        PriceSource[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }
}
