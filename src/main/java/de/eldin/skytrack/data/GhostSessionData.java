package de.eldin.skytrack.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.eldin.skytrack.config.DisplayMode;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Persistent Session & Total (Lifetime) tracking state for Ghosts.
 */
public final class GhostSessionData {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DATA_PATH = FabricLoader.getInstance().getConfigDir().resolve("skytrack_ghosts.json");

    public Bucket session = new Bucket();
    public Bucket total = new Bucket();

    // Goal: coins to earn from the moment it was set (goalStart = total at that moment)
    public double goalCoins = 0.0;
    public Bucket goalStart = null;
    public boolean goalReached = false;

    // Live Combat & Pet progression snapshot
    public int combatLevel = -1;
    public double combatProgressPercent = 0.0;
    public double combatCurrentLevelXp = 0.0;
    public double combatRequiredLevelXp = 0.0;

    public String activePetName = "";
    public String activePetRarity = "LEGENDARY";
    public int activePetLevel = -1;
    public double activePetProgressPercent = 0.0;
    public double activePetCurrentLevelXp = 0.0;
    public double activePetRequiredLevelXp = 0.0;

    // Runtime-only highlight timestamps (ms) for item flash animation
    private transient final EnumMap<GhostDrop, Long> lastDropFlashMs = new EnumMap<>(GhostDrop.class);
    private transient boolean dirty = false;

    public static final class Bucket {
        public Map<String, Double> drops = new HashMap<>();
        public long uptimeMs = 0L;
        public long kills = 0L;
        public double combatXpGained = 0.0;
        public double petXpGained = 0.0;
        /** Pet XP per pet: "GOLDEN_DRAGON;LEGENDARY", with "+" at the end from level 100. */
        public Map<String, Double> petXp = new HashMap<>();
        public double magicFindSum = 0.0;
        public long magicFindSamples = 0L;
        public double rareDropMfSum = 0.0;
        public long rareDropMfSamples = 0L;

        Bucket copy() {
            Bucket b = new Bucket();
            b.drops.putAll(drops);
            b.petXp.putAll(petXp);
            b.uptimeMs = uptimeMs;
            return b;
        }

        /** Brings data of older versions up to date. */
        void migrate(String petKey) {
            if (drops == null) drops = new HashMap<>();
            // 1M coin drops are plain coins now
            Double cash = drops.remove("BAG_OF_CASH");
            if (cash != null && cash > 0.0) drops.merge(GhostDrop.COINS.skyblockId, cash * 1_000_000.0, Double::sum);
            // Until 1.0.3 gems were stored per tier; now everything is in Flawed units
            for (GhostDrop drop : GhostDrop.values()) {
                if (!drop.isGem()) continue;
                Double fine = drops.remove(drop.skyblockId.replace("FLAWED_", "FINE_"));
                if (fine != null && fine > 0.0) drops.merge(drop.skyblockId, fine * 80.0, Double::sum);
            }
            Double boots = drops.remove("GHOSTLY_BOOTS");
            if (boots != null && boots > 0.0) drops.merge(GhostDrop.GHOSTLY_BOOTS.skyblockId, boots, Double::sum);
            if (petXp == null) petXp = new HashMap<>();
            if (petXp.isEmpty() && petXpGained > 0.0 && petKey != null) petXp.put(petKey, petXpGained);
        }

        public void addDrop(GhostDrop drop, double amount) {
            if (drop == null || amount <= 0.0) return;
            drops.merge(drop.skyblockId, amount, Double::sum);
        }

        public double getDrop(GhostDrop drop) {
            return drops.getOrDefault(drop.skyblockId, 0.0);
        }

        public double averageMagicFind() {
            // Prefer time-weighted samples; blend in rare-drop MF if present and no tab samples exist
            if (magicFindSamples > 0L) {
                return magicFindSum / magicFindSamples;
            }
            if (rareDropMfSamples > 0L) {
                return rareDropMfSum / rareDropMfSamples;
            }
            return 0.0;
        }

        public void sampleMagicFind(double mf) {
            if (mf > 0.0 && mf < 1500.0) {
                magicFindSum += mf;
                magicFindSamples++;
            }
        }

        public void sampleRareDropMagicFind(double mf) {
            if (mf > 0.0 && mf < 1500.0) {
                rareDropMfSum += mf;
                rareDropMfSamples++;
                // Also record into main sum with a weight so rare drop MF stays reflected
                magicFindSum += mf;
                magicFindSamples++;
            }
        }

