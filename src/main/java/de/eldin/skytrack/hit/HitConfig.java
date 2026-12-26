package de.eldin.skytrack.hit;

/** Settings of the hit feedback. The defaults are the reset values. */
public final class HitConfig {
    public static final int WHITE = 0xFFFFFF, GOLD = 0xFFD23F;

    public boolean enabled = true;
    public boolean meleeSwings = true;
    public boolean damageNumbers = true;
    public boolean hitmarker = true;
    public boolean killMarker = true;
    public boolean killStreak = true;
    public boolean sounds = true;
    public HitSound hitSound = HitSound.PULSE;
    public HitSound killSound = HitSound.PULSE;
    public String hitWav = "";
    public String killWav = "";
    public int volume = 98;
    public int markerSize = 3;
    /** Shortest time between two marks of the same kind, so that fast clicking stays calm. */
    public int cooldownMs = 350;
    public int hitColor = WHITE;
    public int critColor = GOLD;

    public void sanitize() {
        if (hitSound == null) hitSound = HitSound.PULSE;
        if (killSound == null) killSound = HitSound.PULSE;
        if (hitWav == null) hitWav = "";
        if (killWav == null) killWav = "";
        volume = Math.max(0, Math.min(100, volume));
        markerSize = Math.max(1, Math.min(10, markerSize));
        cooldownMs = Math.max(0, Math.min(1000, cooldownMs));
        hitColor &= 0xFFFFFF;
        critColor &= 0xFFFFFF;
    }
}
