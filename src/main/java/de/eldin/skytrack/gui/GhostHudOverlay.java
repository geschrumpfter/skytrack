package de.eldin.skytrack.gui;

import com.mojang.blaze3d.platform.InputConstants;
import de.eldin.skytrack.config.DisplayMode;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.config.SummaryLineType;
import de.eldin.skytrack.data.GhostDrop;
import de.eldin.skytrack.data.GhostSessionData;
import de.eldin.skytrack.tracker.BuffTimers;
import de.eldin.skytrack.tracker.GhostTracker;
import de.eldin.skytrack.util.FormatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The profit HUD in the game, in the inventory and in the HUD editor. */
public final class GhostHudOverlay {
    private static final long REFRESH_MS = 100L;
    private static final long HOUR_MS = 3_600_000L;
    private static final float MIN_SCALE = 0.5f, MAX_SCALE = 2f;

    private final GhostTracker tracker;
    private final SkyTrackConfig config;
    private final Canvas canvas = new Canvas("hud");

    private List<HudLayout.Zone> zones = List.of();
    private float cardHeight;
    // Where the HUD really is: the saved place, adapted to the current window
    private int viewX, viewY;
    private float viewScale;
    private float canvasTop; // height of the buttons when they are above the card
    private long builtMs;
    private int builtState;
    private int clicks;
    private boolean failed;

    private boolean dragging;
    private double dragX, dragY;
    private long confirmResetUntilMs;

    public GhostHudOverlay(GhostTracker tracker) {
        this.tracker = tracker;
        this.config = tracker.getConfig();
    }

    public void renderGameplay(GuiGraphicsExtractor g) {
        // These screens draw the HUD themselves, with buttons
        Screen screen = Minecraft.getInstance().gui.screen();
        if (screen instanceof HudEditorScreen || screen instanceof InventoryScreen
                || screen instanceof CreativeModeInventoryScreen) return;
        if (tracker.shouldRenderHud()) {
            render(g, false, false, -1, -1);
        }
    }

    public void renderInInventory(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (config.ghostEnabled && (tracker.isInTheMist() || config.showInAllAreasPreview)) {
            render(g, config.showInventoryControls, false, mouseX, mouseY);
        } else {
            // Hidden: clicks and the mouse wheel must not reach it. Rebuild as soon as it is shown again
            zones = List.of();
            dragging = false;
            builtMs = 0L;
        }
    }

    public void renderInEditor(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean sample) {
        render(g, true, sample, mouseX, mouseY);
    }

    private void render(GuiGraphicsExtractor g, boolean controls, boolean sample, int mouseX, int mouseY) {
        if (failed) return;
        try {
            var window = Minecraft.getInstance().getWindow();
            int pixels = window.getGuiScale();
            int screenWidth = window.getGuiScaledWidth(), screenHeight = window.getGuiScaledHeight();
            long now = System.currentTimeMillis();
            // Ten updates per second are enough unless the mouse, the settings or the window changed
            int state = Objects.hash(controls, sample, mouseX, mouseY, clicks, config.hudX, config.hudY, config.hudScale,
                    pixels, screenWidth, screenHeight);
            if (state != builtState || now - builtMs >= REFRESH_MS) {
                build(pixels, screenWidth, screenHeight, controls, sample, mouseX, mouseY);
                builtMs = now;
                builtState = state;
            }
            if (config.showBackground) {
                GlassBlur.draw(g, viewX, viewY, HudLayout.WIDTH * viewScale, cardHeight * viewScale,
                        Math.round(HudLayout.CORNER * viewScale * pixels), 9 * pixels);
            }
            canvas.show(g, viewX * pixels, Math.round((viewY - canvasTop * viewScale) * pixels));
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            LoggerFactory.getLogger("skytrack").error("SkyTrack HUD switched off after an error", e);
        }
    }

    private void build(int pixels, int screenWidth, int screenHeight, boolean controls, boolean sample, int mouseX, int mouseY) {
        HudLayout.Data d = sample ? sampleData() : liveData();
        cardHeight = HudLayout.height(config, d);
        fit(screenWidth, screenHeight, cardHeight);
        float bar = controls ? 2 * (HudLayout.BUTTON_H + HudLayout.BUTTON_GAP) : 0;
        // Buttons go where there is room, so the card itself does not move when the inventory opens
        boolean above = controls && viewY + (cardHeight + bar) * viewScale > screenHeight;
        if (above && viewY < bar * viewScale) {
            above = false;
            fit(screenWidth, screenHeight, cardHeight + bar);
        }
        canvasTop = above ? bar : 0;
        canvas.begin(0, -canvasTop, HudLayout.WIDTH, cardHeight + bar + 1, viewScale * pixels);
        HudLayout.card(canvas, config, d, cardHeight, GlassBlur.active());
        zones = !controls ? List.of() : HudLayout.buttons(canvas, controlButtons(),
                above ? -bar : cardHeight + HudLayout.BUTTON_GAP,
                (mouseX - viewX) / viewScale, (mouseY - viewY) / viewScale);
    }

