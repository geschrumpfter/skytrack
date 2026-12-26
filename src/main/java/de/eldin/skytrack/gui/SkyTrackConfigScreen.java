package de.eldin.skytrack.gui;

import com.mojang.blaze3d.platform.InputConstants;
import de.eldin.skytrack.config.PriceSource;
import de.eldin.skytrack.config.QuantityPosition;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.config.SummaryLineType;
import de.eldin.skytrack.data.GhostDrop;
import de.eldin.skytrack.data.GhostSessionData;
import de.eldin.skytrack.hit.HitConfig;
import de.eldin.skytrack.hit.HitFeedback;
import de.eldin.skytrack.hit.HitMarker;
import de.eldin.skytrack.hit.HitSound;
import de.eldin.skytrack.hit.HitSounds;
import de.eldin.skytrack.market.SkyblockPriceService;
import de.eldin.skytrack.tracker.GhostTracker;
import de.eldin.skytrack.util.FormatUtil;
import de.eldin.skytrack.update.Updater;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** SkyTrack settings. Drawn through a {@link Canvas}, so it is repainted only when something changes. */
public final class SkyTrackConfigScreen extends Screen {

    private final GhostTracker tracker;
    private final GhostHudOverlay hudOverlay;
    private final SkyTrackConfig config;

    private boolean failed;
    private Category activeCategory = Category.GHOSTS;
    private boolean settingsExpanded = true;
    private boolean detailsExpanded = true;
    private double scrollY = 0.0;

    private static final int PREVIEW_W = 132, PREVIEW_H = 88;
    private final HitMarker preview = new HitMarker();
    private int openColor = -1;
    private long confirmHitResetUntilMs = 0L;

    private static final int WINDOW_W = 622, WINDOW_H = 364;
    private static final float SCREEN_SHARE_W = 0.74f, SCREEN_SHARE_H = 0.82f;
    /** GUI pixels per layout unit. */
    private float zoom = 1f;
    private double maxScrollY = 0.0;

    // Summary Lines interactive state
    private int selectedSummaryIdx = -1;
    private int draggingSummaryIdx = -1;
    private int summaryListX, summaryListY, summaryListW;
    private static final int SUMMARY_ROW_H = 19;

    // Active slider drag
    private SliderDrag activeSlider = null;

    // Active dropdown overlay
    private Dropdown activeDropdown = null;

    // Active numeric edit modal
    private NumericModal activeModal = null;
    private final String version = "v" + Updater.currentVersion() + " • 26.3";
    private EditBox modalInput;
    private EditBox searchInput;
    private boolean searching;
    private final ForgePanel forge;
    private static final int MODAL_W = 240, MODAL_H = 96;

    private final HudFont font = HudFont.INSTANCE;
    private final Canvas window = new Canvas("settings");
    private final Canvas overlay = new Canvas("settings_overlay");

    // Reset confirm
    private long confirmResetUntilMs = 0L;

    // Geometry
    private int winX, winY, winW, winH;
    private int sideW = 148;
    private int contentX, contentY, contentW, contentH;

    private final List<Zone> zones = new ArrayList<>();
    private final List<Zone> overlayZones = new ArrayList<>();

    record Zone(int x, int y, int w, int h, Runnable action) {}
    private record SliderDrag(int x, int w, double min, double max, Consumer<Double> setter) {}
    private record Dropdown(int x, int y, int w, List<String> options, String selected, Consumer<String> onPick) {}
    private record NumericModal(String title, String subtitle, Consumer<Double> onSave) {}

    public enum Category {
        GHOSTS("Ghosts", "Profit Trackers", Items.CREEPER_HEAD),
        FORGE("Forge Flipper", "Profit Trackers", Items.LAVA_BUCKET),
        HIT_FEEDBACK("Hit Feedback", "General", Items.ARROW),
        HUD_LAYOUT("HUD Layout", "General", Items.COMPASS),
        COMBAT_PETS("Combat & Pets", "General", Items.DIAMOND_SWORD),
        API_PRICES("API & Prices", "General", Items.GOLD_INGOT);

        final String label;
        final String group;
        final Item icon;

        Category(String label, String group, Item icon) {
            this.label = label;
            this.group = group;
            this.icon = icon;
        }
    }

    public SkyTrackConfigScreen(GhostTracker tracker, GhostHudOverlay hudOverlay) {
        super(Component.literal("SkyTrack"));
        this.tracker = tracker;
        this.hudOverlay = hudOverlay;
        this.config = tracker.getConfig();
        this.forge = new ForgePanel(tracker, new ForgePanel.Host() {
            @Override
            public String search() {
                return searchInput == null ? "" : searchInput.getValue();
            }

            @Override
            public boolean searching() {
                return searching;
            }

            @Override
            public void startSearch() {
                focus(searchInput);
            }

            @Override
            public void scrollToTop() {
                scrollY = 0.0;
            }

            @Override
            public void number(String title, String subtitle, String initial, Consumer<Double> onSave) {
                openNumericModal(title, subtitle, initial, onSave);
            }
        });
    }

    /** The settings, opened at the forge tab. */
    public static SkyTrackConfigScreen forge(GhostTracker tracker, GhostHudOverlay hud) {
        SkyTrackConfigScreen screen = new SkyTrackConfigScreen(tracker, hud);
        screen.activeCategory = Category.FORGE;
        return screen;
    }

    /** Typing only reaches the edit box that the screen itself has focused. */
    private void focus(EditBox box) {
        searching = box != null && box == searchInput;
        setFocused(box);
        if (box != null) {
            box.setFocused(true);
            box.visible = true;
        }
    }

