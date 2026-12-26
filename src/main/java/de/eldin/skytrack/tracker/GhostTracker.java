package de.eldin.skytrack.tracker;

import de.eldin.skytrack.config.DisplayMode;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.data.GhostDrop;
import de.eldin.skytrack.data.GhostSessionData;
import de.eldin.skytrack.data.SkyblockData;
import de.eldin.skytrack.forge.ForgeBook;
import de.eldin.skytrack.forge.ForgeShopping;
import de.eldin.skytrack.forge.ForgeSlots;
import de.eldin.skytrack.market.SkyblockPriceService;
import de.eldin.skytrack.util.FormatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Core Ghost grinding tracker engine:
 * - Detects The Mist (Dwarven Mines) via sidebar scoreboard
 * - Strictly tracks ONLY GhostDrop items via inventory diff + chat/sack parsing
 * - Tracks purse coin deltas, including the 1M coin drops
 * - Tracks time-weighted + rare-drop Magic Find for Avg. Magic Find
 * - Tracks Combat XP / Level / ETA and Pet XP / Level / Max Level (100 normal / 200 Dragon)
 * - Auto-pauses after configurable inactivity
 */
public final class GhostTracker {
    private static final Pattern SACK_LINE = Pattern.compile("([+-][\\d,]+)\\s+(.+?)\\s*\\(");
    private static final Pattern SACK_HIDDEN = Pattern.compile("\\+([\\d,]+) other items?");
    /** Rough, Flawed, Fine, Flawless, Perfect in Flawed units; see GhostDrop.resolveStack. */
    private static final double[] GEM_FACTORS = {1.0 / 80.0, 1.0, 80.0, 6400.0, 32000.0};
    private static final Pattern COMBO = Pattern.compile("^\\+(\\d+) Kill Combo|You reached an? (\\d+) Kill Combo");
    private static final Pattern KINETIC = Pattern.compile("Forge Timers by ([\\d.]+)s");
    private static final Pattern SHARD_LINE = Pattern.compile(
            "^(?:SHARD|CHARM|SALT|CAPTURE|LOOT SHARE|NAGA|You (?:caught|charmed|captured|received))[^\\n]*?Ghost Shards?.*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SHARD_AMOUNT = Pattern.compile(
            "(?:\\bx(\\d+)|\\b(\\d+)x?)\\s+(?:EPIC\\s+)?Ghost Shard|Ghost Shards?\\s*x(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAB_COMBAT = Pattern.compile("^\\s*Combat (\\d{1,2}):\\s*([\\d.]+)?");
    private long lastTabReadMs = 0L;
    private long lastTabLogMs = 0L;
    private long lastMillionMs = 0L;
    private boolean sackMenuOnly = true;
    private final EnumMap<GhostDrop, List<double[]>> putIntoSack = new EnumMap<>(GhostDrop.class);
    private final EnumMap<GhostDrop, List<double[]>> takenFromSack = new EnumMap<>(GhostDrop.class);
    // Reading an item's NBT copies it, so the result is kept per slot until the stack changes
    private ItemStack[] slotStacks = new ItemStack[0];
    private GhostDrop.Stack[] slotDrops = new GhostDrop.Stack[0];
    private final KillCounter killCounter = new KillCounter();
    private final BuffTimers buffs;
    private final ForgeSlots forgeSlots = new ForgeSlots();
    private final ForgeShopping forgeShopping = new ForgeShopping();
    private final SkyTrackConfig config;
    private final GhostSessionData data;
    private final SkyblockPriceService prices;

    // Runtime state
    private boolean manuallyPaused = false;
    private boolean autoPaused = false;
    private boolean inTheMist = false;
    private boolean inDwarvenMines = false;
    private boolean inSkyblock = false;
    private String currentLocation = "Unknown";

    private long lastTickMs = 0L;
    private long lastActivityMs = 0L;
    private long lastTabPollMs = 0L;
    private long lastSaveMs = 0L;
    private long lastScreenOpenMs = 0L;
    private boolean wasContainerOpen = false;

    private double lastPurse = -1.0;
    private double latestMagicFind = 0.0;
    private boolean hasSnapshot = false;
    private final EnumMap<GhostDrop, Double> prevInventory = new EnumMap<>(GhostDrop.class);
    // Dedup: one drop can show up as chat line AND inventory/sack gain, in either order.
    private final EnumMap<GhostDrop, List<double[]>> unmatchedChat = new EnumMap<>(GhostDrop.class);
    private final EnumMap<GhostDrop, List<double[]>> unmatchedGain = new EnumMap<>(GhostDrop.class);
    private static final long INVENTORY_MATCH_MS = 3000L;
    private static final long SACK_MATCH_MS = 35_000L;
    private double lastPetTabXp = -1.0;
    private int lastPetTabLevel = -1;
    private String lastPetTabName = "";
    private boolean sawExactPetXpThisSession = false;

    public GhostTracker(SkyTrackConfig config, GhostSessionData data, SkyblockPriceService prices) {
        this.config = config;
        this.data = data;
        this.prices = prices;
        prices.setTax(() -> config.bazaarTaxPercent);
        this.buffs = new BuffTimers(config);
        this.lastTickMs = System.currentTimeMillis();
        this.lastSaveMs = this.lastTickMs;
    }

    public void onClientTick(Minecraft client) {
        long now = System.currentTimeMillis();
        long dt = Math.min(1000L, Math.max(0L, now - lastTickMs));
        lastTickMs = now;
        config.flushIfDue(now);

        if (client.player == null || client.level == null) {
            hasSnapshot = false;
            lastPurse = -1.0;
            inTheMist = false;
            inDwarvenMines = false;
            inSkyblock = false;
            return;
        }

        // Update scoreboard location & purse every ~250ms (cheap!)
        if (now - lastTabPollMs >= 250L) {
            readScoreboard(client);
            if (now - lastTabReadMs >= 1000L) {
                lastTabReadMs = now;
                readTabList(client, now);
                if (inSkyblock) buffs.read(client, now);
                notices(client);
            }
            lastTabPollMs = now;
        }

        // Auto-save every 30s if dirty
        if (data.isDirty() && now - lastSaveMs >= 30_000L) {
            data.save();
            lastSaveMs = now;
        }

        if (!config.ghostEnabled) return;

        // Auto-pause / uptime. Runs before the container check: time in menus is still grinding time.
        if (!manuallyPaused && lastActivityMs > 0L && zoneActive(now)) {
            autoPaused = config.pauseAfterInactivity
                    && (now - lastActivityMs) > config.inactivityTimeSeconds * 1000L;
            if (!autoPaused) data.addUptime(dt);
        }

        // Own inventory: keep the baseline and diff after closing. Other menus: ignore and re-baseline.
        Screen currentScreen = client.gui.screen();
        if (currentScreen instanceof InventoryScreen) return;
        if (currentScreen instanceof AbstractContainerScreen<?>) {
            wasContainerOpen = true;
            // Moving items between inventory and sacks is not farming; everything else may be a trade
            sackMenuOnly &= currentScreen.getTitle().getString().contains("Sack");
            if (!sackMenuOnly) lastScreenOpenMs = now;
            return;
        }
        if (wasContainerOpen) {
            wasContainerOpen = false;
            if (sackMenuOnly) rememberSackMoves(client.player.getInventory(), now);
            sackMenuOnly = true;
            snapshotInventory(client.player.getInventory());
            hasSnapshot = true;
            return;
        }

        // Inventory diff ONLY when inside The Mist (or preview-all-areas mode for testing)
        boolean trackingZone = inTheMist || config.showInAllAreasPreview;
        if (!trackingZone) {
            snapshotInventory(client.player.getInventory());
            hasSnapshot = true;
            return;
        }

        // Diff strictly GhostDrop items
        if (!manuallyPaused) {
            diffInventoryForGhostDrops(client.player.getInventory(), now);
        } else {
            snapshotInventory(client.player.getInventory());
            hasSnapshot = true;
        }
    }

    public void onGameMessage(Component message, boolean overlay) {
        if (!config.ghostEnabled || message == null) return;
        String raw = message.getString();
        long now = System.currentTimeMillis();
        DebugLog.log(overlay ? "BAR" : "CHAT", raw);

        if (overlay) {
            SkyblockTextParser.CombatXpEvent xp = SkyblockTextParser.parseCombatXp(raw);
            if (xp != null) onCombatXp(xp, inTheMist || config.showInAllAreasPreview, now);
            return;
        }

        // Normal chat message: Rare Drops, 1M coin drop, Pet messages
        boolean trackingZone = zoneActive(now);

        SkyblockTextParser.PetInfo petChat = SkyblockTextParser.parsePetChatMessage(raw);
        if (petChat != null) {
            if (!petChat.name().isEmpty()) {
                data.activePetName = petChat.name();
                data.activePetRarity = petChat.rarity().name();
            }
            if (petChat.level() > 0) {
                data.activePetLevel = petChat.level();
            }
        }

        if (!trackingZone || manuallyPaused) return;

        // 1,000,000 coin materialization drop (modern Bag of Cash replacement)
        double millionDrop = SkyblockTextParser.parseGhostMillionDrop(raw);
        if (millionDrop > 0.0) {
            markActivity(now);
            data.recordDrop(GhostDrop.COINS, millionDrop);
            lastMillionMs = now;
            return;
        }

        if (FormatUtil.stripColor(raw).startsWith("[Sacks]")) {
            readSackGains(message, now);
            return;
        }

        String clean = FormatUtil.stripColor(raw).trim();
        Matcher combo = COMBO.matcher(clean);
        if (combo.find()) {
            boolean over = combo.group(1) == null;
            long missed = killCounter.combo(Integer.parseInt(over ? combo.group(2) : combo.group(1)), over);
            if (missed > 0) {
                DebugLog.log("KILLS", missed + " added from combo");
                data.recordKills(missed);
            }
            return;
        }
        if (SHARD_LINE.matcher(clean).matches()) {
            Matcher am = SHARD_AMOUNT.matcher(clean);
            double amount = 1.0;
            if (am.find()) {
                String n = am.group(1) != null ? am.group(1) : am.group(2) != null ? am.group(2) : am.group(3);
                amount = SkyblockTextParser.parseNumber(n);
            }
            markActivity(now);
            data.recordDrop(GhostDrop.GHOST_SHARD, amount);
            return;
        }

        // Rare drop chat line with Magic Find
        SkyblockTextParser.RareDropEvent rare = SkyblockTextParser.parseRareDrop(raw);
        if (rare != null) {
            if (rare.magicFind() > 0.0) {
                latestMagicFind = rare.magicFind();
                data.recordRareDropMagicFind(rare.magicFind());
            }
            GhostDrop.Stack stack = GhostDrop.resolveStack("", rare.itemName());
            if (stack != null) {
                markActivity(now);
                double units = rare.amount() * stack.factor();
                if (stack.drop() == GhostDrop.GHOST_SHARD) {
                    data.recordDrop(stack.drop(), units);
                } else {
                    double fresh = units - consume(unmatchedGain, stack.drop(), units, now, INVENTORY_MATCH_MS);
                    if (fresh > 0) {
                        data.recordDrop(stack.drop(), fresh);
                        remember(unmatchedChat, stack.drop(), fresh, now);
                    }
                }
            }
        }
    }

    private void onCombatXp(SkyblockTextParser.CombatXpEvent xp, boolean count, long now) {
        double position = -1, required = 0;
        if (xp.requiredXp() >= 0) {
            position = xp.currentXp();
            required = xp.requiredXp();
        } else if (data.combatLevel >= 0 && data.combatLevel < SkyblockData.MAX_COMBAT_LEVEL) {
            required = SkyblockData.COMBAT_XP_PER_LEVEL[data.combatLevel];
            position = xp.percent() / 100.0 * required;
        }
        KillCounter.Result result = killCounter.message(xp.gained(), position, required, count, now);
        if (!result.fresh()) return;

        // New kills end a manual pause
        manuallyPaused = false;
        markActivity(now);
        data.recordCombatXp(result.xp());
        data.recordKills(result.kills());

        if (xp.requiredXp() > 0) {
            data.combatCurrentLevelXp = xp.currentXp();
            data.combatRequiredLevelXp = xp.requiredXp();
            data.combatProgressPercent = xp.percent();
            inferCombatLevelFromRequired(xp.requiredXp());
        } else if (xp.percent() > 0) {
            data.combatProgressPercent = xp.percent();
            data.combatRequiredLevelXp = 0.0;
        }
        if (!sawExactPetXpThisSession) {
            double factor = SkyblockData.isCombatPet(data.activePetName) ? 1.0 : 0.25;
            data.recordPetXp(result.xp() * factor * config.petXpMultiplier);
        }
    }

    /** Chat messages: buff warnings and a reached goal. */
    private void notices(Minecraft client) {
        String text = buffs.pollNotice();
        if (text != null && config.buffWarnings) say(client, "§c" + text);
        if (data.goalCoins > 0.0 && !data.goalReached && getGoalProfit() >= data.goalCoins) {
            data.goalReached = true;
            data.save();
            say(client, "§aGoal reached: " + FormatUtil.compact(data.goalCoins) + " coins!");
        }
    }

    private static void say(Minecraft client, String text) {
        try {
            client.player.sendSystemMessage(Component.literal("§6[SkyTrack] " + text));
        } catch (LinkageError ignored) {
            // Only a message
        }
    }

    /** In The Mist, or recently farming there (death, respawn) until the inactivity time runs out. */
    private boolean zoneActive(long now) {
        return inTheMist || config.showInAllAreasPreview
                || (lastActivityMs > 0L && now - lastActivityMs <= config.inactivityTimeSeconds * 1000L);
    }

    private void remember(Map<GhostDrop, List<double[]>> map, GhostDrop drop, double amount, long now) {
        map.computeIfAbsent(drop, k -> new ArrayList<>()).add(new double[]{now, amount});
    }

    /** Uses up to max units of entries younger than windowMs and returns how much was used. */
    private double consume(Map<GhostDrop, List<double[]>> map, GhostDrop drop, double max, long now, long windowMs) {
        List<double[]> list = map.get(drop);
        if (list == null) return 0.0;
        list.removeIf(e -> now - e[0] > SACK_MATCH_MS || e[1] <= 0.0);
        double used = 0.0;
        for (double[] e : list) {
            if (now - e[0] > windowMs || used >= max) continue;
            double take = Math.min(e[1], max - used);
            e[1] -= take;
            used += take;
        }
        return used;
    }

    /** Gems change in both directions (auto-crafting moves them), so their net change is booked. */
    private void book(GhostDrop drop, double units, long now) {
        if (units > 0) {
            if (inTheMist) markActivity(now);
            data.recordDrop(drop, units);
        } else {
            for (GhostSessionData.Bucket b : List.of(data.session, data.total)) {
                // May go below zero for a moment when a removal is reported before the craft result
                b.drops.put(drop.skyblockId, b.getDrop(drop) + units);
            }
        }
    }

    /** The sack message will list these moves later as gains and losses; they must not count again. */
    private void rememberSackMoves(Inventory inv, long now) {
        EnumMap<GhostDrop, Double> current = countGhostDropsInInventory(inv);
        for (GhostDrop drop : GhostDrop.values()) {
            double delta = current.getOrDefault(drop, 0.0) - prevInventory.getOrDefault(drop, 0.0);
            if (delta < 0) remember(putIntoSack, drop, -delta, now);
            if (delta > 0) remember(takenFromSack, drop, delta, now);
        }
    }

    private static String gemKey(GhostDrop drop, double factor) {
        return drop.name() + factor;
    }

    /** Items going straight into sacks never reach the inventory; they are listed in the hover text. */
    private void readSackGains(Component message, long now) {
        Set<String> hovers = new LinkedHashSet<>();
        for (Component part : message.toFlatList()) {
            if (part.getStyle().getHoverEvent() instanceof HoverEvent.ShowText show) {
                hovers.add(FormatUtil.stripColor(show.value().getString()));
            }
        }
        boolean menuUsed = now - lastScreenOpenMs <= SACK_MATCH_MS;
        EnumMap<GhostDrop, Double> net = new EnumMap<>(GhostDrop.class);
        Map<String, Double> added = new HashMap<>(), removed = new HashMap<>();
        double hidden = 0.0;
        for (String hover : hovers) {
            DebugLog.log("SACK", hover);
            Matcher other = SACK_HIDDEN.matcher(hover);
            if (other.find()) hidden += SkyblockTextParser.parseNumber(other.group(1));
            Matcher m = SACK_LINE.matcher(hover);
            while (m.find()) {
                GhostDrop.Stack stack = GhostDrop.resolveStack("", m.group(2));
                if (stack == null || stack.drop().isCoins) continue;
                double amount = SkyblockTextParser.parseNumber(m.group(1).replace("+", ""));
                if (stack.drop().isGem()) {
                    (amount > 0 ? added : removed).merge(gemKey(stack.drop(), stack.factor()), Math.abs(amount), Double::sum);
                } else if (amount < 0) {
                    continue;
                }
                net.merge(stack.drop(), amount * stack.factor(), Double::sum);
            }
        }
        // Hypixel shows at most 15 lines and sums up the rest as "+2 other items". Crafted gems that
        // are missing from the list can be told from the lower tier that was used up for them.
        for (GhostDrop drop : GhostDrop.values()) {
            if (!drop.isGem()) continue;
            for (int i = 1; i < GEM_FACTORS.length && hidden > 0.0; i++) {
                double lower = GEM_FACTORS[i - 1], factor = GEM_FACTORS[i];
                double crafted = Math.floor(removed.getOrDefault(gemKey(drop, lower), 0.0) * lower / factor + 1.0e-6);
                double missing = Math.min(hidden, crafted - added.getOrDefault(gemKey(drop, factor), 0.0));
                if (missing <= 0.0) continue;
                hidden -= missing;
                net.merge(drop, missing * factor, Double::sum);
                DebugLog.log("HIDDEN", drop.name() + " x" + factor + ": " + missing);
            }
        }
        net.forEach((drop, units) -> {
            if (units > 0) units -= consume(putIntoSack, drop, units, now, SACK_MATCH_MS);
            else units += consume(takenFromSack, drop, -units, now, SACK_MATCH_MS);
            // A net loss right after using a menu is a sale or withdrawal; crafting nets to zero
            if (units < 0 && menuUsed) return;
            if (units > 0) units -= consume(unmatchedChat, drop, units, now, SACK_MATCH_MS);
            if (units != 0) book(drop, units, now);
        });
    }

    private void readScoreboard(Minecraft client) {
        if (client.level == null) return;
        Scoreboard sb = client.level.getScoreboard();
        Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) {
            inSkyblock = false;
            inTheMist = false;
            inDwarvenMines = false;
            return;
        }

        String title = FormatUtil.stripColor(obj.getDisplayName().getString()).toUpperCase(Locale.ROOT);
        inSkyblock = title.contains("SKYBLOCK");

        boolean foundMist = false;
        boolean foundDwarven = false;
        double purseFound = -1.0;

        for (PlayerScoreEntry entry : sb.listPlayerScores(obj)) {
            String owner = entry.owner();
            PlayerTeam team = sb.getPlayersTeam(owner);
            String line = PlayerTeam.formatNameForTeam(team, Component.literal(owner)).getString();
            String clean = FormatUtil.stripColor(line);

            if (clean.contains("The Mist")) {
                foundMist = true;
                currentLocation = "The Mist";
            } else if (clean.contains("Dwarven Mines")) {
                foundDwarven = true;
                if (!foundMist) currentLocation = "Dwarven Mines";
            } else if (clean.contains("⏣") && !foundMist) {
                currentLocation = clean.replace("⏣", "").trim();
            }

            Double p = SkyblockTextParser.parsePurse(clean);
            if (p != null) {
                purseFound = p;
            }
        }

        this.inTheMist = foundMist;
        this.inDwarvenMines = foundDwarven;

        long now = System.currentTimeMillis();
        if (purseFound >= 0.0) {
            if (lastPurse >= 0.0 && (inTheMist || config.showInAllAreasPreview) && !manuallyPaused
                    && (now - lastScreenOpenMs) > 2500L) {
                double delta = purseFound - lastPurse;
                // Only count realistic Ghost/Scavenger coin pickups (ignore huge AH/BZ sells)
                // The 1M drop is already counted from chat
                if (delta >= 1_000_000.0 && now - lastMillionMs < 5000L) delta -= 1_000_000.0;
                if (delta > 0.0 && delta < 1_000_000.0) {
                    markActivity(now);
                    data.recordDrop(GhostDrop.COINS, delta);
                }
            }
            lastPurse = purseFound;
        }
    }

