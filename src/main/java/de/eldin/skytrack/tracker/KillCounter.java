package de.eldin.skytrack.tracker;

/**
 * Counts kills from Combat XP. One action bar message can stand for several kills, and ghosts that die
 * from Venomous or Fire Aspect show up late or not at all, so the progress to the next level decides:
 * XP gained since the last message divided by the XP of one kill ("+316.7").
 *
 * <p>With progress in percent (0.01% is about two kills) single messages are rough, but errors do not
 * add up. Kill Combo messages contain Hypixel's own count and close remaining gaps.
 */
final class KillCounter {
    private double lastGain, lastPosition = -1, lastRequired;
    private long lastSeenMs;
    private double exact;
    private long counted;
    private long comboBase = -1;

    record Result(double xp, long kills, boolean fresh) {}

    private static final Result NOTHING = new Result(0, 0, false);

    /**
     * @param position XP since the start of the level, or -1 if unknown
     * @param required XP of the whole level
     * @param count    false outside The Mist: only remember the position
     */
    Result message(double gain, double position, double required, boolean count, long now) {
        boolean repeat = gain == lastGain && position == lastPosition && now - lastSeenMs < 2500L;
        double before = lastPosition, beforeGain = lastGain, beforeRequired = lastRequired;
        lastSeenMs = now;
        lastGain = gain;
        lastPosition = position;
        lastRequired = required;
        if (repeat || gain <= 0 || !count) return NOTHING;

        double earned = gain;
        if (position >= 0 && before >= 0) {
            if (position >= before) earned = position - before;
            else if (beforeRequired > 0 && before > beforeRequired * 0.9) earned = beforeRequired - before + position; // level up
        }
        exact += earned / (beforeGain > 0 ? (beforeGain + gain) / 2 : gain);

        long old = counted;
        // A new message is at least one kill, even if the percentage has not moved yet
        if (counted < exact + 1) counted++;
        counted = Math.max(counted, (long) Math.floor(exact + 0.01));
        return new Result(earned, counted - old, true);
    }

    /** "+25 Kill Combo" (over = false) or "You reached a 81 Kill Combo!" (over = true). */
    long combo(int kills, boolean over) {
        long missing = 0;
        if (comboBase >= 0) {
            // Two kills of tolerance: chat and action bar do not arrive together
            missing = Math.max(0, comboBase + kills - 2 - counted);
            if (missing <= 1) missing = 0;
            counted += missing;
            exact = Math.max(exact, counted);
        } else {
            comboBase = Math.max(0, counted - kills);
        }
        if (over) comboBase = -1;
        return missing;
    }

    void reset() {
        exact = 0;
        counted = 0;
        comboBase = -1;
    }
}
