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
    public HitSound hitSound = HitSound.VANILLA;
    public HitSound killSound = HitSound.VANILLA;
    public String hitWav = "";
    public String killWav = "";
    public int volume = 98;
    public int markerSize = 3;
    public int hitColor = WHITE;
    public int critColor = GOLD;

    public void sanitize() {
        if (hitSound == null) hitSound = HitSound.VANILLA;
        if (killSound == null) killSound = HitSound.VANILLA;
        if (hitWav == null) hitWav = "";
        if (killWav == null) killWav = "";
        volume = Math.max(0, Math.min(100, volume));
        markerSize = Math.max(1, Math.min(10, markerSize));
        hitColor &= 0xFFFFFF;
        critColor &= 0xFFFFFF;
    }
}
