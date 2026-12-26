package de.eldin.skytrack.data;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Strictly curated catalog of ONLY drops obtainable from Ghost grinding in The Mist.
 * Unrelated inventory items (blocks, armor swaps, arrows, etc.) are intentionally ignored.
 */
public enum GhostDrop {
    COINS(
            "COINS", "Coins", null, 1.0, true,
            Items.GOLD_NUGGET,
            "Coins"
    ),
    SORROW(
            "SORROW", "Sorrow", "SORROW", 50_000.0, false,
            Items.GHAST_TEAR,
            "Sorrow"
    ),
    PLASMA(
            "PLASMA", "Plasma", "PLASMA", 20_000.0, false,
            Items.HEART_OF_THE_SEA,
            "Plasma"
    ),
    VOLTA(
            "VOLTA", "Volta", "VOLTA", 1_111.0, false,
            Items.PRISMARINE_CRYSTALS,
            "Volta"
    ),
    GHOSTLY_BOOTS(
            "GHOST_BOOTS", "Ghostly Boots", null, 77_777.0, false,
            Items.IRON_BOOTS,
            "Ghostly Boots"
    ),

    FLAWED_SAPPHIRE_GEM(
            "FLAWED_SAPPHIRE_GEM", "Flawed Sapphire Gemstone", "FLAWED_SAPPHIRE_GEM", 240.0, false,
            Items.DIAMOND,
            "Flawed Sapphire Gemstone"
    ),
    FLAWED_AMBER_GEM(
            "FLAWED_AMBER_GEM", "Flawed Amber Gemstone", "FLAWED_AMBER_GEM", 240.0, false,
            Items.RESIN_CLUMP,
            "Flawed Amber Gemstone"
    ),
    FLAWED_TOPAZ_GEM(
            "FLAWED_TOPAZ_GEM", "Flawed Topaz Gemstone", "FLAWED_TOPAZ_GEM", 240.0, false,
            Items.HONEYCOMB,
            "Flawed Topaz Gemstone"
    ),
    FLAWED_JADE_GEM(
            "FLAWED_JADE_GEM", "Flawed Jade Gemstone", "FLAWED_JADE_GEM", 240.0, false,
            Items.EMERALD,
            "Flawed Jade Gemstone"
    ),
    FLAWED_AMETHYST_GEM(
            "FLAWED_AMETHYST_GEM", "Flawed Amethyst Gemstone", "FLAWED_AMETHYST_GEM", 240.0, false,
            Items.AMETHYST_SHARD,
            "Flawed Amethyst Gemstone"
    ),
    GHOST_SHARD(
            "SHARD_GHOST", "Ghost Shard", "SHARD_GHOST", 0.0, false,
            Items.ECHO_SHARD,
            "Ghost Shard"
    ),

    // Fine Gemstones (tracked cleanly if obtained during Mist grinding / gemstone mechanics)
    FINE_JADE_GEM(
            "FINE_JADE_GEM", "Fine Jade Gemstone", "FINE_JADE_GEM", 25_600.0, false,
            Items.EMERALD,
            "Fine Jade Gemstone"
    ),
    FINE_AMBER_GEM(
            "FINE_AMBER_GEM", "Fine Amber Gemstone", "FINE_AMBER_GEM", 25_600.0, false,
            Items.RESIN_CLUMP,
            "Fine Amber Gemstone"
    ),
    FINE_SAPPHIRE_GEM(
            "FINE_SAPPHIRE_GEM", "Fine Sapphire Gemstone", "FINE_SAPPHIRE_GEM", 25_600.0, false,
            Items.DIAMOND,
            "Fine Sapphire Gemstone"
    ),
    FINE_TOPAZ_GEM(
            "FINE_TOPAZ_GEM", "Fine Topaz Gemstone", "FINE_TOPAZ_GEM", 25_600.0, false,
            Items.HONEYCOMB,
            "Fine Topaz Gemstone"
    ),
    FINE_AMETHYST_GEM(
            "FINE_AMETHYST_GEM", "Fine Amethyst Gemstone", "FINE_AMETHYST_GEM", 25_600.0, false,
            Items.AMETHYST_SHARD,
            "Fine Amethyst Gemstone"
    ),
    FINE_RUBY_GEM(
            "FINE_RUBY_GEM", "Fine Ruby Gemstone", "FINE_RUBY_GEM", 25_600.0, false,
            Items.REDSTONE,
            "Fine Ruby Gemstone"
    ),
    FINE_JASPER_GEM(
            "FINE_JASPER_GEM", "Fine Jasper Gemstone", "FINE_JASPER_GEM", 25_600.0, false,
            Items.NETHER_WART,
            "Fine Jasper Gemstone"
    ),
    FINE_OPAL_GEM(
            "FINE_OPAL_GEM", "Fine Opal Gemstone", "FINE_OPAL_GEM", 25_600.0, false,
            Items.QUARTZ,
            "Fine Opal Gemstone"
    ),
    FINE_ONYX_GEM(
            "FINE_ONYX_GEM", "Fine Onyx Gemstone", "FINE_ONYX_GEM", 25_600.0, false,
            Items.COAL,
            "Fine Onyx Gemstone"
    ),
    FINE_AQUAMARINE_GEM(
            "FINE_AQUAMARINE_GEM", "Fine Aquamarine Gemstone", "FINE_AQUAMARINE_GEM", 25_600.0, false,
            Items.PRISMARINE_SHARD,
            "Fine Aquamarine Gemstone"
    ),
    FINE_CITRINE_GEM(
            "FINE_CITRINE_GEM", "Fine Citrine Gemstone", "FINE_CITRINE_GEM", 25_600.0, false,
            Items.COPPER_INGOT,
            "Fine Citrine Gemstone"
    ),
    FINE_PERIDOT_GEM(
            "FINE_PERIDOT_GEM", "Fine Peridot Gemstone", "FINE_PERIDOT_GEM", 25_600.0, false,
            Items.SLIME_BALL,
            "Fine Peridot Gemstone"
    ),