    private void readTabList(Minecraft client, long now) {
        if (client.getConnection() == null) return;
        boolean sawPetHeader = false;
        int petLinesLeft = 0;

        // The collection is unordered; "Pet:" and its lines only make sense in tab order
        List<PlayerInfo> tab = new ArrayList<>(client.getConnection().getListedOnlinePlayers());
        tab.sort(Comparator.<PlayerInfo, String>comparing(i -> i.getTeam() == null ? "" : i.getTeam().getName())
                .thenComparing(i -> i.getProfile().name()));
        boolean logTab = now - lastTabLogMs >= 30_000L;
        if (logTab) lastTabLogMs = now;

        for (PlayerInfo info : tab) {
            Component comp = info.getTabListDisplayName();
            if (comp == null) continue;
            String raw = comp.getString();
            String clean = FormatUtil.stripColor(raw);
            if (logTab) DebugLog.log("TAB", clean);
            if (forgeSlots.line(clean)) continue;

            Matcher combat = TAB_COMBAT.matcher(clean);
            if (combat.find()) {
                data.combatLevel = (int) SkyblockTextParser.parseNumber(combat.group(1));
                if (combat.group(2) != null) data.combatProgressPercent = SkyblockTextParser.parseNumber(combat.group(2));
            }

            // Sample Magic Find
            Double mf = SkyblockTextParser.parseTabMagicFind(clean);
            if (mf != null) {
                latestMagicFind = mf;
                if ((inTheMist || config.showInAllAreasPreview) && isActivelyTracking()) {
                    data.recordMagicFindSample(mf);
                }
            }

            // Detect active pet section in Tab List
            if (clean.trim().equalsIgnoreCase("Pet:") || clean.trim().startsWith("Pet:")) {
                sawPetHeader = true;
                petLinesLeft = 3;
                continue;
            }
            if (sawPetHeader && petLinesLeft > 0) {
                petLinesLeft--;
                SkyblockTextParser.PetInfo pi = SkyblockTextParser.parsePetLineWithColor(raw);
                if (pi != null) {
                    data.activePetName = pi.name();
                    data.activePetLevel = pi.level();
                    data.activePetRarity = pi.rarity().name();
                    continue;
                }
                SkyblockTextParser.PetXpSnapshot xpSnap = SkyblockTextParser.parsePetXpLine(clean);
                if (xpSnap != null) {
                    if (xpSnap.isMax()) {
                        data.activePetProgressPercent = 100.0;
                    } else {
                        data.activePetProgressPercent = xpSnap.percent();
                        if (xpSnap.requiredXp() > 0 && xpSnap.currentXp() >= 0) {
                            data.activePetCurrentLevelXp = xpSnap.currentXp();
                            data.activePetRequiredLevelXp = xpSnap.requiredXp();

                            // Track exact Pet XP delta when same pet stays equipped
                            if (lastPetTabXp >= 0.0
                                    && data.activePetName.equals(lastPetTabName)
                                    && !manuallyPaused
                                    && (inTheMist || config.showInAllAreasPreview)) {
                                double delta = xpSnap.currentXp() - lastPetTabXp;
                                if (data.activePetLevel == lastPetTabLevel + 1 && lastPetTabLevel > 0) {
                                    delta += SkyblockData.petXpForNextLevel(data.petRarity(), lastPetTabLevel, 200);
                                }
                                if (delta > 0.0 && delta < 500_000.0
                                        && (data.activePetLevel == lastPetTabLevel || data.activePetLevel == lastPetTabLevel + 1)) {
                                    data.recordPetXp(delta);
                                    sawExactPetXpThisSession = true;
                                }
                            }
                            lastPetTabXp = xpSnap.currentXp();
                            lastPetTabLevel = data.activePetLevel;
                            lastPetTabName = data.activePetName;
                        }
                    }
                }
            }
        }
        forgeSlots.done(inTheMist && isActivelyTracking(), now);
    }

