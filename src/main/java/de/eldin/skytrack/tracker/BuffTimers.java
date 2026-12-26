package de.eldin.skytrack.tracker;

import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.util.FormatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Remaining time of God Potion and Booster Cookie, read from the text below the tab list. */
public final class BuffTimers {
    private static final Pattern GOD_POTION = Pattern.compile("God Potion(?: active!|:)\\s*([^\\n]*)");
    private static final Pattern COOKIE = Pattern.compile("Cookie Buff\\s*\\n?:?\\s*([^\\n]*)");
    private static final long DAY_MS = 86_400_000L;
    static final long WARN_MS = 10 * 60_000L;

    public final class Buff {
        public final String name;
        private String text = "";
        private long value, unit, endMs, fullMs;
        private boolean known, active, exact, warned;
        private long missingSinceMs;

        private Buff(String name, long fullMs) {
            this.name = name;
            this.fullMs = fullMs;
        }

        public boolean known() { return known; }

        public long remainingMs(long now) { return active ? Math.max(0L, endMs - now) : 0L; }

        /** 1 = just used, 0 = expired. */
        public float share(long now) { return Math.min(1f, remainingMs(now) / (float) fullMs); }

        public boolean low(long now) { return remainingMs(now) < WARN_MS; }

        /** "2d 13h", "4m 15s". Leaves out units that Hypixel has not told yet. */
        public String display(long now) {
            long left = remainingMs(now);
            return left <= 0L ? "Expired" : FormatUtil.durationShort(left, exact ? 1000L : unit);
        }

        /** New text from the tab list; null = not active. */
        void update(String newText, long now) {
            long newValue = newText == null ? 0L : FormatUtil.parseDurationMs(newText);
            if (newValue <= 0L) {
                // While changing servers the text is incomplete for a moment
                if (missingSinceMs == 0L) missingSinceMs = now;
                if (now - missingSinceMs < 10_000L) return;
                if (active && known) notice = name + " has expired!";
                known = true;
                active = false;
                text = "";
                return;
            }
            missingSinceMs = 0L;
            long left = endMs - now;
            if (active && newText.equals(text)) {
                // Same text: the real value is between "2d 13h" and "2d 14h"
                if (left < value) endMs = now + value;
                return;
            }
            long newUnit = FormatUtil.smallestUnitMs(newText);
            if (active && newValue < value) {
                // The text has just ticked down, so now the time is known exactly
                exact = value - newValue <= Math.max(unit, newUnit);
                endMs = now + newValue + (exact ? newUnit : 0L);
            } else {
                exact = false;
                endMs = now + newValue;
                if (active || newValue > fullMs) fullMs = newValue; // extended
                warned = false;
            }
            known = active = true;
            text = newText;
            value = newValue;
            unit = newUnit;
        }

        private void warn(long now) {
            if (!active || warned || !low(now)) return;
            warned = true;
            notice = name + " runs out in " + display(now) + "!";
        }
    }

    public final Buff godPotion, cookie;
    private final SkyTrackConfig config;
    private String notice;
    private Field hud, tabList, footer;
    private boolean broken;

    BuffTimers(SkyTrackConfig config) {
        this.config = config;
        godPotion = new Buff("God Potion", config.godPotionFullMs > 0 ? config.godPotionFullMs : DAY_MS);
        cookie = new Buff("Booster Cookie", config.cookieFullMs > 0 ? config.cookieFullMs : 4 * DAY_MS);
    }

    void read(Minecraft client, long now) {
        String text = footer(client);
        if (text != null) parse(FormatUtil.stripColor(text), now);
    }

    void parse(String text, long now) {
        if (text.contains("Active Effects") || text.contains("God Potion")) {
            Matcher m = GOD_POTION.matcher(text);
            godPotion.update(m.find() ? m.group(1) : null, now);
        }
        Matcher m = COOKIE.matcher(text);
        if (m.find()) cookie.update(m.group(1), now);
        godPotion.warn(now);
        cookie.warn(now);
        if (config.godPotionFullMs != godPotion.fullMs || config.cookieFullMs != cookie.fullMs) {
            config.godPotionFullMs = godPotion.fullMs;
            config.cookieFullMs = cookie.fullMs;
            config.save();
        }
    }

    /** A warning to show once, or null. */
    String pollNotice() {
        String n = notice;
        notice = null;
        return n;
    }

    /** The field is private in Minecraft; if it ever changes, the timers disappear instead of crashing. */
    private String footer(Minecraft client) {
        if (broken) return null;
        try {
            if (footer == null) {
                hud = field(client.gui.getClass(), "hud", "Hud");
                tabList = field(hud.get(client.gui).getClass(), "tabList", "PlayerTabOverlay");
                footer = field(tabList.get(hud.get(client.gui)).getClass(), "footer", "");
            }
            Object value = footer.get(tabList.get(hud.get(client.gui)));
            return value instanceof Component c ? c.getString() : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LoggerFactory.getLogger("skytrack").warn("SkyTrack cannot read the tab list footer, buff timers are off", e);
            return null;
        }
    }

    private static Field field(Class<?> type, String name, String typeName) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name) || f.getType().getSimpleName().equals(typeName)) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }
}