    /** Not an item: value gained by the pet, only shown if it is counted as profit. */
    PET_XP(
            "PET_XP", "Pet XP", null, 0.0, false,
            Items.EXPERIENCE_BOTTLE,
            "Pet XP (not an item)"
    );

    public final String skyblockId;
    public final String displayName;
    public final String bazaarId;
    public final double defaultNpcPrice;
    public final boolean isCoins;
    private final Item iconItem;
    private ItemStack iconStack;
    public final String matchName;

    private static final Map<String, GhostDrop> BY_ID;
    private static final Map<String, GhostDrop> BY_NAME;

    static {
        Map<String, GhostDrop> idMap = new HashMap<>();
        Map<String, GhostDrop> nameMap = new HashMap<>();
        for (GhostDrop d : values()) {
            idMap.put(d.skyblockId, d);
            nameMap.put(d.matchName.toLowerCase(Locale.ROOT), d);
        }
        BY_ID = Collections.unmodifiableMap(idMap);
        BY_NAME = Collections.unmodifiableMap(nameMap);
    }

    GhostDrop(String skyblockId, String displayName, String bazaarId, double defaultNpcPrice,
              boolean isCoins, Item iconItem, String matchName) {
        this.skyblockId = skyblockId;
        this.displayName = displayName;
        this.bazaarId = bazaarId;
        this.defaultNpcPrice = defaultNpcPrice;
        this.isCoins = isCoins;
        this.iconItem = iconItem;
        this.matchName = matchName;
    }

    /** Gem tiers are counted in Flawed units, so auto-crafting never adds or loses value. */
    public record Stack(GhostDrop drop, double factor) {}

    public static Stack resolveStack(String skyblockId, String cleanName) {
        String key = skyblockId != null && !skyblockId.isEmpty()
                ? skyblockId.toUpperCase(Locale.ROOT)
                : cleanName == null ? "" : cleanName.trim().toUpperCase(Locale.ROOT)
                        .replaceFirst("^[^A-Z]+", "").replace("GEMSTONE", "GEM").replace(' ', '_');
        String[] p = key.split("_", 2);
        if (p.length == 2 && p[1].endsWith("_GEM")) {
            double factor = switch (p[0]) {
                case "ROUGH" -> 1.0 / 80.0;
                case "FLAWED" -> 1.0;
                case "FINE" -> 80.0;
                case "FLAWLESS" -> 6400.0;
                case "PERFECT" -> 32000.0;
                default -> 0.0;
            };
            GhostDrop base = BY_ID.get("FLAWED_" + p[1]);
            if (base != null && factor > 0.0) return new Stack(base, factor);
        }
        GhostDrop drop = resolve(skyblockId, cleanName);
        return drop == null ? null : new Stack(drop, 1.0);
    }

    public boolean isGem() {
        return name().startsWith("FLAWED_");
    }

    /** Lazy: ItemStacks may only be built after item components are bound (in a world). */
    public ItemStack icon() {
        if (iconStack == null) iconStack = new ItemStack(iconItem);
        return iconStack;
    }

    public static GhostDrop fromSkyblockId(String id) {
        if (id == null || id.isEmpty()) return null;
        return BY_ID.get(id.toUpperCase(Locale.ROOT));
    }

    /** Fallback strict exact-name lookup (never fuzzy-matches unrelated items!). */
    public static GhostDrop fromCleanItemName(String cleanName) {
        if (cleanName == null || cleanName.isEmpty()) return null;
        String norm = cleanName.trim().toLowerCase(Locale.ROOT);
        GhostDrop exact = BY_NAME.get(norm);
        if (exact != null) return exact;
        // Strip leading rarity/symbol prefixes that Hypixel adds to gemstone names (e.g. "☘ Fine Jade Gemstone")
        for (GhostDrop d : values()) {
            if (d.isCoins) continue;
            String needle = d.matchName.toLowerCase(Locale.ROOT);
            if (norm.equals(needle) || norm.endsWith(" " + needle)) {
                return d;
            }
        }
        return null;
    }

    /** Strictly resolves either by Skyblock ID or by exact cleaned item name. */
    public static GhostDrop resolve(String skyblockId, String cleanName) {
        GhostDrop byId = fromSkyblockId(skyblockId);
        if (byId != null) return byId;
        // Only fall back to name if Skyblock ID wasn't present
        if (skyblockId == null || skyblockId.isEmpty()) {
            return fromCleanItemName(cleanName);
        }
        return null;
    }
}
