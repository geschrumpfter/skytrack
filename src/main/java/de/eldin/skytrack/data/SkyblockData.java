package de.eldin.skytrack.data;

import java.util.Locale;

/**
 * Exact Hypixel Skyblock Combat (0-60) and Pet (1-100 normal, 1-200 Dragon pets) XP tables.
 */
public final class SkyblockData {
    public static final int MAX_COMBAT_LEVEL = 60;

    /** Exact XP required to advance FROM level i TO level i+1 (index 0 = L0->L1, index 59 = L59->L60). */
    public static final long[] COMBAT_XP_PER_LEVEL = {
            50, 125, 200, 300, 500, 750, 1_000, 1_500, 2_000, 3_500,
            5_000, 7_500, 10_000, 15_000, 20_000, 30_000, 50_000, 75_000, 100_000, 200_000,
            300_000, 400_000, 500_000, 600_000, 700_000, 800_000, 900_000, 1_000_000, 1_100_000, 1_200_000,
            1_300_000, 1_400_000, 1_500_000, 1_600_000, 1_700_000, 1_800_000, 1_900_000, 2_000_000, 2_100_000, 2_200_000,
            2_300_000, 2_400_000, 2_500_000, 2_600_000, 2_750_000, 2_900_000, 3_100_000, 3_400_000, 3_700_000, 4_000_000,
            4_300_000, 4_600_000, 4_900_000, 5_200_000, 5_500_000, 5_800_000, 6_100_000, 6_400_000, 6_700_000, 7_000_000
    };

    /** Cumulative XP at each Combat level (0..60). Index 60 = 111,672,425. */
    public static final long[] COMBAT_CUMULATIVE_XP = new long[MAX_COMBAT_LEVEL + 1];

    /**
     * Canonical Hypixel Skyblock Pet level XP offset table (verified rarity totals:
     * Common 5,624,785 | Uncommon 8,644,220 | Rare 12,626,665 | Epic 18,608,500 | Legendary/Mythic 25,353,230).
     * Every level 101..200 requires exactly 1,886,700 XP (total L1->L200 = 214,023,230).
     */
    public static final long PET_POST_100_XP_PER_LEVEL = 1_886_700L;

    public static final long TOTAL_PET_XP_COMMON = 5_624_785L;
    public static final long TOTAL_PET_XP_UNCOMMON = 8_644_220L;
    public static final long TOTAL_PET_XP_RARE = 12_626_665L;
    public static final long TOTAL_PET_XP_EPIC = 18_608_500L;
    public static final long TOTAL_PET_XP_LEGENDARY = 25_353_230L;
    public static final long TOTAL_PET_XP_DRAGON_200 = TOTAL_PET_XP_LEGENDARY + 100L * PET_POST_100_XP_PER_LEVEL; // 214,023,230

    /** Canonical Hypixel Skyblock Pet XP increments (length 119; indexed with rarity offset + level - 1). */
    private static final int[] PET_LEVEL_OFFSETS = {
            100, 110, 120, 130, 145, 160, 175, 190, 210, 230,
            250, 275, 300, 330, 360, 400, 440, 490, 540, 600,
            660, 730, 800, 880, 960, 1_050, 1_150, 1_260, 1_380, 1_510,
            1_650, 1_800, 1_960, 2_130, 2_310, 2_500, 2_700, 2_920, 3_160, 3_420,
            3_700, 4_000, 4_350, 4_750, 5_200, 5_700, 6_300, 7_000, 7_800, 8_700,
            9_700, 10_800, 12_000, 13_300, 14_700, 16_200, 17_800, 19_500, 21_300, 23_200,
            25_200, 27_400, 29_800, 32_400, 35_200, 38_200, 41_400, 44_800, 48_400, 52_200,
            56_200, 60_400, 64_800, 69_400, 74_200, 79_200, 84_700, 90_700, 97_200, 104_200,
            111_700, 119_700, 128_200, 137_200, 146_700, 156_700, 167_700, 179_700, 192_700, 206_700,
            221_700, 237_700, 254_700, 272_700, 291_700, 311_700, 333_700, 357_700, 383_700, 411_700,
            441_700, 476_700, 516_700, 561_700, 611_700, 666_700, 726_700, 791_700, 861_700, 936_700,
            1_016_700, 1_101_700, 1_191_700, 1_286_700, 1_386_700, 1_496_700, 1_616_700, 1_746_700, 1_886_700
    };

    static {
        long sum = 0;
        COMBAT_CUMULATIVE_XP[0] = 0;
        for (int i = 0; i < COMBAT_XP_PER_LEVEL.length; i++) {
            sum += COMBAT_XP_PER_LEVEL[i];
            COMBAT_CUMULATIVE_XP[i + 1] = sum;
        }
    }

    private SkyblockData() {}

    public static long combatXpForNextLevel(int currentLevel) {
        if (currentLevel < 0) return COMBAT_XP_PER_LEVEL[0];
        if (currentLevel >= MAX_COMBAT_LEVEL) return 0L;
        return COMBAT_XP_PER_LEVEL[currentLevel];
    }