    /** Reads the current Kinetic strength from the lore, it depends on the gems in the gauntlet. */
    private void readGauntlet(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return;
        StringBuilder text = new StringBuilder();
        for (Component line : lore.lines()) text.append(FormatUtil.stripColor(line.getString())).append(' ');
        Matcher m = KINETIC.matcher(text);
        if (!m.find()) return;
        double seconds = SkyblockTextParser.parseNumber(m.group(1));
        if (seconds != config.kineticSeconds) {
            config.kineticSeconds = seconds;
            config.save();
        }
    }

    private void inferCombatLevelFromRequired(double requiredXp) {
        long rounded = Math.round(requiredXp);
        for (int lvl = 0; lvl < SkyblockData.COMBAT_XP_PER_LEVEL.length; lvl++) {
            if (Math.abs(SkyblockData.COMBAT_XP_PER_LEVEL[lvl] - rounded) <= 5) {
                data.combatLevel = lvl;
                return;
            }
        }
    }

    private void diffInventoryForGhostDrops(Inventory inv, long now) {
        EnumMap<GhostDrop, Double> current = countGhostDropsInInventory(inv);
        if (hasSnapshot) {
            for (GhostDrop drop : GhostDrop.values()) {
                if (drop.isCoins) continue;
                double delta = current.getOrDefault(drop, 0.0) - prevInventory.getOrDefault(drop, 0.0);
                if (Math.abs(delta) < 1.0e-6 || (delta < 0 && !drop.isGem())) continue;
                DebugLog.log("INV", drop.name() + " " + delta);
                if (delta > 0) {
                    markActivity(now);
                    double fresh = delta - consume(unmatchedChat, drop, delta, now, INVENTORY_MATCH_MS);
                    if (fresh > 0) {
                        book(drop, fresh, now);
                        remember(unmatchedGain, drop, fresh, now);
                    }
                } else {
                    book(drop, delta, now);
                }
            }
        }
        prevInventory.clear();
        prevInventory.putAll(current);
        hasSnapshot = true;
    }