    private static String key(int screenWidth, int screenHeight) {
        return screenWidth + "x" + screenHeight;
    }

    /** Uses the place saved for this window size, or the same relative place for a new size. */
    private void fit(int screenWidth, int screenHeight, float height) {
        viewScale = Math.min(config.hudScale, Math.min(screenWidth / HudLayout.WIDTH, screenHeight / height));
        float width = HudLayout.WIDTH * viewScale;
        double x = config.hudX, y = config.hudY;
        int[] saved = config.hudPlaces.get(key(screenWidth, screenHeight));
        if (saved != null && saved.length == 2) {
            x = saved[0];
            y = saved[1];
        } else if (config.hudScreenWidth > 0 && config.hudScreenHeight > 0) {
            // A HUD at the right edge stays there. The height grows with the items, so it must not matter
            x *= Math.max(0.0, screenWidth - width) / Math.max(1.0, config.hudScreenWidth - width);
            y *= (double) screenHeight / config.hudScreenHeight;
        }
        viewX = inside(x, screenWidth, width);
        viewY = inside(y, screenHeight, height * viewScale);
    }

    private static int inside(double place, int screen, float size) {
        return (int) Math.max(0, Math.min(Math.floor(screen - size + 0.001), Math.round(place)));
    }

    private List<HudLayout.Button> controlButtons() {
        boolean confirm = System.currentTimeMillis() < confirmResetUntilMs;
        boolean paused = tracker.isPaused();
        return List.of(
                new HudLayout.Button("Sell: " + config.priceSource.label, HudLayout.orange(), () -> {
                    config.priceSource = config.priceSource.next();
                    config.save();
                }),
                new HudLayout.Button("Mode: " + config.displayMode.label, HudLayout.gold(), () -> {
                    config.displayMode = config.displayMode.toggle();
                    config.save();
                }),
                new HudLayout.Button(confirm ? "Confirm Reset?" : "Reset Session", HudLayout.red(), () -> {
                    if (System.currentTimeMillis() < confirmResetUntilMs) {
                        tracker.resetSession();
                        confirmResetUntilMs = 0L;
                    } else {
                        confirmResetUntilMs = System.currentTimeMillis() + 3000L;
                    }
                }),
                new HudLayout.Button(paused ? "Resume" : "Pause", paused ? HudLayout.green() : HudLayout.gold(), tracker::togglePause));
    }

    private HudLayout.Data liveData() {
        DisplayMode mode = config.displayMode;
        GhostSessionData data = tracker.getData();
        GhostSessionData.Bucket bucket = data.bucket(mode);
        boolean paused = tracker.isPaused();
        String place = !paused ? "The Mist" : tracker.isManuallyPaused() ? "Paused" : "Idle";
        double perHour = tracker.getProfitPerHour(mode);

        List<HudLayout.Cell> cells = new ArrayList<>();
        for (SummaryLineType type : config.summaryLines) {
            boolean inPetCard = config.showPetSection && switch (type) {
                case PET_XP_PER_HOUR, PET_NEXT_LEVEL, PET_MAX_LEVEL, ACTIVE_PET -> true;
                default -> false;
            };
            if (type != SummaryLineType.PROFIT_PER_HOUR && !inPetCard) cells.add(cell(type, mode, data, bucket));
        }
        return new HudLayout.Data(place + " • " + mode.label, paused, data.session.uptimeMs % HOUR_MS / (float) HOUR_MS,
                goal(), config.compactHeroNumber ? FormatUtil.compact(perHour) : FormatUtil.heroNumber(perHour),
                cells, buffs(), config.showPetSection ? pet(mode, data) : null, tracker.getSortedItemRows(mode));
    }

