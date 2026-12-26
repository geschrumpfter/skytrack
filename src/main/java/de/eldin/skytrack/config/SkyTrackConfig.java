package de.eldin.skytrack.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.eldin.skytrack.forge.ForgeBook;
import de.eldin.skytrack.forge.ForgeCategory;
import de.eldin.skytrack.forge.ForgeShopping;
import de.eldin.skytrack.hit.HitConfig;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SkyTrackConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("skytrack.json");

    // Master & Activity settings (Images 2 & 3)
    public boolean ghostEnabled = true;
    public PriceSource priceSource = PriceSource.INSTANT_SELL;
    public double bazaarTaxPercent = 1.125; // with Bazaar Flipper I
    public boolean taxDefaultUpdated = false;
    public DisplayMode displayMode = DisplayMode.SESSION;
    public boolean pauseAfterInactivity = true;
    public int inactivityTimeSeconds = 60;
    public int maximumItems = 8;

    // Details settings (Image 3)
    public boolean showItemIcons = true;
    public QuantityPosition quantityPosition = QuantityPosition.RIGHT;
    public boolean highlightChanges = true;
    public boolean showBackground = true;
    public boolean showPetSection = true;
    public boolean showInventoryControls = true;
    public boolean compactHeroNumber = false;
    public boolean ghostBoxes = true;

    public HitConfig hit = new HitConfig();

    // God Potion and Booster Cookie
    public boolean showBuffTimers = true;
    public boolean buffWarnings = true;
    public long godPotionFullMs = 0L; // time that means a full ring
    public long cookieFullMs = 0L;

    // Pet value
    public boolean showPetValue = true;
    public boolean countPetValue = false;

    // Forge
    public Set<ForgeCategory> forgeHidden = EnumSet.noneOf(ForgeCategory.class);
    public ForgeBook.Sort forgeSort = ForgeBook.Sort.PER_HOUR;
    public double forgeMaxCost = 0.0; // 0 = no limit
    public boolean forgeOrders = false; // buy orders and sell offers instead of instant prices
    public int forgeVisitMinutes = 60;
    public int forgeSlots = ForgeShopping.MAX_SLOTS; // slots to fill with the shopping list
    public double quickForgePercent = 0.0;
    public double kineticSeconds = 0.0; // read from the Gemstone Gauntlet

    // Where to show the HUD
    public boolean onlyInTheMist = true;
    public boolean showInAllAreasPreview = false;

    // Magic Find cap for Ghosts (The Mist) — customizable
    public int maxMagicFindGhosts = 450;

    // Pet leveling settings
    public boolean allDragonsMax200 = false;
    public double petXpMultiplier = 1.0; // Extra multiplier override (e.g. 1.5 for 50% combat xp boost pet item if tab doesn't show exact xp)
    public boolean showCombatXpBoostNote = true;

    // HUD layout & transform
    public int hudX = 12;
    public int hudY = 12;
    public int hudScreenWidth = 0; // window size the position was chosen in, 0 = unknown
    public int hudScreenHeight = 0;
    public Map<String, int[]> hudPlaces = new HashMap<>(); // exact place per window size
    public float hudScale = 0.85f;
    public boolean blurBackground = true;
    public boolean blurStarting = false; // see GlassBlur.init
    public boolean blurProven = false;

    public boolean autoUpdate = true;

    // Hotkeys
    public int openHudEditorKeyCode = -1; // Unbound

    // Ordered Summary Lines (Image 3 — includes Avg. Magic Find!)
    public List<SummaryLineType> summaryLines = defaultSummaryLines();

    public static List<SummaryLineType> defaultSummaryLines() {
        return new ArrayList<>(List.of(
                SummaryLineType.TOTAL_PROFIT,
                SummaryLineType.UPTIME,
                SummaryLineType.KILLED,
                SummaryLineType.AVG_MAGIC_FIND,
                SummaryLineType.COMBAT_LEVEL,
                SummaryLineType.NEXT_COMBAT_LEVEL,
                SummaryLineType.TOTAL_COMBAT_XP
        ));
    }

    public static SkyTrackConfig load() {
        if (Files.exists(CONFIG_PATH)) {
            try {
                String json = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
                SkyTrackConfig cfg = GSON.fromJson(json, SkyTrackConfig.class);
                if (cfg != null) {
                    cfg.sanitize();
                    return cfg;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to load skytrack.json, using defaults: {}", e.getMessage());
            }
        }
        SkyTrackConfig cfg = new SkyTrackConfig();
        cfg.save();
        return cfg;
    }

    public void sanitize() {
        if (priceSource == null) priceSource = PriceSource.INSTANT_SELL;
        if (displayMode == null) displayMode = DisplayMode.SESSION;
        if (quantityPosition == null) quantityPosition = QuantityPosition.RIGHT;
        if (inactivityTimeSeconds < 10) inactivityTimeSeconds = 10;
        if (inactivityTimeSeconds > 600) inactivityTimeSeconds = 600;
        if (maximumItems < 1) maximumItems = 1;
        if (maximumItems > 20) maximumItems = 20;
        if (maxMagicFindGhosts < 100) maxMagicFindGhosts = 100;
        if (maxMagicFindGhosts > 1000) maxMagicFindGhosts = 1000;
        if (hit == null) hit = new HitConfig();
        hit.sanitize();
        if (forgeHidden == null) forgeHidden = EnumSet.noneOf(ForgeCategory.class);
        forgeHidden.remove(null);
        if (forgeSort == null) forgeSort = ForgeBook.Sort.PER_HOUR;
        forgeSlots = Math.max(1, Math.min(ForgeShopping.MAX_SLOTS, forgeSlots));
        forgeVisitMinutes = Math.max(5, Math.min(1440, forgeVisitMinutes));
        quickForgePercent = Math.max(0.0, Math.min(30.0, quickForgePercent));
        if (hudPlaces == null) hudPlaces = new HashMap<>();
        if (!taxDefaultUpdated) {
            // 2.1.0 saved its default of 1.25; replace it once
            if (bazaarTaxPercent == 1.25) bazaarTaxPercent = 1.125;
            taxDefaultUpdated = true;
            save();
        }
        bazaarTaxPercent = Math.max(0.0, Math.min(5.0, bazaarTaxPercent));
        if (hudScale < 0.5f) hudScale = 0.5f;
        if (hudScale > 2f) hudScale = 2f;
        if (petXpMultiplier < 0.1) petXpMultiplier = 0.1;
        if (petXpMultiplier > 5.0) petXpMultiplier = 5.0;
        if (summaryLines == null) {
            summaryLines = defaultSummaryLines();
        } else {
            summaryLines.removeIf(java.util.Objects::isNull);
        }
    }

    private transient long changedMs = 0L;

    /** Marks the settings as changed; {@link #flushIfDue} writes them once changes have stopped. */
    public void save() {
        changedMs = System.currentTimeMillis();
    }

    public void flushIfDue(long now) {
        if (changedMs != 0L && now - changedMs > 1000L) flush();
    }

    public void flush() {
        changedMs = 0L;
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save skytrack.json: {}", e.getMessage());
        }
    }

    public void resetHudPosition() {
        this.hudX = 12;
        this.hudY = 12;
        this.hudScreenWidth = 0;
        this.hudScreenHeight = 0;
        this.hudPlaces.clear();
        this.hudScale = 0.85f;
        save();
    }
}