    private void snapshotInventory(Inventory inv) {
        EnumMap<GhostDrop, Double> current = countGhostDropsInInventory(inv);
        prevInventory.clear();
        prevInventory.putAll(current);
    }

    private EnumMap<GhostDrop, Double> countGhostDropsInInventory(Inventory inv) {
        EnumMap<GhostDrop, Double> counts = new EnumMap<>(GhostDrop.class);
        int size = inv.getContainerSize();
        if (slotStacks.length != size) {
            slotStacks = new ItemStack[size];
            slotDrops = new GhostDrop.Stack[size];
        }
        for (int i = 0; i < size; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            if (slotStacks[i] != stack) {
                slotStacks[i] = stack;
                String id = extractSkyblockId(stack);
                if (id.equals("GEMSTONE_GAUNTLET")) readGauntlet(stack);
                slotDrops[i] = GhostDrop.resolveStack(id,
                        FormatUtil.stripColor(stack.getHoverName().getString()));
            }
            GhostDrop.Stack s = slotDrops[i];
            if (s != null && !s.drop().isCoins) {
                counts.merge(s.drop(), stack.getCount() * s.factor(), Double::sum);
            }
        }
        return counts;
    }

    private String extractSkyblockId(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return "";
        CompoundTag tag = cd.copyTag();
        String direct = tag.getStringOr("id", "");
        if (!direct.isEmpty()) return direct;
        CompoundTag extra = tag.getCompoundOrEmpty("ExtraAttributes");
        return extra.getStringOr("id", "");
    }