    private HudLayout.Pet pet(DisplayMode mode, GhostSessionData data) {
        int max = tracker.getActivePetMaxLevel();
        boolean known = !data.activePetName.isEmpty(), done = data.activePetLevel >= max;
        return new HudLayout.Pet(known ? data.activePetName : "No pet detected",
                data.activePetLevel > 0 ? "Lvl " + data.activePetLevel + " / " + max : "",
                (float) (data.activePetProgressPercent / 100.0),
                amount(tracker.getPetXpPerHour(mode)),
                done ? "MAX" : FormatUtil.durationSeconds(tracker.getSecondsToNextPetLevel(mode)),
                "LVL " + max, done ? "MAX" : FormatUtil.durationSeconds(tracker.getSecondsToMaxPetLevel(mode)), petWorth(mode));
    }

    private String petWorth(DisplayMode mode) {
        if (!config.showPetValue) return null;
        double value = tracker.getPetValue(mode);
        return value <= 0.0 ? null : "+" + FormatUtil.compact(value) + "  (" + FormatUtil.compact(tracker.getPetValuePerHour(mode)) + "/h)";
    }

    private HudLayout.Goal goal() {
        GhostSessionData data = tracker.getData();
        if (data.goalCoins <= 0.0) return null;
        double earned = tracker.getGoalProfit(), seconds = tracker.getSecondsToGoal();
        boolean reached = earned >= data.goalCoins;
        String left = reached ? "Done!" : seconds < 0.0 ? "..." : FormatUtil.durationShort(Math.max(1000L, (long) (seconds * 1000.0)), 60_000L);
        return new HudLayout.Goal(FormatUtil.compact(data.goalCoins), left, (float) (earned / data.goalCoins), reached);
    }

    private List<HudLayout.Buff> buffs() {
        List<HudLayout.Buff> out = new ArrayList<>();
        if (!config.showBuffTimers) return out;
        addBuff(out, tracker.getBuffs().godPotion, false, "GOD POTION");
        addBuff(out, tracker.getBuffs().cookie, true, "COOKIE");
        return out;
    }

    private static void addBuff(List<HudLayout.Buff> out, BuffTimers.Buff buff, boolean cookie, String label) {
        if (!buff.known()) return;
        long now = System.currentTimeMillis();
        // 200 steps are as smooth as the eye can see on this size and save repaints
        float share = Math.round(buff.share(now) * 200f) / 200f;
        out.add(new HudLayout.Buff(cookie, label, buff.display(now), share, buff.low(now), now / 500 % 2 == 0));
    }

    private static String amount(double value) {
        return value > 0 ? FormatUtil.compact(value) : "N/A";
    }

    private HudLayout.Cell cell(SummaryLineType type, DisplayMode mode, GhostSessionData data, GhostSessionData.Bucket b) {
        float bar = -1f;
        int color = HudLayout.white();
        String value = switch (type) {
            case TOTAL_PROFIT -> {
                color = HudLayout.gold();
                yield FormatUtil.compact(tracker.getTotalProfit(mode));
            }
            case PROFIT_PER_HOUR -> FormatUtil.compact(tracker.getProfitPerHour(mode));
            case UPTIME -> FormatUtil.durationMs(b.uptimeMs);
            case KILLED -> FormatUtil.integer(b.kills) + " (" + FormatUtil.integer(Math.round(tracker.getKillsPerHour(mode))) + "/h)";
            case AVG_MAGIC_FIND -> {
                double mf = b.averageMagicFind() > 0 ? b.averageMagicFind() : tracker.getLatestMagicFind();
                bar = (float) (mf / config.maxMagicFindGhosts);
                yield Math.round(mf) + " / " + config.maxMagicFindGhosts;
            }
            case COMBAT_LEVEL -> data.combatLevel < 0 ? "N/A"
                    : data.combatLevel + " (" + FormatUtil.percent(data.combatProgressPercent) + ")";
            case NEXT_COMBAT_LEVEL -> FormatUtil.durationSeconds(tracker.getSecondsToNextCombatLevel(mode));
            case TOTAL_COMBAT_XP -> FormatUtil.compact(b.combatXpGained);
            case COMBAT_XP_PER_HOUR -> amount(tracker.getCombatXpPerHour(mode));
            case PET_XP_PER_HOUR -> amount(tracker.getPetXpPerHour(mode));
            case PET_NEXT_LEVEL -> FormatUtil.durationSeconds(tracker.getSecondsToNextPetLevel(mode));
            case PET_MAX_LEVEL -> FormatUtil.durationSeconds(tracker.getSecondsToMaxPetLevel(mode));
            case ACTIVE_PET -> data.activePetName.isEmpty() ? "N/A" : data.activePetName;
        };
        return new HudLayout.Cell(type.hudLabel, value, color, bar);
    }

