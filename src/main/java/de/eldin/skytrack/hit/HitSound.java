package de.eldin.skytrack.hit;

import java.util.Arrays;
import java.util.List;

public enum HitSound {
    VANILLA("Vanilla", null),
    PLING("Pling", "block.note_block.pling"),
    BELL("Bell", "block.note_block.bell"),
    TICK("Tick", "block.note_block.hat"),
    ORB("XP Orb", "entity.experience_orb.pickup"),
    CRIT("Crit", "entity.player.attack.crit"),
    LEVEL_UP("Level Up", "entity.player.levelup"),
    ANVIL("Anvil", "block.anvil.land"),
    CUSTOM("Custom .wav", null);

    public final String label;
    private final String id;

    HitSound(String label, String id) {
        this.label = label;
        this.id = id;
    }

    /** Vanilla is the arrow ding for hits and the note block for kills. */
    String id(boolean kill) {
        return id != null ? id : kill ? PLING.id : "entity.arrow.hit_player";
    }

    public static List<String> labels() {
        return Arrays.stream(values()).map(s -> s.label).toList();
    }

    public static HitSound byLabel(String label) {
        for (HitSound s : values()) if (s.label.equals(label)) return s;
        return VANILLA;
    }
}