    private void markActivity(long now) {
        lastActivityMs = now;
        autoPaused = false;
    }

    // === Public controls & derived metrics ===

    public boolean isPaused() {
        return manuallyPaused || autoPaused;
    }

    public boolean isManuallyPaused() {
        return manuallyPaused;
    }

    public boolean isAutoPaused() {
        return autoPaused;
    }

    public boolean isActivelyTracking() {
        return config.ghostEnabled && !manuallyPaused && !autoPaused && lastActivityMs > 0L;
    }

    public void togglePause() {
        if (manuallyPaused) {
            manuallyPaused = false;
            autoPaused = false;
            lastActivityMs = System.currentTimeMillis();
        } else {
            manuallyPaused = true;
            data.save();
        }
    }

    public void resetSession() {
        data.resetSession();
        lastActivityMs = 0L;
        autoPaused = false;
        unmatchedChat.clear();
        unmatchedGain.clear();
        putIntoSack.clear();
        takenFromSack.clear();
        killCounter.reset();
    }

    public boolean shouldRenderHud() {
        if (!config.ghostEnabled) return false;
        if (config.showInAllAreasPreview) return true;
        if (!config.onlyInTheMist) return inSkyblock || true;
        return zoneActive(System.currentTimeMillis());
    }

    public boolean isInTheMist() {
        return inTheMist;
    }