    private HudLayout.Data sampleData() {
        int white = HudLayout.white();
        return new HudLayout.Data("The Mist • Preview", false, 0.42f, new HudLayout.Goal("500M", "9h 48m", 0.12f, false),
                config.compactHeroNumber ? "48.08M" : "48.080.697",
                List.of(new HudLayout.Cell("TOTAL PROFIT", "20.19M", HudLayout.gold(), -1),
                        new HudLayout.Cell("SESSION TIME", "25m 12s", white, -1),
                        new HudLayout.Cell("KILLED", "2.668 (6.351/h)", white, -1),
                        new HudLayout.Cell("AVG. MAGIC FIND", "150 / 450", white, 0.33f),
                        new HudLayout.Cell("COMBAT LEVEL", "55 (78.3%)", white, -1),
                        new HudLayout.Cell("NEXT LEVEL", "25m 9s", white, -1)),
                !config.showBuffTimers ? List.of() : List.of(new HudLayout.Buff(false, "GOD POTION", "18h 24m", 0.77f, false, false),
                        new HudLayout.Buff(true, "COOKIE", "2d 13h", 0.63f, false, false)),
                config.showPetSection ? new HudLayout.Pet("Golden Dragon", "Lvl 141 / 200", 0.79f, "4.75M", "19m 39s", "LVL 200", "23h 21m 57s",
                        config.showPetValue ? "+1.8M  (4.2M/h)" : null) : null,
                List.of(new GhostTracker.ItemRow(GhostDrop.PLASMA, 24, 6_146_000, 0f),
                        new GhostTracker.ItemRow(GhostDrop.SORROW, 21, 2_625_000, 0f),
                        new GhostTracker.ItemRow(GhostDrop.FINE_AMBER_GEM, 61, 1_912_000, 0f),
                        new GhostTracker.ItemRow(GhostDrop.GHOST_SHARD, 212, 1_758_000, 0f),
                        new GhostTracker.ItemRow(GhostDrop.COINS, 1_430_000, 1_430_000, 0f)));
    }

    // === Mouse: click a button, drag the card, scroll to resize ===

    private boolean overCard(double mouseX, double mouseY) {
        return RenderUtil.inside(mouseX, mouseY, viewX, viewY, HudLayout.WIDTH * viewScale, cardHeight * viewScale);
    }

    public boolean handleMouseClick(double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        double x = (mouseX - viewX) / viewScale, y = (mouseY - viewY) / viewScale;
        for (HudLayout.Zone z : zones) {
            if (RenderUtil.inside(x, y, z.x(), z.y(), z.w(), z.h())) {
                clicks++;
                z.action().run();
                return true;
            }
        }
        if (zones.isEmpty() || !overCard(mouseX, mouseY)) return false;
        dragging = true;
        dragX = mouseX - viewX;
        dragY = mouseY - viewY;
        return true;
    }

    public boolean handleMouseDrag(double mouseX, double mouseY) {
        if (!dragging) return false;
        place(mouseX - dragX, mouseY - dragY);
        return true;
    }

    public boolean handleMouseRelease() {
        if (!dragging) return false;
        dragging = false;
        config.save();
        return true;
    }

    public boolean handleMouseScroll(double mouseX, double mouseY, double amount) {
        if (zones.isEmpty() || amount == 0 || !overCard(mouseX, mouseY)) return false;
        float old = viewScale;
        float next = Math.round((old + Math.signum(amount) * 0.05f) * 20f) / 20f;
        config.hudScale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, next));
        // Keep the point under the mouse in place
        double change = config.hudScale / old;
        place(mouseX - (mouseX - viewX) * change, mouseY - (mouseY - viewY) * change);
        config.save();
        return true;
    }

    private void place(double x, double y) {
        var window = Minecraft.getInstance().getWindow();
        if (config.hudScreenWidth > 0) {
            config.hudPlaces.putIfAbsent(key(config.hudScreenWidth, config.hudScreenHeight), new int[]{config.hudX, config.hudY});
        }
        config.hudScreenWidth = window.getGuiScaledWidth();
        config.hudScreenHeight = window.getGuiScaledHeight();
        config.hudX = inside(x, config.hudScreenWidth, HudLayout.WIDTH * config.hudScale);
        config.hudY = inside(y, config.hudScreenHeight, cardHeight * config.hudScale);
        config.hudPlaces.put(key(config.hudScreenWidth, config.hudScreenHeight), new int[]{config.hudX, config.hudY});
    }
}