    public static long combatCumulativeXp(int level) {
        int clamped = Math.max(0, Math.min(MAX_COMBAT_LEVEL, level));
        return COMBAT_CUMULATIVE_XP[clamped];
    }

    public enum PetRarity {
        COMMON(0, TOTAL_PET_XP_COMMON),
        UNCOMMON(6, TOTAL_PET_XP_UNCOMMON),
        RARE(11, TOTAL_PET_XP_RARE),
        EPIC(16, TOTAL_PET_XP_EPIC),
        LEGENDARY(20, TOTAL_PET_XP_LEGENDARY),
        MYTHIC(20, TOTAL_PET_XP_LEGENDARY);

        public final int offset;
        public final long totalXpTo100;

        PetRarity(int offset, long totalXpTo100) {
            this.offset = offset;
            this.totalXpTo100 = totalXpTo100;
        }

        public static PetRarity fromColorCode(char code) {
            return switch (Character.toLowerCase(code)) {
                case 'f' -> COMMON;
                case 'a' -> UNCOMMON;
                case '9' -> RARE;
                case '5' -> EPIC;
                case '6' -> LEGENDARY;
                case 'd' -> MYTHIC;
                default -> LEGENDARY;
            };
        }

        public static PetRarity fromString(String s) {
            if (s == null) return LEGENDARY;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return LEGENDARY;
            }
        }
    }

    /**
     * Determines max level cap for a pet:
     * Golden Dragon and Jade Dragon are always Level 200.
     * If allDragonsMax200 is enabled, any pet containing "Dragon" also uses Level 200.
     */
    public static int maxPetLevel(String petName, boolean allDragonsMax200) {
        if (petName == null || petName.isEmpty()) return 100;
        String lower = petName.toLowerCase(Locale.ROOT);
        if (lower.contains("golden dragon") || lower.contains("jade dragon") || lower.contains("gdrag")) {
            return 200;
        }
        if (allDragonsMax200 && lower.contains("dragon")) {
            return 200;
        }
        return 100;
    }

    /** XP required to advance FROM level TO level+1. */
    public static long petXpForNextLevel(PetRarity rarity, int level, int maxLevel) {
        if (level >= maxLevel) return 0L;
        if (level >= 100) {
            return PET_POST_100_XP_PER_LEVEL;
        }
        int idx = rarity.offset + Math.max(0, level - 1);
        if (idx >= PET_LEVEL_OFFSETS.length) {
            return PET_POST_100_XP_PER_LEVEL;
        }
        return PET_LEVEL_OFFSETS[idx];
    }

    /** Cumulative XP required to reach the given level from Level 1. */
    public static long petCumulativeXp(PetRarity rarity, int level) {
        if (level <= 1) return 0L;
        int lvl = Math.min(level, 200);
        int upTo100 = Math.min(lvl, 100);
        long sum = 0L;
        for (int i = 1; i < upTo100; i++) {
            int idx = rarity.offset + (i - 1);
            if (idx < PET_LEVEL_OFFSETS.length) {
                sum += PET_LEVEL_OFFSETS[idx];
            } else {
                sum += PET_POST_100_XP_PER_LEVEL;
            }
        }
        if (lvl > 100) {
            sum += (long) (lvl - 100) * PET_POST_100_XP_PER_LEVEL;
        }
        return sum;
    }

    public static long petTotalXpToMax(PetRarity rarity, int maxLevel) {
        if (maxLevel >= 200) {
            return petCumulativeXp(rarity, 100) + 100L * PET_POST_100_XP_PER_LEVEL;
        }
        return petCumulativeXp(rarity, 100);
    }

    /** Known Combat pets (100% XP from Combat; non-combat pets receive ~25% share unless holding XP item). */
    public static boolean isCombatPet(String petName) {
        if (petName == null || petName.isEmpty()) return true;
        String lower = petName.toLowerCase(Locale.ROOT);
        return lower.contains("dragon") || lower.contains("tiger") || lower.contains("lion")
                || lower.contains("griffin") || lower.contains("wolf") || lower.contains("hound")
                || lower.contains("wither skeleton") || lower.contains("skeleton") || lower.contains("zombie")
                || lower.contains("enderman") || lower.contains("golem") || lower.contains("blaze")
                || lower.contains("ghoul") || lower.contains("tarantula") || lower.contains("phoenix")
                || lower.contains("black cat") || lower.contains("megalodon") || lower.contains("spider")
                || lower.contains("pigman") || lower.contains("snowman") || lower.contains("spirit")
                || lower.contains("kuudra") || lower.contains("reindeer") || lower.contains("t-rex")
                || lower.contains("spinosaurus") || lower.contains("goblin") || lower.contains("rat")
                || lower.contains("jerry") || lower.contains("baby yeti") || lower.contains("blue whale");
    }
}