    public boolean isInDwarvenMines() {
        return inDwarvenMines;
    }

    public String getCurrentLocation() {
        return currentLocation;
    }

    public double getLatestMagicFind() {
        return latestMagicFind;
    }

    public double getTotalProfit(DisplayMode mode) {
        return value(data.bucket(mode));
    }

    private double value(GhostSessionData.Bucket b) {
        double sum = 0.0;
        for (ItemRow row : rows(b)) sum += row.coinValue();
        return sum;
    }

    // === Goal ===

    /** Coins earned since the goal was set. */
    public double getGoalProfit() {
        if (data.goalStart == null) return 0.0;
        return Math.max(0.0, value(data.total) - value(data.goalStart));
    }

    /** Farming time left, or -1 if there is no rate yet. */
    public double getSecondsToGoal() {
        double left = data.goalCoins - getGoalProfit();
        if (left <= 0.0) return 0.0;
        double rate = getProfitPerHour(rateMode());
        return rate > 1.0 ? left / rate * 3600.0 : -1.0;
    }

    /** The first minutes of a session depend on luck too much, so the total is used until then. */
    private DisplayMode rateMode() {
        return data.session.uptimeMs >= 5 * 60_000L ? DisplayMode.SESSION : DisplayMode.TOTAL;
    }

