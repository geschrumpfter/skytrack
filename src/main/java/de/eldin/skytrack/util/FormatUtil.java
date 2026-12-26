package de.eldin.skytrack.util;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FormatUtil {
    private static final DecimalFormat INT_DOT = createIntFormat();
    private static final DecimalFormat DEC_2 = new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.US));
    private static final DecimalFormat DEC_1 = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(Locale.US));

    private FormatUtil() {}

    private static DecimalFormat createIntFormat() {
        DecimalFormatSymbols sym = DecimalFormatSymbols.getInstance(Locale.GERMAN);
        sym.setGroupingSeparator('.');
        return new DecimalFormat("#,##0", sym);
    }

    /** Formats a hero coin figure like "31.692.158" (matching the reference HUD!). */
    public static String heroNumber(double value) {
        if (!Double.isFinite(value)) return "0";
        return INT_DOT.format(Math.round(value));
    }

    /** Formats a compact coin or XP value like "940.69k", "12.45M", "1.20B". */
    public static String compact(double value) {
        if (!Double.isFinite(value)) return "0";
        double abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1_000_000_000.0) {
            return sign + stripTrailingZero(DEC_2.format(abs / 1_000_000_000.0)) + "B";
        }
        if (abs >= 1_000_000.0) {
            return sign + stripTrailingZero(DEC_2.format(abs / 1_000_000.0)) + "M";
        }
        if (abs >= 1_000.0) {
            return sign + stripTrailingZero(DEC_2.format(abs / 1_000.0)) + "k";
        }
        if (abs == Math.rint(abs)) {
            return sign + Long.toString(Math.round(abs));
        }
        return sign + DEC_1.format(abs);
    }

    public static String integer(long value) {
        return INT_DOT.format(value);
    }

    /** Formats duration in seconds like "1m 46s", "1h 46m 12s", "2d 4h 12m", "45s". */
    public static String durationSeconds(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) return "N/A";
        long total = Math.round(seconds);
        if (total == 0) return "0s";
        long days = total / 86_400;
        long hours = (total % 86_400) / 3_600;
        long mins = (total % 3_600) / 60;
        long secs = total % 60;
        if (days > 0) {
            return days + "d " + hours + "h " + mins + "m";
        }
        if (hours > 0) {
            return hours + "h " + mins + "m " + secs + "s";
        }
        if (mins > 0) {
            return mins + "m " + secs + "s";
        }
        return secs + "s";
    }

    /** Formats duration from milliseconds. */
    public static String durationMs(long ms) {
        return durationSeconds(Math.max(0L, ms) / 1000.0);
    }

    public static String ageShort(long timestampMs) {
        if (timestampMs <= 0L) return "never";
        long sec = Math.max(0L, (System.currentTimeMillis() - timestampMs) / 1000L);
        if (sec < 60) return sec + "s ago";
        if (sec < 3600) return (sec / 60) + "m ago";
        return (sec / 3600) + "h ago";
    }

    public static String percent(double pct) {
        if (!Double.isFinite(pct)) return "0.0%";
        return DEC_1.format(Math.max(0.0, Math.min(100.0, pct))) + "%";
    }

    /** Like percent, but without an upper limit. */
    public static String percent1(double pct) {
        return DEC_1.format(pct) + "%";
    }

    private static String stripTrailingZero(String s) {
        if (s.endsWith(".00")) return s.substring(0, s.length() - 3);
        if (s.contains(".") && s.endsWith("0")) return s.substring(0, s.length() - 1);
        return s;
    }

    private static final Pattern DURATION = Pattern.compile(
            "(\\d+)\\s*(mo(?:nths?)?|y(?:ears?)?|w(?:eeks?)?|d(?:ays?)?|h(?:ours?|rs?)?|m(?:in(?:ute)?s?)?|s(?:ec(?:ond)?s?)?)(?![a-z])",
            Pattern.CASE_INSENSITIVE);

    private static long unitMs(String unit) {
        String u = unit.toLowerCase(Locale.ROOT);
        if (u.startsWith("mo")) return 30L * 86_400_000L;
        return switch (u.charAt(0)) {
            case 'y' -> 365L * 86_400_000L;
            case 'w' -> 7L * 86_400_000L;
            case 'd' -> 86_400_000L;
            case 'h' -> 3_600_000L;
            case 'm' -> 60_000L;
            default -> 1000L;
        };
    }

    /** "2d 13h", "12 Hours", "10 months, 19 days", "4m 15s"; 0 if there is no time in the text. */
    public static long parseDurationMs(String text) {
        Matcher m = DURATION.matcher(text);
        long sum = 0L;
        while (m.find()) sum += Long.parseLong(m.group(1)) * unitMs(m.group(2));
        return sum;
    }

    public static long smallestUnitMs(String text) {
        Matcher m = DURATION.matcher(text);
        long unit = Long.MAX_VALUE;
        while (m.find()) unit = Math.min(unit, unitMs(m.group(2)));
        return unit;
    }

    /** The two largest units, without those smaller than precisionMs: "2d 13h", "13h", "4m 15s". */
    public static String durationShort(long ms, long precisionMs) {
        long[] units = {86_400_000L, 3_600_000L, 60_000L, 1000L};
        String names = "dhms";
        StringBuilder out = new StringBuilder();
        int parts = 0;
        for (int i = 0; i < units.length && parts < 2; i++) {
            long n = ms / units[i];
            ms %= units[i];
            if (parts == 0 && n == 0 && i < units.length - 1) continue;
            if (parts > 0 && (units[i] < precisionMs || n == 0)) break;
            out.append(parts > 0 ? " " : "").append(n).append(names.charAt(i));
            parts++;
        }
        return out.toString();
    }

    /** "500m", "1.5b", "1,5b", "250k", "500.000.000"; -1 if it is not an amount. */
    public static double parseCoins(String text) {
        Matcher m = Pattern.compile("([\\d.,]+)\\s*([kmb]?)(?:il|illion|illionen|rd|io)?", Pattern.CASE_INSENSITIVE).matcher(text.trim());
        if (!m.matches()) return -1.0;
        String number = m.group(1);
        // More than one separator, or one followed by exactly three digits without a unit: thousands
        if (number.matches("\\d{1,3}([.,]\\d{3}){2,}") || (m.group(2).isEmpty() && number.matches("\\d{1,3}[.,]\\d{3}"))) {
            number = number.replaceAll("[.,]", "");
        } else {
            number = number.replace(',', '.');
        }
        try {
            double factor = switch (m.group(2).toLowerCase(Locale.ROOT)) {
                case "k" -> 1e3;
                case "m" -> 1e6;
                case "b" -> 1e9;
                default -> 1.0;
            };
            return Double.parseDouble(number) * factor;
        } catch (NumberFormatException e) {
            return -1.0;
        }
    }

    /** Removes Minecraft § formatting codes. */
    public static String stripColor(String input) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '§' && i + 1 < input.length()) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
