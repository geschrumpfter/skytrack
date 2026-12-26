package de.eldin.skytrack.hit;

import java.util.Arrays;
import java.util.List;

/** The packs are SkyTrack's own sounds, made by tools/sounds.py. */
public enum HitSound {
    PULSE("Pulse"), CRYSTAL("Crystal"), RETRO("Retro"), PUNCH("Punch"), LASER("Laser"), BUBBLE("Bubble"),
    MINECRAFT("Minecraft"), CUSTOM("Custom .wav");

    public enum Kind { HIT, ABILITY, CRIT, KILL }

    public final String label;

    HitSound(String label) {
        this.label = label;
    }

    String namespace() {
        return this == MINECRAFT ? "minecraft" : "skytrack";
    }

    String path(Kind kind) {
        if (this == MINECRAFT) return kind == Kind.KILL ? "block.note_block.pling" : "entity.arrow.hit_player";
        String pack = this == CUSTOM ? "pulse" : label.toLowerCase(java.util.Locale.ROOT);
        return "hit." + pack + (kind == Kind.KILL ? ".kill" : kind == Kind.CRIT ? ".crit" : ".hit");
    }

    public static List<String> labels() {
        return Arrays.stream(values()).map(s -> s.label).toList();
    }

    public static HitSound byLabel(String label) {
        for (HitSound s : values()) if (s.label.equals(label)) return s;
        return PULSE;
    }
}