        public double uptimeHours() {
            return uptimeMs / 3_600_000.0;
        }

        public void clear() {
            drops.clear();
            uptimeMs = 0L;
            kills = 0L;
            combatXpGained = 0.0;
            petXpGained = 0.0;
            petXp.clear();
            magicFindSum = 0.0;
            magicFindSamples = 0L;
            rareDropMfSum = 0.0;
            rareDropMfSamples = 0L;
        }
    }

    public Bucket bucket(DisplayMode mode) {
        return mode == DisplayMode.TOTAL ? total : session;
    }

    public void recordDrop(GhostDrop drop, double amount) {
        if (drop == null || amount <= 0.0) return;
        session.addDrop(drop, amount);
        total.addDrop(drop, amount);
        lastDropFlashMs.put(drop, System.currentTimeMillis());
        dirty = true;
    }

    public void recordKills(long kills) {
        session.kills += kills;
        total.kills += kills;
        dirty = true;
    }

    public void recordCombatXp(double xp) {
        if (xp <= 0.0) return;
        session.combatXpGained += xp;
        total.combatXpGained += xp;
        dirty = true;
    }

    public void recordPetXp(double xp) {
        if (xp <= 0.0) return;
        session.petXpGained += xp;
        total.petXpGained += xp;
        String key = petKey();
        if (key != null) {
            session.petXp.merge(key, xp, Double::sum);
            total.petXp.merge(key, xp, Double::sum);
        }
        dirty = true;
    }

    /** Key of the active pet in {@link Bucket#petXp}. */
    public String petKey() {
        if (activePetName == null || activePetName.isEmpty()) return null;
        String id = activePetName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        return id + ";" + petRarity().name() + (activePetLevel >= 100 ? "+" : "");
    }

    public void setGoal(double coins) {
        goalCoins = Math.max(0.0, coins);
        goalStart = coins > 0.0 ? total.copy() : null;
        goalReached = false;
        dirty = true;
        save();
    }

    public void recordMagicFindSample(double mf) {
        session.sampleMagicFind(mf);
        total.sampleMagicFind(mf);
        dirty = true;
    }

    public void recordRareDropMagicFind(double mf) {
        session.sampleRareDropMagicFind(mf);
        total.sampleRareDropMagicFind(mf);
        dirty = true;
    }

    public void addUptime(long deltaMs) {
        if (deltaMs <= 0L) return;
        session.uptimeMs += deltaMs;
        total.uptimeMs += deltaMs;
        dirty = true;
    }

    public float getFlashIntensity(GhostDrop drop) {
        Long ts = lastDropFlashMs.get(drop);
        if (ts == null) return 0f;
        long elapsed = System.currentTimeMillis() - ts;
        if (elapsed >= 1400L) return 0f;
        return 1f - (elapsed / 1400f);
    }

    public void resetSession() {
        session.clear();
        lastDropFlashMs.clear();
        dirty = true;
        save();
    }

    public void resetAll() {
        session.clear();
        total.clear();
        if (goalStart != null) goalStart.clear();
        lastDropFlashMs.clear();
        dirty = true;
        save();
    }

    public SkyblockData.PetRarity petRarity() {
        return SkyblockData.PetRarity.fromString(activePetRarity);
    }

    public boolean isDirty() {
        return dirty;
    }

    public static GhostSessionData load() {
        if (Files.exists(DATA_PATH)) {
            try {
                String json = Files.readString(DATA_PATH, StandardCharsets.UTF_8);
                GhostSessionData data = GSON.fromJson(json, GhostSessionData.class);
                if (data != null) {
                    if (data.session == null) data.session = new Bucket();
                    if (data.total == null) data.total = new Bucket();
                    data.session.migrate(data.petKey());
                    data.total.migrate(data.petKey());
                    if (data.goalStart != null) data.goalStart.migrate(null);
                    return data;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to load skytrack_ghosts.json, starting fresh: {}", e.getMessage());
            }
        }
        return new GhostSessionData();
    }

    public void save() {
        try {
            Files.createDirectories(DATA_PATH.getParent());
            Files.writeString(DATA_PATH, GSON.toJson(this), StandardCharsets.UTF_8);
            dirty = false;
        } catch (IOException e) {
            LOGGER.warn("Failed to save skytrack_ghosts.json: {}", e.getMessage());
        }
    }
}