    @Override
    protected void init() {
        super.init();
        recomputeLayout();
        this.modalInput = new EditBox(minecraft.font, 0, 0, 180, 16, Component.literal("Value"));
        this.modalInput.setMaxLength(16);
        this.modalInput.visible = false;
        this.addRenderableWidget(this.modalInput);
        this.searchInput = new EditBox(minecraft.font, 0, 0, 180, 16, Component.literal("Search"));
        this.searchInput.setMaxLength(40);
        this.searchInput.visible = false;
        this.addRenderableWidget(this.searchInput);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void recomputeLayout() {
        // The window has a fixed layout and is zoomed as a whole, so it always covers the same part of
        // the screen, whatever the resolution and the GUI scale are
        zoom = Math.min(this.width * SCREEN_SHARE_W / WINDOW_W, this.height * SCREEN_SHARE_H / WINDOW_H);
        this.winW = WINDOW_W;
        this.winH = WINDOW_H;
        this.winX = Math.round((this.width / zoom - this.winW) / 2);
        this.winY = Math.round((this.height / zoom - this.winH) / 2);
        this.sideW = Math.min(156, Math.max(128, this.winW / 4));
        this.contentX = winX + sideW + 14;
        this.contentY = winY + 46;
        this.contentW = winW - sideW - 28;
        this.contentH = winH - 58;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (failed) return;
        try {
            drawScreen(graphics, mouseX, mouseY, delta);
        } catch (RuntimeException | LinkageError e) {
            failed = true;
            LoggerFactory.getLogger("skytrack").error("SkyTrack settings could not be drawn", e);
        }
    }

    private void drawScreen(GuiGraphicsExtractor graphics, int guiMouseX, int guiMouseY, float delta) {
        zones.clear();
        overlayZones.clear();
        recomputeLayout();
        float pixels = minecraft.getWindow().getGuiScale() * zoom;
        int mouseX = (int) Math.floor(guiMouseX / zoom), mouseY = (int) Math.floor(guiMouseY / zoom);
        boolean covered = activeDropdown != null || activeModal != null;
        // Nothing below an open menu reacts to the mouse
        int mx = covered ? -1 : mouseX, my = covered ? -1 : mouseY;

        graphics.fill(0, 0, width, height, RenderUtil.COL_BACKDROP);

        Canvas g = window;
        g.begin(winX, winY, winW, winH, pixels);
        g.round(winX, winY, winW, winH, 14, RenderUtil.COL_WINDOW);
        g.round(winX, winY, sideW + 14, winH, 14, RenderUtil.COL_SIDEBAR);
        g.fill(winX + sideW, winY, winX + sideW + 14, winY + winH, 0xFF141A1C);
        g.fill(winX + sideW, winY, winX + sideW + 1, winY + winH, RenderUtil.COL_DIVIDER);
        g.outline(winX, winY, winW, winH, 14, RenderUtil.COL_BORDER);
        drawSidebar(g, mx, my);
        drawHeader(g, mx, my);

        int fixedZones = zones.size();
        boolean inContent = RenderUtil.inside(mx, my, contentX, contentY, contentW, contentH);
        int cx = inContent ? mx : -1, cy = inContent ? my : -1;
        g.enableScissor(contentX - 2, contentY, contentX + contentW + 6, contentY + contentH);
        int startY = contentY - (int) Math.round(scrollY);
        int endY = switch (activeCategory) {
            case GHOSTS -> drawGhostsPanel(g, cx, cy, startY);
            case FORGE -> forge.draw(g, zones, cx, cy, contentX, startY, contentW, contentY, contentY + contentH);
            case HIT_FEEDBACK -> drawHitPanel(g, cx, cy, startY);
            case HUD_LAYOUT -> drawHudLayoutPanel(g, cx, cy, startY);
            case COMBAT_PETS -> drawCombatPetsPanel(g, cx, cy, startY);
            case API_PRICES -> drawApiPricesPanel(g, cx, cy, startY);
        };
        g.disableScissor();
        // Rows scrolled out of view must not be clickable
        for (int i = fixedZones; i < zones.size(); i++) {
            Zone z = zones.get(i);
            int top = Math.max(z.y, contentY), bottom = Math.min(z.y + z.h, contentY + contentH);
            zones.set(i, new Zone(z.x, top, z.w, Math.max(-1, bottom - top), z.action));
        }

        int totalContentH = endY - startY;
        maxScrollY = Math.max(0.0, totalContentH - contentH + 8);
        scrollY = Math.max(0.0, Math.min(scrollY, maxScrollY));
        if (maxScrollY > 1.0) {
            int trackX = winX + winW - 8;
            int trackY = contentY + 2;
            int trackH = contentH - 4;
            g.round(trackX, trackY, 3, trackH, 1.5f, 0xFF232C2F);
            int thumbH = Math.max(22, Math.round(trackH * (trackH / (float) (totalContentH + 8))));
            int thumbY = trackY + Math.round((trackH - thumbH) * (float) (scrollY / maxScrollY));
            g.round(trackX, thumbY, 3, thumbH, 1.5f, RenderUtil.COL_ACCENT);
        }
        g.show(graphics, Math.round(winX * pixels), Math.round(winY * pixels));

        // The edit box only handles typing; its text is drawn by the dialog
        modalInput.visible = false;
        searchInput.visible = false;
        super.extractRenderState(graphics, guiMouseX, guiMouseY, delta);

        if (activeCategory == Category.HIT_FEEDBACK && !covered) drawHitPreview(graphics);

        if (activeDropdown != null) {
            Dropdown d = activeDropdown;
            overlay.begin(d.x, d.y, d.w, d.options.size() * 18 + 4, pixels);
            drawDropdown(overlay, mouseX, mouseY, d);
            overlay.show(graphics, Math.round(d.x * pixels), Math.round(d.y * pixels));
        }
        if (activeModal != null) {
            graphics.fill(0, 0, width, height, 0x88000000);
            int x = winX + (winW - MODAL_W) / 2, y = winY + (winH - MODAL_H) / 2;
            overlay.begin(x, y, MODAL_W, MODAL_H, pixels);
            drawNumericModal(overlay, mouseX, mouseY, activeModal, x, y);
            overlay.show(graphics, Math.round(x * pixels), Math.round(y * pixels));
            modalInput.visible = true;
        } else if (searching) {
            searchInput.visible = true;
        }
    }

    private void drawSidebar(Canvas g, int mouseX, int mouseY) {
        int sx = winX + 10;
        int sw = sideW - 20;

        // Brand mark
        g.arc(sx + 12, winY + 22, 10.5f, 1.8f, 1f, RenderUtil.COL_ACCENT);
        g.ghost(sx + 6, winY + 16, 12, 0xFFE8F4F2);
        RenderUtil.drawText(g, "SkyTrack", sx + 28, winY + 14, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, version, sx + 28, winY + 25, 0.68f, RenderUtil.COL_TEXT_DIM, false);

        g.fill(winX + 10, winY + 42, winX + sideW - 10, winY + 43, RenderUtil.COL_DIVIDER);

        int y = winY + 52;
        String lastGroup = "";
        for (Category cat : Category.values()) {
            if (!cat.group.equals(lastGroup)) {
                if (!lastGroup.isEmpty()) y += 10;
                RenderUtil.drawScaledText(g, font, cat.group.toUpperCase(Locale.ROOT),
                        sx + 4, y, 0.66f, RenderUtil.COL_TEXT_DIM, false);
                y += 12;
                lastGroup = cat.group;
            }
            boolean active = cat == activeCategory;
            boolean hov = RenderUtil.inside(mouseX, mouseY, sx, y, sw, 26);

            if (active) {
                RenderUtil.drawCard(g, sx, y, sw, 26, 6, RenderUtil.COL_ACCENT_BG, 0x66F27D3B);
                RenderUtil.fillRounded(g, sx + 2, y + 6, 2, 14, 1, RenderUtil.COL_ACCENT);
            } else if (hov) {
                RenderUtil.fillRounded(g, sx, y, sw, 26, 6, RenderUtil.COL_CARD);
            }

            RenderUtil.drawScaledItem(g, new ItemStack(cat.icon), sx + 8, y + 5.5f, 0.90f);
            RenderUtil.drawText(g, cat.label, sx + 28, y + 9, active ? RenderUtil.COL_TEXT : RenderUtil.COL_TEXT_MUTED);

            zones.add(new Zone(sx, y, sw, 26, () -> {
                activeCategory = cat;
                focus(null);
                scrollY = 0.0;
                activeDropdown = null;
            }));
            y += 30;
        }

        // Bottom note + quick action buttons
        int botY = winY + winH - 64;
        g.fill(winX + 10, botY - 8, winX + sideW - 10, botY - 7, RenderUtil.COL_DIVIDER);

        // Edit HUD button
        boolean hovEdit = RenderUtil.inside(mouseX, mouseY, sx, botY, sw, 22);
        RenderUtil.drawCard(g, sx, botY, sw, 22, 5,
                hovEdit ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CARD,
                hovEdit ? RenderUtil.COL_ACCENT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Edit HUD Position", sx + (sw - font.width("Edit HUD Position")) / 2, botY + 7,
                RenderUtil.COL_ACCENT_BRIGHT);
        zones.add(new Zone(sx, botY, sw, 22, () -> {
            if (this.minecraft != null) {
                this.minecraft.gui.setScreen(new HudEditorScreen(config, hudOverlay, this));
            }
        }));

        // Reset Session button
        int ry = botY + 26;
        boolean confirming = System.currentTimeMillis() < confirmResetUntilMs;
        boolean hovReset = RenderUtil.inside(mouseX, mouseY, sx, ry, sw, 22);
        String resetLbl = confirming ? "Confirm Reset?" : "Reset Session";
        RenderUtil.drawCard(g, sx, ry, sw, 22, 5,
                hovReset ? RenderUtil.COL_RED_BG : RenderUtil.COL_CARD,
                confirming || hovReset ? RenderUtil.COL_RED : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, resetLbl, sx + (sw - font.width(resetLbl)) / 2, ry + 7, RenderUtil.COL_RED);
        zones.add(new Zone(sx, ry, sw, 22, () -> {
            long now = System.currentTimeMillis();
            if (now < confirmResetUntilMs) {
                tracker.resetSession();
                confirmResetUntilMs = 0L;
            } else {
                confirmResetUntilMs = now + 3000L;
            }
        }));
    }

    private void drawHeader(Canvas g, int mouseX, int mouseY) {
        String title = switch (activeCategory) {
            case GHOSTS -> "Ghost Profit Tracker";
            case FORGE -> "Forge Flipper";
            case HIT_FEEDBACK -> "Hit Feedback";
            case HUD_LAYOUT -> "HUD Layout & Appearance";
            case COMBAT_PETS -> "Combat, Magic Find & Pets";
            case API_PRICES -> "Live API & Drop Prices";
        };
        String sub = switch (activeCategory) {
            case GHOSTS -> "Configure profit tracking, pricing, summary lines, and display details for The Mist.";
            case FORGE -> "Click an item for its shopping list, or a group to hide it.";
            case HIT_FEEDBACK -> "Marks and sounds at your crosshair when you hit, crit or kill.";
            case HUD_LAYOUT -> "Size, position and look of the Profit HUD.";
            case COMBAT_PETS -> "Configure Max Magic Find target for Ghosts and Dragon pet level caps.";
            case API_PRICES -> "Live Bazaar Instant Sell, Sell Offer, and official Hypixel NPC prices.";
        };

        RenderUtil.drawScaledText(g, font, title, contentX, winY + 13, 1.15f, RenderUtil.COL_TEXT, false);
        RenderUtil.drawScaledText(g, font, RenderUtil.trim(font, sub, (int) ((contentW - 36) / 0.78f)),
                contentX, winY + 27, 0.78f, RenderUtil.COL_TEXT_MUTED, false);

        // Close X button
        int cx = winX + winW - 28;
        int cy = winY + 11;
        boolean hov = RenderUtil.inside(mouseX, mouseY, cx, cy, 18, 18);
        RenderUtil.drawCard(g, cx, cy, 18, 18, 4, hov ? RenderUtil.COL_RED_BG : RenderUtil.COL_CARD,
                hov ? RenderUtil.COL_RED : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "x", cx + 6, cy + 5, hov ? RenderUtil.COL_RED : RenderUtil.COL_TEXT_MUTED);
        zones.add(new Zone(cx, cy, 18, 18, this::onClose));

        g.fill(winX + sideW + 1, winY + 40, winX + winW - 1, winY + 41, RenderUtil.COL_DIVIDER);
    }

    // === Category 1: Ghosts (All Settings from Images 2 & 3!) ===
    private int drawGhostsPanel(Canvas g, int mx, int my, int y) {
        // Master Enabled toggle
        y = drawToggleRow(g, mx, my, y, "Enabled", "Track Ghost profit, drops, Magic Find, Combat & Pet XP.",
                config.ghostEnabled, () -> {
                    config.ghostEnabled = !config.ghostEnabled;
                    config.save();
                });

        // Collapsible Settings Section (Image 2)
        y += 6;
        y = drawSectionHeader(g, mx, my, y, "Settings", settingsExpanded, () -> settingsExpanded = !settingsExpanded);
        if (settingsExpanded) {
            y += 4;
            y = drawDropdownRow(g, mx, my, y, "Price Source", "Choose how tracked drops are valued.",
                    config.priceSource.label, List.of("Instant Sell", "Sell Offer", "NPC"), picked -> {
                        for (PriceSource ps : PriceSource.values()) {
                            if (ps.label.equals(picked)) {
                                config.priceSource = ps;
                                config.save();
                                break;
                            }
                        }
                    });

            y = drawSliderRow(g, mx, my, y, "Bazaar Tax",
                    "Subtracted from Bazaar prices. Bazaar Flipper: none 1.25%, I 1.125%, II 1%.",
                    config.bazaarTaxPercent, 0.0, 2.0, String.format(Locale.US, "%.3f%%", config.bazaarTaxPercent),
                    val -> {
                        config.bazaarTaxPercent = Math.round(val * 40.0) / 40.0;
                        config.save();
                    },
                    () -> openNumericModal("Bazaar Tax", "Percent (0 - 5)",
                            String.format(Locale.US, "%.3f", config.bazaarTaxPercent), val -> {
                                config.bazaarTaxPercent = Math.max(0.0, Math.min(5.0, val));
                                config.save();
                            }));

            y = drawToggleRow(g, mx, my, y, "Auto Update",
                    "Get new versions from GitHub. Installed when the game closes.",
                    config.autoUpdate, () -> {
                        config.autoUpdate = !config.autoUpdate;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Pause After",
                    "Pause time tracking after a period without tracked activity.",
                    config.pauseAfterInactivity, () -> {
                        config.pauseAfterInactivity = !config.pauseAfterInactivity;
                        config.save();
                    });

            y = drawSliderRow(g, mx, my, y, "Inactivity Time",
                    "Seconds without tracked activity before timer pauses.",
                    config.inactivityTimeSeconds, 10, 600, Integer.toString(config.inactivityTimeSeconds),
                    val -> {
                        config.inactivityTimeSeconds = (int) Math.round(val);
                        config.save();
                    },
                    () -> openNumericModal("Inactivity Time", "Seconds before auto-pause (10 - 600)",
                            Integer.toString(config.inactivityTimeSeconds), val -> {
                                config.inactivityTimeSeconds = Math.max(10, Math.min(600, (int) Math.round(val)));
                                config.save();
                            }));

            y = drawSliderRow(g, mx, my, y, "Maximum Items",
                    "Maximum tracked item rows shown at once (rest grouped).",
                    config.maximumItems, 1, 20, Integer.toString(config.maximumItems),
                    val -> {
                        config.maximumItems = (int) Math.round(val);
                        config.save();
                    },
                    () -> openNumericModal("Maximum Items", "Max rows in Top Items (1 - 20)",
                            Integer.toString(config.maximumItems), val -> {
                                config.maximumItems = Math.max(1, Math.min(20, (int) Math.round(val)));
                                config.save();
                            }));
        }

        // Collapsible Details Section (Image 3)
        y += 6;
        y = drawSectionHeader(g, mx, my, y, "Details", detailsExpanded, () -> detailsExpanded = !detailsExpanded);
        if (detailsExpanded) {
            y += 4;
            y = drawToggleRow(g, mx, my, y, "Show Item Icons",
                    "Show item icons beside tracked Ghost drops.",
                    config.showItemIcons, () -> {
                        config.showItemIcons = !config.showItemIcons;
                        config.save();
                    });

            y = drawDropdownRow(g, mx, my, y, "Quantity Position",
                    "Choose where item quantities are shown.",
                    config.quantityPosition.label, List.of("Right", "Left"), picked -> {
                        config.quantityPosition = picked.equals("Left") ? QuantityPosition.LEFT : QuantityPosition.RIGHT;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Highlight Changes",
                    "Briefly highlight item quantities when they increase.",
                    config.highlightChanges, () -> {
                        config.highlightChanges = !config.highlightChanges;
                        config.save();
                    });

            // === Summary Lines interactive editor (Image 3 + Avg. Magic Find!) ===
            y = drawSummaryLinesEditor(g, mx, my, y);

            y = drawToggleRow(g, mx, my, y, "Show Background",
                    "Draw a sleek dark glass background behind the Profit HUD.",
                    config.showBackground, () -> {
                        config.showBackground = !config.showBackground;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Show Pet Leveling Card",
                    "Display Pet XP/h, Next Level, and Max Level (100/200) card.",
                    config.showPetSection, () -> {
                        config.showPetSection = !config.showPetSection;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Ghost Hitboxes",
                    "Box around ghosts you can see: green, orange below 50%, red below 20% health.",
                    config.ghostBoxes, () -> {
                        config.ghostBoxes = !config.ghostBoxes;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Potion & Cookie Timers",
                    "Rings for God Potion and Booster Cookie that run empty.",
                    config.showBuffTimers, () -> {
                        config.showBuffTimers = !config.showBuffTimers;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Potion & Cookie Warnings",
                    "Chat message 10 minutes before they run out.",
                    config.buffWarnings, () -> {
                        config.buffWarnings = !config.buffWarnings;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Inventory Controls",
                    "Show Sell Method, Mode, Reset & Pause pills in inventory.",
                    config.showInventoryControls, () -> {
                        config.showInventoryControls = !config.showInventoryControls;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Only in The Mist",
                    "Only track and display HUD while inside The Mist.",
                    config.onlyInTheMist, () -> {
                        config.onlyInTheMist = !config.onlyInTheMist;
                        config.save();
                    });

            y = drawToggleRow(g, mx, my, y, "Show Everywhere (Test)",
                    "Force HUD visible outside The Mist for testing.",
                    config.showInAllAreasPreview, () -> {
                        config.showInAllAreasPreview = !config.showInAllAreasPreview;
                        config.save();
                    });
        }
        return y + 8;
    }

    private int drawSummaryLinesEditor(Canvas g, int mx, int my, int y) {
        int listCount = config.summaryLines.size();
        int innerListH = Math.max(26, listCount * SUMMARY_ROW_H + 6);
        int cardH = 40 + innerListH;

        RenderUtil.drawCard(g, contentX, y, contentW, cardH, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Summary Lines", contentX + 12, y + 10, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font,
                "Drag rows to reorder. Add 'Avg. Magic Find' & more metrics.",
                contentX + 145, y + 11, 0.75f, RenderUtil.COL_TEXT_MUTED, false);

        // Add button
        int addX = contentX + 12;
        int addY = y + 23;
        boolean hovAdd = RenderUtil.inside(mx, my, addX, addY, 44, 15);
        RenderUtil.drawCard(g, addX, addY, 44, 15, 4,
                hovAdd ? RenderUtil.COL_ACCENT : RenderUtil.COL_CONTROL,
                hovAdd ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "+ Add", addX + 8, addY + 4, hovAdd ? 0xFF111618 : RenderUtil.COL_TEXT);
        zones.add(new Zone(addX, addY, 44, 15, () -> {
            List<String> avail = new ArrayList<>();
            for (SummaryLineType t : SummaryLineType.values()) {
                if (!config.summaryLines.contains(t)) {
                    avail.add(t.displayName);
                }
            }
            if (avail.isEmpty()) return;
            activeDropdown = new Dropdown(addX, addY + 17, 152, avail, "", picked -> {
                for (SummaryLineType t : SummaryLineType.values()) {
                    if (t.displayName.equals(picked)) {
                        config.summaryLines.add(t);
                        config.save();
                        break;
                    }
                }
            });
        }));

        // Delete (Trash) button
        int delX = addX + 50;
        boolean canDel = selectedSummaryIdx >= 0 && selectedSummaryIdx < config.summaryLines.size();
        boolean hovDel = canDel && RenderUtil.inside(mx, my, delX, addY, 54, 15);
        RenderUtil.drawCard(g, delX, addY, 54, 15, 4,
                hovDel ? RenderUtil.COL_RED_BG : RenderUtil.COL_CONTROL,
                canDel ? (hovDel ? RenderUtil.COL_RED : RenderUtil.COL_BORDER) : RenderUtil.COL_DIVIDER);
        RenderUtil.drawText(g, "Remove", delX + 9, addY + 4,
                canDel ? RenderUtil.COL_RED : RenderUtil.COL_TEXT_DIM);
        if (canDel) {
            zones.add(new Zone(delX, addY, 54, 15, () -> {
                if (selectedSummaryIdx >= 0 && selectedSummaryIdx < config.summaryLines.size()) {
                    config.summaryLines.remove(selectedSummaryIdx);
                    selectedSummaryIdx = Math.min(selectedSummaryIdx, config.summaryLines.size() - 1);
                    config.save();
                }
            }));
        }

        // Reorderable list container
        summaryListX = contentX + 12;
        summaryListY = y + 42;
        summaryListW = contentW - 24;
        RenderUtil.drawCard(g, summaryListX, summaryListY, summaryListW, innerListH - 4, 5,
                0xFF13191B, RenderUtil.COL_BORDER);

        if (config.summaryLines.isEmpty()) {
            RenderUtil.drawText(g, "No summary lines added. Click + Add above.",
                    summaryListX + 10, summaryListY + 7, RenderUtil.COL_TEXT_DIM);
        } else {
            for (int i = 0; i < config.summaryLines.size(); i++) {
                SummaryLineType t = config.summaryLines.get(i);
                int ry = summaryListY + 3 + i * SUMMARY_ROW_H;
                boolean sel = i == selectedSummaryIdx;
                boolean hov = RenderUtil.inside(mx, my, summaryListX + 3, ry, summaryListW - 6, SUMMARY_ROW_H - 1);
                if (sel) {
                    RenderUtil.fillRounded(g, summaryListX + 3, ry, summaryListW - 6, SUMMARY_ROW_H - 1, 3,
                            RenderUtil.COL_ACCENT_BG);
                } else if (hov) {
                    RenderUtil.fillRounded(g, summaryListX + 3, ry, summaryListW - 6, SUMMARY_ROW_H - 1, 3,
                            RenderUtil.COL_CONTROL);
                }
                // Drag handle ≡
                RenderUtil.drawText(g, "≡", summaryListX + 9, ry + 5,
                        sel ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_DIM);

                String lineText = t == SummaryLineType.AVG_MAGIC_FIND
                        ? "Avg. Magic Find  (e.g. 144 / " + config.maxMagicFindGhosts + ")"
                        : t.displayName;
                RenderUtil.drawText(g, lineText, summaryListX + 22, ry + 5,
                        sel ? RenderUtil.COL_TEXT : RenderUtil.COL_TEXT_SOFT);

                final int idx = i;
                // Subtle Up/Down reorder arrows on right
                if (i > 0) {
                    int ux = summaryListX + summaryListW - 36;
                    boolean uh = RenderUtil.inside(mx, my, ux, ry + 2, 14, 14);
                    RenderUtil.drawText(g, "^", ux + 4, ry + 5, uh ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_DIM);
                    zones.add(new Zone(ux, ry + 2, 14, 14, () -> swapSummary(idx, idx - 1)));
                }
                if (i < config.summaryLines.size() - 1) {
                    int dx = summaryListX + summaryListW - 20;
                    boolean dh = RenderUtil.inside(mx, my, dx, ry + 2, 14, 14);
                    RenderUtil.drawText(g, "v", dx + 4, ry + 5, dh ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_DIM);
                    zones.add(new Zone(dx, ry + 2, 14, 14, () -> swapSummary(idx, idx + 1)));
                }

                zones.add(new Zone(summaryListX + 3, ry, summaryListW - 42, SUMMARY_ROW_H - 1, () -> {
                    selectedSummaryIdx = idx;
                    draggingSummaryIdx = idx;
                }));
            }
        }
        return y + cardH + 4;
    }

    private void swapSummary(int a, int b) {
        if (a < 0 || b < 0 || a >= config.summaryLines.size() || b >= config.summaryLines.size()) return;
        SummaryLineType tmp = config.summaryLines.get(a);
        config.summaryLines.set(a, config.summaryLines.get(b));
        config.summaryLines.set(b, tmp);
        selectedSummaryIdx = b;
        config.save();
    }

    // === Category 2: HUD Layout ===
    private int drawHudLayoutPanel(Canvas g, int mx, int my, int y) {
        y = drawSliderRow(g, mx, my, y, "HUD Scale",
                "Or use the mouse wheel over the HUD.",
                config.hudScale, 0.5, 2.0, String.format(Locale.US, "%.2fx", config.hudScale),
                val -> {
                    config.hudScale = Math.round(val.floatValue() * 20f) / 20f;
                    config.save();
                },
                () -> openNumericModal("HUD Scale", "Scale multiplier (0.50 - 2.00)",
                        String.format(Locale.US, "%.2f", config.hudScale), val -> {
                            config.hudScale = Math.max(0.5f, Math.min(2.0f, val.floatValue()));
                            config.save();
                        }));

        y = drawToggleRow(g, mx, my, y, "Blurred Background",
                "Blur the world behind the HUD. Turning it on again needs a game restart.",
                config.blurBackground, () -> {
                    config.blurBackground = !config.blurBackground;
                    config.save();
                });

        y = drawToggleRow(g, mx, my, y, "Compact Hero Number",
                "Show 31.69M instead of full 31.692.158 for Profit / hr.",
                config.compactHeroNumber, () -> {
                    config.compactHeroNumber = !config.compactHeroNumber;
                    config.save();
                });

        // Action card: Open Interactive Editor / Reset Position
        RenderUtil.drawCard(g, contentX, y, contentW, 44, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Position: (" + config.hudX + ", " + config.hudY + ")", contentX + 12, y + 10, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, "Drag the HUD freely with a live Ghost preview.",
                contentX + 12, y + 23, 0.76f, RenderUtil.COL_TEXT_MUTED, false);

        int bx1 = contentX + contentW - 186;
        boolean hovEd = RenderUtil.inside(mx, my, bx1, y + 12, 96, 20);
        RenderUtil.drawCard(g, bx1, y + 12, 96, 20, 5,
                hovEd ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_ACCENT,
                RenderUtil.COL_ACCENT_BRIGHT);
        RenderUtil.drawText(g, "Open Editor", bx1 + (96 - font.width("Open Editor")) / 2, y + 18, 0xFF111618);
        zones.add(new Zone(bx1, y + 12, 96, 20, () -> {
            if (this.minecraft != null) {
                this.minecraft.gui.setScreen(new HudEditorScreen(config, hudOverlay, this));
            }
        }));

        int bx2 = contentX + contentW - 84;
        boolean hovRs = RenderUtil.inside(mx, my, bx2, y + 12, 72, 20);
        RenderUtil.drawCard(g, bx2, y + 12, 72, 20, 5,
                hovRs ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL,
                RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Reset Pos", bx2 + (72 - font.width("Reset Pos")) / 2, y + 18, RenderUtil.COL_TEXT_SOFT);
        zones.add(new Zone(bx2, y + 12, 72, 20, config::resetHudPosition));

        return y + 52;
    }

    // === Category 3: Combat & Pets ===
    private int drawCombatPetsPanel(Canvas g, int mx, int my, int y) {
        y = drawSliderRow(g, mx, my, y, "Max Magic Find (Ghosts)",
                "Target cap shown in Avg. Magic Find (e.g. 144 / 450).",
                config.maxMagicFindGhosts, 100, 900, Integer.toString(config.maxMagicFindGhosts),
                val -> {
                    config.maxMagicFindGhosts = (int) Math.round(val);
                    config.save();
                },
                () -> openNumericModal("Max Magic Find", "Maximum achievable MF for Ghosts (100 - 900)",
                        Integer.toString(config.maxMagicFindGhosts), val -> {
                            config.maxMagicFindGhosts = Math.max(100, Math.min(900, (int) Math.round(val)));
                            config.save();
                        }));

        y = drawToggleRow(g, mx, my, y, "All Dragon Pets Max Lvl 200",
                "Golden & Jade Dragon are always 200; enable for any Dragon.",
                config.allDragonsMax200, () -> {
                    config.allDragonsMax200 = !config.allDragonsMax200;
                    config.save();
                });

        y = drawToggleRow(g, mx, my, y, "Show Pet XP Worth",
                "How much more your pet is worth through the XP, from auction prices.",
                config.showPetValue, () -> {
                    config.showPetValue = !config.showPetValue;
                    config.save();
                });

        y = drawToggleRow(g, mx, my, y, "Count Pet XP as Profit",
                "Adds it to Total Profit. You only get these coins if you sell the pet.",
                config.countPetValue, () -> {
                    config.countPetValue = !config.countPetValue;
                    config.save();
                });

        y = drawSliderRow(g, mx, my, y, "Pet XP Multiplier",
                "Fallback multiplier if Tab doesn't display live Pet XP.",
                config.petXpMultiplier, 0.25, 2.5, String.format(Locale.US, "%.2fx", config.petXpMultiplier),
                val -> {
                    config.petXpMultiplier = Math.round(val * 20.0) / 20.0;
                    config.save();
                },
                () -> openNumericModal("Pet XP Multiplier", "Fallback multiplier (0.25 - 2.50)",
                        String.format(Locale.US, "%.2f", config.petXpMultiplier), val -> {
                            config.petXpMultiplier = Math.max(0.1, Math.min(5.0, val));
                            config.save();
                        }));

        // Live detected progression card
        y += 6;
        GhostSessionData d = tracker.getData();
        RenderUtil.drawCard(g, contentX, y, contentW, 66, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawScaledText(g, font, "LIVE DETECTED STATE", contentX + 12, y + 9, 0.68f, RenderUtil.COL_ACCENT_BRIGHT, false);

        String locStr = tracker.getCurrentLocation() + (tracker.isInTheMist() ? " (TRACKING)" : "");
        String combatStr = d.combatLevel >= 0
                ? ("Level " + d.combatLevel + " (" + FormatUtil.percent(d.combatProgressPercent) + ")")
                : "Waiting for Combat XP tick...";
        String petStr = d.activePetName.isEmpty()
                ? "Auto-detects from Tab List / Autopet"
                : ("[Lvl " + d.activePetLevel + "/" + tracker.getActivePetMaxLevel() + "] " + d.activePetName);

        drawInfoLine(g, contentX + 12, y + 22, "Location:", locStr, tracker.isInTheMist() ? RenderUtil.COL_GREEN : RenderUtil.COL_TEXT_SOFT);
        drawInfoLine(g, contentX + 12, y + 36, "Combat:", combatStr, RenderUtil.COL_TEXT_SOFT);
        drawInfoLine(g, contentX + 12, y + 50, "Active Pet:", petStr, RenderUtil.COL_TEXT_SOFT);
        return y + 74;
    }

    // === Hit feedback ===
    private int previewX, previewY;

    private int drawHitPanel(Canvas g, int mx, int my, int y) {
        HitConfig hit = config.hit;

        RenderUtil.drawCard(g, contentX, y, contentW, 104, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        previewX = contentX + 8;
        previewY = y + 8;
        g.round(previewX, previewY, PREVIEW_W, PREVIEW_H, 7, 0xFF3A4247);
        RenderUtil.drawText(g, "Test", contentX + PREVIEW_W + 22, y + 12, RenderUtil.COL_TEXT);
        String[][] tests = {{"Melee", "White X at every hit"}, {"Crit", "Gold X with a ring"},
                {"Ability", "White X with the damage"}, {"Kill", "Red X, blood and streak"}};
        for (int i = 0; i < tests.length; i++) {
            int kind = i, by = y + 26 + i * 18, bx = contentX + PREVIEW_W + 22;
            boolean hov = RenderUtil.inside(mx, my, bx, by, 52, 15);
            RenderUtil.drawCard(g, bx, by, 52, 15, 4, hov ? RenderUtil.COL_ACCENT : RenderUtil.COL_CONTROL,
                    hov ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_BORDER);
            RenderUtil.drawText(g, tests[i][0], bx + (52 - font.width(tests[i][0])) / 2, by + 4, hov ? 0xFF111618 : RenderUtil.COL_TEXT);
            RenderUtil.drawScaledText(g, font, tests[i][1], bx + 60, by + 4, 0.75f, RenderUtil.COL_TEXT_MUTED, false);
            zones.add(new Zone(bx, by, 52, 15, () -> {
                double now = HitMarker.now();
                if (kind == 3) HitFeedback.kill(preview, hit, now);
                else HitFeedback.hit(preview, hit, kind == 1 ? HitSound.Kind.CRIT : kind == 2 ? HitSound.Kind.ABILITY : HitSound.Kind.HIT, now);
            }));
        }
        y += 108;

        y = drawToggleRow(g, mx, my, y, "Enabled", "Turn all hit feedback on or off.", hit.enabled,
                () -> hitChanged(() -> hit.enabled = !hit.enabled));
        y = drawToggleRow(g, mx, my, y, "Melee Swings", "At once when your click hits a mob.", hit.meleeSwings,
                () -> hitChanged(() -> hit.meleeSwings = !hit.meleeSwings));
        y = drawToggleRow(g, mx, my, y, "Damage Numbers", "When your damage appears: abilities, arrows and crits.", hit.damageNumbers,
                () -> hitChanged(() -> hit.damageNumbers = !hit.damageNumbers));
        y = drawToggleRow(g, mx, my, y, "Hitmarker", "Show the X, and the ring for crits.", hit.hitmarker,
                () -> hitChanged(() -> hit.hitmarker = !hit.hitmarker));
        y = drawToggleRow(g, mx, my, y, "Kill Marker", "Show the red X with blood.", hit.killMarker,
                () -> hitChanged(() -> hit.killMarker = !hit.killMarker));
        y = drawToggleRow(g, mx, my, y, "Kill Streak", "Show x2, x3 ... for kills within 3 seconds.", hit.killStreak,
                () -> hitChanged(() -> hit.killStreak = !hit.killStreak));
        y = drawToggleRow(g, mx, my, y, "Sounds", "Play a sound for hits and kills.", hit.sounds,
                () -> hitChanged(() -> hit.sounds = !hit.sounds));

        y = drawDropdownRow(g, mx, my, y, "Hit Sound", "Hits, crits and abilities each sound different.", hit.hitSound.label, HitSound.labels(), picked -> {
            hitChanged(() -> hit.hitSound = HitSound.byLabel(picked));
            if (hit.hitSound == HitSound.CUSTOM && hit.hitWav.isEmpty()) browse(false);
            else HitFeedback.hit(new HitMarker(), hit, HitSound.Kind.CRIT, HitMarker.now());
        });
        if (hit.hitSound == HitSound.CUSTOM) y = drawFileRow(g, mx, my, y, "Hit .wav", hit.hitWav, () -> browse(false));
        y = drawDropdownRow(g, mx, my, y, "Kill Sound", "A streak plays a melody.", hit.killSound.label, HitSound.labels(), picked -> {
            hitChanged(() -> hit.killSound = HitSound.byLabel(picked));
            if (hit.killSound == HitSound.CUSTOM && hit.killWav.isEmpty()) browse(true);
            else HitFeedback.kill(new HitMarker(), hit, HitMarker.now());
        });
        if (hit.killSound == HitSound.CUSTOM) y = drawFileRow(g, mx, my, y, "Kill .wav", hit.killWav, () -> browse(true));

        y = drawSliderRow(g, mx, my, y, "Volume", "Loudness of both sounds.", hit.volume, 0, 100, hit.volume + "%",
                val -> hitChanged(() -> hit.volume = (int) Math.round(val)),
                () -> openNumericModal("Volume", "Percent (0 - 100)", Integer.toString(hit.volume),
                        val -> hitChanged(() -> hit.volume = (int) Math.round(val))));
        y = drawSliderRow(g, mx, my, y, "Marker Size", "The test above shows the real size.", hit.markerSize, 1, 10, Integer.toString(hit.markerSize),
                val -> hitChanged(() -> hit.markerSize = (int) Math.round(val)),
                () -> openNumericModal("Marker Size", "Size (1 - 10)", Integer.toString(hit.markerSize),
                        val -> hitChanged(() -> hit.markerSize = (int) Math.round(val))));

        y = drawSliderRow(g, mx, my, y, "Cooldown", "Shortest time between two marks. Higher is calmer.", hit.cooldownMs, 0, 1000, hit.cooldownMs + "ms",
                val -> hitChanged(() -> hit.cooldownMs = (int) Math.round(val / 10) * 10),
                () -> openNumericModal("Cooldown", "Milliseconds (0 - 1000)", Integer.toString(hit.cooldownMs),
                        val -> hitChanged(() -> hit.cooldownMs = (int) Math.round(val))));

        y = drawColorRows(g, mx, my, y, "Hit Color", 0, hit.hitColor, rgb -> hitChanged(() -> hit.hitColor = rgb));
        y = drawColorRows(g, mx, my, y, "Crit Color", 1, hit.critColor, rgb -> hitChanged(() -> hit.critColor = rgb));

        boolean confirming = System.currentTimeMillis() < confirmHitResetUntilMs;
        boolean hov = RenderUtil.inside(mx, my, contentX, y, contentW, 22);
        String label = confirming ? "Confirm Reset?" : "Reset to Defaults";
        RenderUtil.drawCard(g, contentX, y, contentW, 22, 5, hov ? RenderUtil.COL_RED_BG : RenderUtil.COL_CARD,
                confirming || hov ? RenderUtil.COL_RED : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, label, contentX + (contentW - font.width(label)) / 2, y + 7, RenderUtil.COL_RED);
        zones.add(new Zone(contentX, y, contentW, 22, () -> {
            long now = System.currentTimeMillis();
            confirmHitResetUntilMs = now < confirmHitResetUntilMs ? 0L : now + 3000L;
            if (confirmHitResetUntilMs == 0L) hitChanged(() -> config.hit = new HitConfig());
        }));
        return y + 30;
    }

    private void hitChanged(Runnable change) {
        change.run();
        config.hit.sanitize();
        config.save();
    }

    private void browse(boolean kill) {
        HitSounds.browse(file -> hitChanged(() -> {
            if (kill) config.hit.killWav = file;
            else config.hit.hitWav = file;
        }));
    }

    /** The marks move every frame, so they are drawn directly and not into the picture of the window. */
    private void drawHitPreview(GuiGraphicsExtractor graphics) {
        int top = Math.max(previewY, contentY), bottom = Math.min(previewY + PREVIEW_H, contentY + contentH);
        if (bottom <= top) return;
        graphics.enableScissor(Math.round(previewX * zoom), Math.round(top * zoom),
                Math.round((previewX + PREVIEW_W) * zoom), Math.round(bottom * zoom));
        float x = (previewX + PREVIEW_W / 2f) * zoom, y = (previewY + PREVIEW_H / 2f + 4) * zoom;
        HitMarker.crosshair(graphics, x, y);
        preview.draw(graphics, config.hit, x, y, HitMarker.unit(this.height), HitMarker.now());
        graphics.disableScissor();
    }

    private int drawFileRow(Canvas g, int mx, int my, int y, String title, String file, Runnable onBrowse) {
        int h = 34, bw = 64, bx = contentX + contentW - bw - 12, by = y + 8;
        RenderUtil.drawCard(g, contentX, y, contentW, h, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, title, contentX + 12, y + 8, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, RenderUtil.trim(font, HitSounds.name(file), (int) ((contentW - 110) / 0.8f)),
                contentX + 12, y + 20, 0.75f, file.isEmpty() ? RenderUtil.COL_AMBER : RenderUtil.COL_TEXT_MUTED, false);
        boolean hov = RenderUtil.inside(mx, my, bx, by, bw, 18);
        RenderUtil.drawCard(g, bx, by, bw, 18, 4, hov ? RenderUtil.COL_ACCENT : RenderUtil.COL_CONTROL,
                hov ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Browse", bx + (bw - font.width("Browse")) / 2, by + 5, hov ? 0xFF111618 : RenderUtil.COL_TEXT);
        zones.add(new Zone(bx, by, bw, 18, onBrowse));
        return y + h + 4;
    }

    private int drawColorRows(Canvas g, int mx, int my, int y, String title, int index, int rgb, Consumer<Integer> setter) {
        int h = 26;
        boolean open = openColor == index, hov = RenderUtil.inside(mx, my, contentX, y, contentW, h);
        RenderUtil.drawCard(g, contentX, y, contentW, h, 6, hov ? RenderUtil.COL_CARD_ALT : RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, title, contentX + 12, y + 9, RenderUtil.COL_TEXT);
        String hex = String.format(Locale.ROOT, "#%06X", rgb);
        int hx = contentX + contentW - 28 - font.width(hex);
        RenderUtil.drawText(g, hex, hx, y + 9, RenderUtil.COL_TEXT_SOFT);
        RenderUtil.drawCard(g, hx - 20, y + 6, 14, 14, 3, 0xFF000000 | rgb, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, open ? "▾" : "▸", contentX + contentW - 18, y + 9, RenderUtil.COL_ACCENT_BRIGHT);
        zones.add(new Zone(contentX, y, contentW, h, () -> openColor = open ? -1 : index));
        y += h + 4;
        if (!open) return y;
        String[] names = {"Red", "Green", "Blue"};
        for (int i = 0; i < 3; i++) {
            int shift = 16 - 8 * i, value = rgb >> shift & 0xFF;
            Consumer<Double> set = val -> setter.accept(
                    rgbNow(index) & ~(0xFF << shift) | (int) Math.max(0, Math.min(255, Math.round(val))) << shift);
            y = drawSliderRow(g, mx, my, y, names[i], title, value, 0, 255, Integer.toString(value), set,
                    () -> openNumericModal(title, "0 - 255", Integer.toString(value), set));
        }
        return y;
    }

    private int rgbNow(int index) {
        return index == 0 ? config.hit.hitColor : config.hit.critColor;
    }

    // === Category 4: API & Prices ===
    private int drawApiPricesPanel(Canvas g, int mx, int my, int y) {
        SkyblockPriceService ps = tracker.getPrices();
        RenderUtil.drawCard(g, contentX, y, contentW, 44, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        boolean live = ps.getLastBazaarUpdateMs() > 0L;
        RenderUtil.drawText(g, "Hypixel Public API v2", contentX + 12, y + 10, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font,
                ps.getStatusText() + " • Every " + SkyblockPriceService.BAZAAR_SECONDS + "s • Updated " + FormatUtil.ageShort(ps.getLastBazaarUpdateMs()),
                contentX + 12, y + 23, 0.78f, live ? RenderUtil.COL_GREEN : RenderUtil.COL_AMBER, false);

        int bx = contentX + contentW - 106;
        boolean hov = RenderUtil.inside(mx, my, bx, y + 12, 94, 20);
        RenderUtil.drawCard(g, bx, y + 12, 94, 20, 5,
                hov ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_CONTROL,
                hov ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Refresh Prices", bx + (94 - font.width("Refresh Prices")) / 2, y + 18,
                hov ? 0xFF111618 : RenderUtil.COL_TEXT);
        zones.add(new Zone(bx, y + 12, 94, 20, ps::refreshAllAsync));
        y += 52;

        // Live Ghost drop price table
        RenderUtil.drawCard(g, contentX, y, contentW, 18, 5, RenderUtil.COL_CARD_ALT, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Tracked Ghost Drop", contentX + 26, y + 5, RenderUtil.COL_TEXT_MUTED);
        int col1 = contentX + contentW - 196;
        int col2 = contentX + contentW - 122;
        int col3 = contentX + contentW - 50;
        RenderUtil.drawText(g, "Inst. Sell", col1, y + 5, RenderUtil.COL_TEXT_MUTED);
        RenderUtil.drawText(g, "Sell Offer", col2, y + 5, RenderUtil.COL_TEXT_MUTED);
        RenderUtil.drawText(g, "NPC", col3, y + 5, RenderUtil.COL_TEXT_MUTED);
        y += 20;

        for (GhostDrop drop : GhostDrop.values()) {
            if (drop.isCoins || drop == GhostDrop.PET_XP) continue;
            RenderUtil.drawCard(g, contentX, y, contentW, 18, 3, RenderUtil.COL_CARD, RenderUtil.COL_DIVIDER);
            RenderUtil.drawScaledItem(g, drop.icon(), contentX + 6, y + 2.5f, 0.78f);
            RenderUtil.drawText(g, RenderUtil.trim(font, drop.displayName, contentW - 230), contentX + 26, y + 5, RenderUtil.COL_TEXT_SOFT);
            RenderUtil.drawText(g, FormatUtil.compact(ps.unitPrice(drop, PriceSource.INSTANT_SELL)), col1, y + 5, RenderUtil.COL_VALUE_ORANGE);
            RenderUtil.drawText(g, FormatUtil.compact(ps.unitPrice(drop, PriceSource.SELL_OFFER)), col2, y + 5, RenderUtil.COL_GREEN);
            RenderUtil.drawText(g, FormatUtil.compact(ps.unitPrice(drop, PriceSource.NPC)), col3, y + 5, RenderUtil.COL_TEXT_MUTED);
            y += 20;
        }
        return y + 6;
    }

    // === Reusable Sleek Setting Rows ===
    private int drawSectionHeader(Canvas g, int mx, int my, int y, String label,
                                  boolean expanded, Runnable onToggle) {
        boolean hov = RenderUtil.inside(mx, my, contentX, y, contentW, 20);
        RenderUtil.drawCard(g, contentX, y, contentW, 20, 5,
                hov ? RenderUtil.COL_CARD_ALT : 0xFF171E20, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, expanded ? "▾" : "▸", contentX + 10, y + 6, RenderUtil.COL_ACCENT_BRIGHT);
        RenderUtil.drawText(g, label, contentX + 22, y + 6,
                expanded ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_SOFT);
        zones.add(new Zone(contentX, y, contentW, 20, onToggle));
        return y + 22;
    }

    private int drawToggleRow(Canvas g, int mx, int my, int y, String title, String desc,
                              boolean value, Runnable onToggle) {
        int h = 34;
        RenderUtil.drawCard(g, contentX, y, contentW, h, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, title, contentX + 12, y + 8, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, RenderUtil.trim(font, desc, (int) ((contentW - 76) / 0.75f)),
                contentX + 12, y + 20, 0.75f, RenderUtil.COL_TEXT_MUTED, false);

        int sw = 34, sh = 16;
        int sx = contentX + contentW - sw - 12;
        int sy = y + (h - sh) / 2;
        boolean hov = RenderUtil.inside(mx, my, contentX, y, contentW, h);
        RenderUtil.drawToggleSwitch(g, sx, sy, sw, sh, value, hov);
        zones.add(new Zone(contentX, y, contentW, h, onToggle));
        return y + h + 4;
    }

    private int drawDropdownRow(Canvas g, int mx, int my, int y, String title, String desc,
                                String current, List<String> options, Consumer<String> onPick) {
        int h = 36;
        RenderUtil.drawCard(g, contentX, y, contentW, h, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, title, contentX + 12, y + 9, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, RenderUtil.trim(font, desc, (int) ((contentW - 140) / 0.75f)),
                contentX + 12, y + 21, 0.75f, RenderUtil.COL_TEXT_MUTED, false);

        int dw = 108, dh = 20;
        int dx = contentX + contentW - dw - 12;
        int dy = y + (h - dh) / 2;
        boolean hov = RenderUtil.inside(mx, my, dx, dy, dw, dh);
        RenderUtil.drawCard(g, dx, dy, dw, dh, 4,
                hov ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL,
                hov ? RenderUtil.COL_ACCENT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, current, dx + 8, dy + 6, RenderUtil.COL_TEXT);
        RenderUtil.drawText(g, "▾", dx + dw - 12, dy + 6, RenderUtil.COL_ACCENT_BRIGHT);
        zones.add(new Zone(dx, dy, dw, dh, () ->
{
            // Upwards if there is no room below
            int below = dy + dh + 2, listH = options.size() * 18 + 4;
            int top = below + listH > winY + winH + 20 ? Math.max(winY, dy - 2 - listH) : below;
            activeDropdown = new Dropdown(dx, top, dw, options, current, onPick);
        }));
        return y + h + 4;
    }

    private int drawSliderRow(Canvas g, int mx, int my, int y, String title, String desc,
                              double value, double min, double max, String valueLabel,
                              Consumer<Double> onSlide, Runnable onBoxClick) {
        int h = 38;
        RenderUtil.drawCard(g, contentX, y, contentW, h, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, title, contentX + 12, y + 8, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, RenderUtil.trim(font, desc, (int) ((contentW - 190) / 0.75f)),
                contentX + 12, y + 21, 0.75f, RenderUtil.COL_TEXT_MUTED, false);

        // Numeric value box on far right
        int boxW = 46, boxH = 18;
        int boxX = contentX + contentW - boxW - 12;
        int boxY = y + (h - boxH) / 2;
        boolean hovBox = RenderUtil.inside(mx, my, boxX, boxY, boxW, boxH);
        RenderUtil.drawCard(g, boxX, boxY, boxW, boxH, 4,
                hovBox ? RenderUtil.COL_CONTROL_HOV : 0xFF13191B,
                hovBox ? RenderUtil.COL_ACCENT : RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, valueLabel, boxX + (boxW - font.width(valueLabel)) / 2, boxY + 5, RenderUtil.COL_ACCENT_BRIGHT);
        zones.add(new Zone(boxX, boxY, boxW, boxH, onBoxClick));

        // Sleek slider bar
        int slW = 92;
        int slX = boxX - slW - 10;
        int slY = y + h / 2 - 2;
        float t = (float) Math.max(0.0, Math.min(1.0, (value - min) / (max - min)));
        RenderUtil.drawProgressBar(g, slX, slY, slW, 4, t, 0xFF2B3538, RenderUtil.COL_ACCENT);
        int knobX = slX + Math.round(slW * t) - 5;
        RenderUtil.fillRounded(g, knobX, slY - 3, 10, 10, 5, 0xFFF5F7F7);

        zones.add(new Zone(slX - 4, slY - 7, slW + 8, 18, () -> {
            activeSlider = new SliderDrag(slX, slW, min, max, onSlide);
            applySlider(mx);
        }));
        return y + h + 4;
    }

    private void drawInfoLine(Canvas g, int x, int y, String k, String v, int valColor) {
        RenderUtil.drawText(g, k, x, y, RenderUtil.COL_TEXT_MUTED);
        RenderUtil.drawText(g, RenderUtil.trim(font, v, contentW - 100), x + 76, y, valColor);
    }

    private void drawDropdown(Canvas g, int mx, int my, Dropdown dd) {
        int rowH = 18;
        int totalH = dd.options.size() * rowH + 4;
        RenderUtil.drawCard(g, dd.x, dd.y, dd.w, totalH, 5, 0xFA1A2124, RenderUtil.COL_ACCENT);
        for (int i = 0; i < dd.options.size(); i++) {
            String opt = dd.options.get(i);
            int ry = dd.y + 2 + i * rowH;
            boolean hov = RenderUtil.inside(mx, my, dd.x + 2, ry, dd.w - 4, rowH);
            boolean sel = opt.equals(dd.selected);
            if (hov || sel) {
                RenderUtil.fillRounded(g, dd.x + 2, ry, dd.w - 4, rowH, 3,
                        hov ? RenderUtil.COL_ACCENT_BG : RenderUtil.COL_CONTROL);
            }
            RenderUtil.drawText(g, opt, dd.x + 8, ry + 5, sel ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_SOFT);
            overlayZones.add(new Zone(dd.x + 2, ry, dd.w - 4, rowH, () -> {
                dd.onPick.accept(opt);
                activeDropdown = null;
            }));
        }
    }

    private void openNumericModal(String title, String subtitle, String initial, Consumer<Double> onSave) {
        activeModal = new NumericModal(title, subtitle, onSave);
        if (modalInput != null) {
            modalInput.setValue(initial);
            focus(modalInput);
        }
    }

    private void drawNumericModal(Canvas g, int mx, int my, NumericModal modal, int x, int y) {
        int mw = MODAL_W, mh = MODAL_H;
        RenderUtil.drawCard(g, x, y, mw, mh, 8, RenderUtil.COL_WINDOW, RenderUtil.COL_ACCENT);
        RenderUtil.drawText(g, modal.title, x + 14, y + 12, RenderUtil.COL_TEXT);
        RenderUtil.drawScaledText(g, font, modal.subtitle, x + 14, y + 25, 0.76f, RenderUtil.COL_TEXT_MUTED, false);
        RenderUtil.drawCard(g, x + 14, y + 40, mw - 28, 20, 4, 0xFF101517, RenderUtil.COL_BORDER);
        boolean caret = System.currentTimeMillis() / 500 % 2 == 0;
        RenderUtil.drawText(g, modalInput.getValue() + (caret ? "|" : ""), x + 20, y + 46, RenderUtil.COL_TEXT);

        int bw = 64;
        int sx = x + mw - bw - 14;
        int by = y + mh - 28;
        boolean hovS = RenderUtil.inside(mx, my, sx, by, bw, 18);
        RenderUtil.drawCard(g, sx, by, bw, 18, 4,
                hovS ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_ACCENT,
                RenderUtil.COL_ACCENT_BRIGHT);
        RenderUtil.drawText(g, "Save", sx + (bw - font.width("Save")) / 2, by + 5, 0xFF111618);
        overlayZones.add(new Zone(sx, by, bw, 18, this::commitModal));

        int cx = sx - bw - 8;
        boolean hovC = RenderUtil.inside(mx, my, cx, by, bw, 18);
        RenderUtil.drawCard(g, cx, by, bw, 18, 4,
                hovC ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL, RenderUtil.COL_BORDER);
        RenderUtil.drawText(g, "Cancel", cx + (bw - font.width("Cancel")) / 2, by + 5, RenderUtil.COL_TEXT_MUTED);
        overlayZones.add(new Zone(cx, by, bw, 18, () -> activeModal = null));
    }

    private void commitModal() {
        if (activeModal == null || modalInput == null) return;
        try {
            double val = Double.parseDouble(modalInput.getValue().trim().replace(",", "."));
            activeModal.onSave.accept(val);
        } catch (NumberFormatException ignored) {}
        activeModal = null;
    }

    private void applySlider(double mx) {
        if (activeSlider == null) return;
        double t = Math.max(0.0, Math.min(1.0, (mx - activeSlider.x) / activeSlider.w));
        double val = activeSlider.min + t * (activeSlider.max - activeSlider.min);
        activeSlider.setter.accept(val);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (activeModal != null && modalInput != null && modalInput.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = event.x() / zoom;
            double my = event.y() / zoom;
            if (!overlayZones.isEmpty()) {
                for (int i = overlayZones.size() - 1; i >= 0; i--) {
                    Zone z = overlayZones.get(i);
                    if (RenderUtil.inside(mx, my, z.x, z.y, z.w, z.h)) {
                        z.action.run();
                        return true;
                    }
                }
                if (activeDropdown != null) {
                    activeDropdown = null;
                    return true;
                }
                return true;
            }
            if (searching) focus(null);
            for (int i = zones.size() - 1; i >= 0; i--) {
                Zone z = zones.get(i);
                if (RenderUtil.inside(mx, my, z.x, z.y, z.w, z.h)) {
                    z.action.run();
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (activeSlider != null) {
            applySlider(event.x() / zoom);
            return true;
        }
        if (draggingSummaryIdx >= 0 && !config.summaryLines.isEmpty()) {
            int targetIdx = (int) Math.floor((event.y() / zoom - (summaryListY + 3)) / SUMMARY_ROW_H);
            targetIdx = Math.max(0, Math.min(config.summaryLines.size() - 1, targetIdx));
            if (targetIdx != draggingSummaryIdx) {
                swapSummary(draggingSummaryIdx, targetIdx);
                draggingSummaryIdx = targetIdx;
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        activeSlider = null;
        draggingSummaryIdx = -1;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (activeDropdown != null || activeModal != null) return true;
        if (RenderUtil.inside(mouseX / zoom, mouseY / zoom, contentX - 4, contentY, contentW + 16, contentH)) {
            this.scrollY = Math.max(0.0, Math.min(maxScrollY, this.scrollY - scrollY * 24.0));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (activeModal != null) {
            if (event.isEscape()) {
                activeModal = null;
                return true;
            }
            if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
                commitModal();
                return true;
            }
            return super.keyPressed(event);
        }
        if (event.isEscape() && searching) {
            focus(null);
            return true;
        }
        if (event.isEscape() && activeDropdown != null) {
            activeDropdown = null;
            return true;
        }
        return super.keyPressed(event);
    }
}
