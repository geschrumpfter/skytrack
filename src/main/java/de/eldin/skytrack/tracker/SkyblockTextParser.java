package de.eldin.skytrack.tracker;

import de.eldin.skytrack.data.SkyblockData;
import de.eldin.skytrack.util.FormatUtil;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure regex parsers for Hypixel Skyblock scoreboard, tab list, action bar, and chat messages.
 */
public final class SkyblockTextParser {
    // Action bar: "+123.4 Combat (54.32%)" or "+1,234.5 Combat (12,345/4,600,000)" or "+500 Combat (12.3k/4.6M)"
    private static final Pattern COMBAT_XP_PERCENT = Pattern.compile(
            "\\+([\\d,]+(?:\\.\\d+)?)\\s+Combat\\s*\\(([\\d.]+)%\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMBAT_XP_FRACTION = Pattern.compile(
            "\\+([\\d,]+(?:\\.\\d+)?)\\s+Combat\\s*\\(([\\d,.]+[kKmMbB]?)\\s*/\\s*([\\d,.]+[kKmMbB]?)\\)", Pattern.CASE_INSENSITIVE);
    // Purse scoreboard line: "Purse: 12,345,678" or "Piggy: 1,234"
    private static final Pattern PURSE_PATTERN = Pattern.compile(
            "(?:Purse|Piggy):\\s*([\\d,]+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RARE_DROP_PATTERN = Pattern.compile(
            "^(?:(?:VERY |CRAZY |PRAY )?RARE|PRAY RNGESUS|RNGESUS|INSANE|EXTRAORDINARY)\\s+DROP!+\\s+(.+)$",
            Pattern.CASE_INSENSITIVE);
    // Tab list Magic Find: "Magic Find: ✯ 144" or "Magic Find: 144"
    private static final Pattern TAB_MF_PATTERN = Pattern.compile(
            "Magic\\s+Find:\\s*[^\\d]*([\\d,]+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    // Pet lines (tab & chat)
    private static final Pattern PET_LVL_NAME_PATTERN = Pattern.compile(
            "\\[Lvl\\s*(\\d+)]\\s*([A-Za-z'\\- ]+?)(?:\\s*✦|\\s*\\(|\\s*$)");
    private static final Pattern PET_XP_FRACTION_PATTERN = Pattern.compile(
            "([\\d,]+(?:\\.\\d+)?[kKmMbB]?)\\s*/\\s*([\\d,]+(?:\\.\\d+)?[kKmMbB]?)\\s*XP", Pattern.CASE_INSENSITIVE);
    private static final Pattern PET_XP_PERCENT_PATTERN = Pattern.compile(
            "\\(([\\d.]+)%\\)");
    private static final Pattern PET_SUMMON_PATTERN = Pattern.compile(
            "You summoned your\\s+([A-Za-z'\\- ]+?)(?:!|\\s*$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PET_LEVELUP_PATTERN = Pattern.compile(
            "Your\\s+([A-Za-z'\\- ]+?)\\s+leveled up to level\\s+(\\d+)!", Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTOPET_PATTERN = Pattern.compile(
            "Autopet equipped your\\s+\\[Lvl\\s*(\\d+)]\\s+([A-Za-z'\\- ]+?)(?:!|\\s*VIEW RULE|\\s*$)", Pattern.CASE_INSENSITIVE);
    // 1M coin Bag of Cash replacement drop from Ghosts
    private static final Pattern GHOST_MILLION_PATTERN = Pattern.compile(
            "^[^:]*ghost's death materialized\\s+([\\d,]+)\\s+coins", Pattern.CASE_INSENSITIVE);

    private SkyblockTextParser() {}

    public record CombatXpEvent(double gained, double percent, double currentXp, double requiredXp) {}
    public record RareDropEvent(String itemName, double magicFind, int amount) {}
    private static final Pattern MF_ANY = Pattern.compile(
            "\\+\\s*([\\d,]+(?:\\.\\d+)?)\\s*%?[^\\d)]{0,6}Magic Find", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT = Pattern.compile("^\\(?\\s*(\\d+)x\\s*\\)?\\s*");
    public record PetInfo(int level, String name, SkyblockData.PetRarity rarity) {}
    public record PetXpSnapshot(double currentXp, double requiredXp, double percent, boolean isMax) {}

    public static CombatXpEvent parseCombatXp(String raw) {
        String clean = FormatUtil.stripColor(raw);
        if (!clean.contains("Combat")) return null;

        Matcher mFrac = COMBAT_XP_FRACTION.matcher(clean);
        if (mFrac.find()) {
            double gained = parseNumber(mFrac.group(1));
            double cur = parseAbbrev(mFrac.group(2));
            double req = parseAbbrev(mFrac.group(3));
            double pct = req > 0 ? Math.min(100.0, (cur / req) * 100.0) : 0.0;
            return new CombatXpEvent(gained, pct, cur, req);
        }

        Matcher mPct = COMBAT_XP_PERCENT.matcher(clean);
        if (mPct.find()) {
            double gained = parseNumber(mPct.group(1));
            double pct = parseNumber(mPct.group(2));
            return new CombatXpEvent(gained, pct, -1, -1);
        }
        return null;
    }

    public static Double parsePurse(String raw) {
        String clean = FormatUtil.stripColor(raw);
        Matcher m = PURSE_PATTERN.matcher(clean);
        if (m.find()) {
            return parseNumber(m.group(1));
        }
        return null;
    }

    public static RareDropEvent parseRareDrop(String raw) {
        Matcher m = RARE_DROP_PATTERN.matcher(FormatUtil.stripColor(raw).trim());
        if (!m.find()) return null;
        String body = m.group(1).trim();
        Matcher mf = MF_ANY.matcher(body);
        double magicFind = mf.find() ? parseNumber(mf.group(1)) : 0.0;
        body = body.replaceAll("\\s*\\([^()]*Magic Find[^()]*\\)!?", "").trim();
        int amount = 1;
        Matcher am = AMOUNT.matcher(body);
        if (am.find()) {
            amount = (int) parseNumber(am.group(1));
            body = body.substring(am.end());
        }
        body = body.replaceAll("^\\(|\\)?!?$", "").trim();
        return new RareDropEvent(body, magicFind, Math.max(1, amount));
    }

    public static Double parseTabMagicFind(String raw) {
        String clean = FormatUtil.stripColor(raw);
        Matcher m = TAB_MF_PATTERN.matcher(clean);
        if (m.find()) {
            double mf = parseNumber(m.group(1));
            if (mf > 0.0 && mf < 1500.0) return mf;
        }
        return null;
    }

    public static PetInfo parsePetLineWithColor(String colored) {
        if (colored == null || colored.isEmpty()) return null;
        String clean = FormatUtil.stripColor(colored);
        Matcher m = PET_LVL_NAME_PATTERN.matcher(clean);
        if (!m.find()) return null;
        int lvl = (int) parseNumber(m.group(1));
        String name = m.group(2).trim();
        if (name.isEmpty()) return null;

        // Detect rarity color code immediately before the pet name inside the raw §-formatted string
        SkyblockData.PetRarity rarity = extractRarityBeforeName(colored, name);
        return new PetInfo(lvl, name, rarity);
    }

    public static PetInfo parsePetChatMessage(String colored) {
        String clean = FormatUtil.stripColor(colored);

        Matcher auto = AUTOPET_PATTERN.matcher(clean);
        if (auto.find()) {
            int lvl = (int) parseNumber(auto.group(1));
            String name = auto.group(2).trim();
            return new PetInfo(lvl, name, extractRarityBeforeName(colored, name));
        }

        Matcher lvlUp = PET_LEVELUP_PATTERN.matcher(clean);
        if (lvlUp.find()) {
            String name = lvlUp.group(1).trim();
            int lvl = (int) parseNumber(lvlUp.group(2));
            return new PetInfo(lvl, name, extractRarityBeforeName(colored, name));
        }

        Matcher sum = PET_SUMMON_PATTERN.matcher(clean);
        if (sum.find()) {
            String name = sum.group(1).trim();
            return new PetInfo(-1, name, extractRarityBeforeName(colored, name));
        }
        return null;
    }

    public static PetXpSnapshot parsePetXpLine(String raw) {
        String clean = FormatUtil.stripColor(raw);
        if (clean.toUpperCase(Locale.ROOT).contains("MAX LEVEL")) {
            return new PetXpSnapshot(0, 0, 100.0, true);
        }
        Matcher mFrac = PET_XP_FRACTION_PATTERN.matcher(clean);
        if (mFrac.find()) {
            double cur = parseAbbrev(mFrac.group(1));
            double req = parseAbbrev(mFrac.group(2));
            double pct = req > 0 ? Math.min(100.0, (cur / req) * 100.0) : 0.0;
            return new PetXpSnapshot(cur, req, pct, false);
        }
        Matcher mPct = PET_XP_PERCENT_PATTERN.matcher(clean);
        if (mPct.find() && clean.toUpperCase(Locale.ROOT).contains("XP")) {
            return new PetXpSnapshot(-1, -1, parseNumber(mPct.group(1)), false);
        }
        return null;
    }

    public static double parseGhostMillionDrop(String raw) {
        String clean = FormatUtil.stripColor(raw);
        Matcher m = GHOST_MILLION_PATTERN.matcher(clean);
        if (m.find()) {
            return parseNumber(m.group(1));
        }
        return 0.0;
    }

    private static SkyblockData.PetRarity extractRarityBeforeName(String colored, String name) {
        int idx = colored.indexOf(name);
        if (idx > 1) {
            for (int i = idx - 1; i >= 1; i--) {
                if (colored.charAt(i - 1) == '§') {
                    char code = colored.charAt(i);
                    if ("fa956d".indexOf(Character.toLowerCase(code)) >= 0) {
                        return SkyblockData.PetRarity.fromColorCode(code);
                    }
                }
            }
        }
        return SkyblockData.PetRarity.LEGENDARY;
    }

    public static double parseNumber(String raw) {
        if (raw == null || raw.isEmpty()) return 0.0;
        try {
            return Double.parseDouble(raw.replace(",", "").trim());
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    public static double parseAbbrev(String raw) {
        if (raw == null || raw.isEmpty()) return 0.0;
        String s = raw.replace(",", "").trim().toLowerCase(Locale.ROOT);
        double mult = 1.0;
        if (s.endsWith("b")) {
            mult = 1_000_000_000.0;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            mult = 1_000_000.0;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("k")) {
            mult = 1_000.0;
            s = s.substring(0, s.length() - 1);
        }
        try {
            return Double.parseDouble(s) * mult;
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }
}