    // === Pet value ===

    /** Coins the pets have gained in value through XP; 0 if there are no prices. */
    public double getPetValue(DisplayMode mode) {
        return petValue(data.bucket(mode));
    }

    private double petValue(GhostSessionData.Bucket b) {
        double sum = 0.0;
        for (Map.Entry<String, Double> e : b.petXp.entrySet()) {
            boolean above100 = e.getKey().endsWith("+");
            String[] key = (above100 ? e.getKey().substring(0, e.getKey().length() - 1) : e.getKey()).split(";");
            if (key.length != 2) continue;
            sum += e.getValue() * prices.petCoinsPerXp(key[0], SkyblockData.PetRarity.fromString(key[1]), above100);
        }
        return sum;
    }

    public double getPetValuePerHour(DisplayMode mode) {
        double hours = data.bucket(mode).uptimeHours();
        return hours <= 0.0005 ? 0.0 : getPetValue(mode) / hours;
    }

    // === Forge ===

    public ForgeShopping getForgeShopping() {
        return forgeShopping;
    }

    public ForgeSlots getForgeSlots() {
        return forgeSlots;
    }

    /** How many times faster the forge runs while farming; measured if possible, otherwise estimated. */
    public double getForgeSpeed() {
        if (forgeSlots.measured() > 0.0) return forgeSlots.measured();
        return ForgeBook.kineticSpeed(config.kineticSeconds, getKillsPerHour(rateMode()));
    }

    public double getForgeKillsPerHour() {
        return getKillsPerHour(rateMode());
    }

    public BuffTimers getBuffs() {
        return buffs;
    }

    public double getProfitPerHour(DisplayMode mode) {
        double hours = data.bucket(mode).uptimeHours();
        if (hours <= 0.0005) return 0.0;
        return getTotalProfit(mode) / hours;
    }

    public double getKillsPerHour(DisplayMode mode) {
        double hours = data.bucket(mode).uptimeHours();
        if (hours <= 0.0005) return 0.0;
        return data.bucket(mode).kills / hours;
    }

    public double getCombatXpPerHour(DisplayMode mode) {
        double hours = data.bucket(mode).uptimeHours();
        if (hours <= 0.0005) return 0.0;
        return data.bucket(mode).combatXpGained / hours;
    }

    public double getPetXpPerHour(DisplayMode mode) {
        double hours = data.bucket(mode).uptimeHours();
        if (hours <= 0.0005) return 0.0;
        return data.bucket(mode).petXpGained / hours;
    }

