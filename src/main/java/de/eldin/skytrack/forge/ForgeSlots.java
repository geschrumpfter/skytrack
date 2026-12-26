package de.eldin.skytrack.forge;

import de.eldin.skytrack.util.FormatUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the "Forges:" tab list widget and measures how fast the timers really run while farming.
 */
public final class ForgeSlots {
    private static final Pattern LINE = Pattern.compile("^\\s*(\\d)\\)\\s*(.+?)\\s*$");
    private static final long MIN_MEASURE_MS = 10 * 60_000L;

    private record Start(String name, long remaining, long atMs) {}

    private final Map<Integer, Start> starts = new HashMap<>();
    private List<String> reading;
    private boolean open;
    private int total, busy, ready;
    private long nextReadyMs;
    private boolean seen;
    private double measured;

    /** Feeds one tab list line; returns true if it belongs to the widget. */
    public boolean line(String clean) {
        if (clean.trim().equals("Forges:")) {
            reading = new ArrayList<>();
            open = true;
            return true;
        }
        if (!open) return false;
        open = LINE.matcher(clean).matches();
        if (open) {
            reading.add(clean);
            return true;
        }
        return false;
    }

    /** After the whole tab list was read. */
    public void done(boolean farming, long now) {
        if (reading == null) return;
        int slots = 0, running = 0, finished = 0;
        long next = Long.MAX_VALUE;
        for (String line : reading) {
            Matcher m = LINE.matcher(line);
            if (!m.matches() || m.group(2).equalsIgnoreCase("LOCKED")) continue;
            slots++;
            int slot = Integer.parseInt(m.group(1));
            int colon = m.group(2).lastIndexOf(": ");
            if (colon < 0) {
                starts.remove(slot);
                continue;
            }
            String name = m.group(2).substring(0, colon), time = m.group(2).substring(colon + 2);
            long remaining = FormatUtil.parseDurationMs(time);
            if (remaining <= 0L) {
                finished++;
                starts.remove(slot);
                continue;
            }
            running++;
            next = Math.min(next, remaining);
            measure(slot, name, remaining, farming, now);
        }
        reading = null;
        open = false;
        seen = true;
        total = slots;
        busy = running;
        ready = finished;
        nextReadyMs = running > 0 ? next : 0L;
    }

    private void measure(int slot, String name, long remaining, boolean farming, long now) {
        Start s = starts.get(slot);
        if (!farming || s == null || !s.name.equals(name) || remaining > s.remaining) {
            starts.put(slot, new Start(name, remaining, now));
            return;
        }
        long real = now - s.atMs, forged = s.remaining - remaining;
        if (real >= MIN_MEASURE_MS && forged > 0L) {
            double speed = Math.max(1.0, Math.min(10.0, forged / (double) real));
            measured = measured <= 0.0 ? speed : measured * 0.7 + speed * 0.3;
            starts.put(slot, new Start(name, remaining, now));
        }
    }

    public boolean seen() { return seen; }
    public int total() { return total; }
    public int busy() { return busy; }
    public int ready() { return ready; }
    public long nextReadyMs() { return nextReadyMs; }

    /** Measured speed, 0 if not known yet. */
    public double measured() { return measured; }
}