    /** Seconds until next Combat level, or -1 if unknown/max. */
    public double getSecondsToNextCombatLevel(DisplayMode mode) {
        double xph = getCombatXpPerHour(mode);
        if (xph <= 1.0) return -1.0;
        if (data.combatLevel >= SkyblockData.MAX_COMBAT_LEVEL) return 0.0;

        double remaining;
        if (data.combatRequiredLevelXp > 0 && data.combatCurrentLevelXp >= 0) {
            remaining = Math.max(0.0, data.combatRequiredLevelXp - data.combatCurrentLevelXp);
        } else if (data.combatLevel >= 0) {
            long req = SkyblockData.combatXpForNextLevel(data.combatLevel);
            remaining = req * (1.0 - data.combatProgressPercent / 100.0);
        } else {
            return -1.0;
        }
        return (remaining / xph) * 3600.0;
    }

    public int getActivePetMaxLevel() {
        return SkyblockData.maxPetLevel(data.activePetName, config.allDragonsMax200);
    }

    /** Seconds until next Pet level, or -1 if unknown/max. */
    public double getSecondsToNextPetLevel(DisplayMode mode) {
        double xph = getPetXpPerHour(mode);
        if (xph <= 1.0) return -1.0;
        int maxLvl = getActivePetMaxLevel();
        if (data.activePetLevel >= maxLvl) return 0.0;

        double remaining;
        if (data.activePetRequiredLevelXp > 0 && data.activePetCurrentLevelXp >= 0) {
            remaining = Math.max(0.0, data.activePetRequiredLevelXp - data.activePetCurrentLevelXp);
        } else if (data.activePetLevel > 0) {
            long req = SkyblockData.petXpForNextLevel(data.petRarity(), data.activePetLevel, maxLvl);
            remaining = req * (1.0 - data.activePetProgressPercent / 100.0);
        } else {
            return -1.0;
        }
        return (remaining / xph) * 3600.0;
    }

    /** Seconds until active Pet reaches Max Level (100 normal / 200 Dragon), or -1 if unknown. */
    public double getSecondsToMaxPetLevel(DisplayMode mode) {
        double xph = getPetXpPerHour(mode);
        if (xph <= 1.0) return -1.0;
        int maxLvl = getActivePetMaxLevel();
        if (data.activePetLevel <= 0) return -1.0;
        if (data.activePetLevel >= maxLvl) return 0.0;

        SkyblockData.PetRarity rarity = data.petRarity();
        long currentTotal = SkyblockData.petCumulativeXp(rarity, data.activePetLevel);
        if (data.activePetCurrentLevelXp > 0) {
            currentTotal += Math.round(data.activePetCurrentLevelXp);
        } else {
            long lvlReq = SkyblockData.petXpForNextLevel(rarity, data.activePetLevel, maxLvl);
            currentTotal += Math.round(lvlReq * (data.activePetProgressPercent / 100.0));
        }
        long targetTotal = SkyblockData.petTotalXpToMax(rarity, maxLvl);
        long remaining = Math.max(0L, targetTotal - currentTotal);
        return (remaining / xph) * 3600.0;
    }

    public record ItemRow(GhostDrop drop, double quantity, double coinValue, float flash) {}

    public List<ItemRow> getSortedItemRows(DisplayMode mode) {
        return rows(data.bucket(mode));
    }

    private List<ItemRow> rows(GhostSessionData.Bucket b) {
        List<ItemRow> rows = new ArrayList<>();
        for (GhostDrop drop : GhostDrop.values()) {
            double qty = b.getDrop(drop);
            if (drop == GhostDrop.PET_XP && config.countPetValue) {
                double value = petValue(b);
                if (value > 0.0) rows.add(new ItemRow(drop, 1.0, value, 0f));
            }
            if (qty <= 0.0) continue;
            float flash = config.highlightChanges ? data.getFlashIntensity(drop) : 0f;
            if (drop.isGem()) {
                // Stored in Flawed units; the auto-crafter turns every 80 into one Fine
                GhostDrop fine = GhostDrop.valueOf(drop.name().replace("FLAWED_", "FINE_"));
                double whole = Math.floor(qty / 80.0 + 1.0e-9), rest = Math.max(0.0, qty - whole * 80.0);
                double value = whole * prices.unitPrice(fine, config.priceSource) + rest * prices.unitPrice(drop, config.priceSource);
                rows.add(whole > 0 ? new ItemRow(fine, whole, value, flash) : new ItemRow(drop, qty, value, flash));
            } else {
                rows.add(new ItemRow(drop, qty, qty * prices.unitPrice(drop, config.priceSource), flash));
            }
        }
        rows.sort((a, c) -> Double.compare(c.coinValue(), a.coinValue()));
        return rows;
    }

    public SkyTrackConfig getConfig() {
        return config;
    }

    public GhostSessionData getData() {
        return data;
    }

    public SkyblockPriceService getPrices() {
        return prices;
    }
}
