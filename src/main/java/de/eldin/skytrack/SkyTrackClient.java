package de.eldin.skytrack;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.data.GhostSessionData;
import de.eldin.skytrack.gui.GhostHudOverlay;
import de.eldin.skytrack.gui.HudEditorScreen;
import de.eldin.skytrack.gui.SkyTrackConfigScreen;
import de.eldin.skytrack.market.SkyblockPriceService;
import de.eldin.skytrack.tracker.GhostTracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SkyTrackClient implements ClientModInitializer {
    public static final String MOD_ID = "skytrack";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final KeyMapping.Category KEY_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "general"));
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath(MOD_ID, "ghost_profit_hud");

    private static SkyTrackConfig config;
    private static GhostSessionData data;
    private static SkyblockPriceService priceService;
    private static GhostTracker tracker;
    private static GhostHudOverlay hudOverlay;

    private static KeyMapping openConfigKey;
    private static KeyMapping openEditorKey;

    private static boolean tickFailed = false;
    private static boolean openConfigNextTick = false;
    private static boolean openEditorNextTick = false;

    @Override
    public void onInitializeClient() {
        config = SkyTrackEntry.config;
        data = GhostSessionData.load();
        priceService = new SkyblockPriceService();
        priceService.start();

        tracker = new GhostTracker(config, data, priceService);
        hudOverlay = new GhostHudOverlay(tracker);

        // Hotkeys
        openConfigKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skytrack.open_config",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_RSHIFT,
                KEY_CATEGORY
        ));
        openEditorKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skytrack.open_hud_editor",
                InputConstants.Type.KEYBOARD,
                config.openHudEditorKeyCode,
                KEY_CATEGORY
        ));

        // Commands: /skytrack, /st, /ghost
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> {
            dispatcher.register(ClientCommands.literal("skytrack")
                    .executes(c -> { openConfigNextTick = true; return Command.SINGLE_SUCCESS; })
                    .then(ClientCommands.literal("hud").executes(c -> { openEditorNextTick = true; return Command.SINGLE_SUCCESS; }))
                    .then(ClientCommands.literal("reset").executes(c -> { tracker.resetSession(); return Command.SINGLE_SUCCESS; }))
                    .then(ClientCommands.literal("pause").executes(c -> { tracker.togglePause(); return Command.SINGLE_SUCCESS; })));
            dispatcher.register(ClientCommands.literal("st")
                    .executes(c -> { openConfigNextTick = true; return Command.SINGLE_SUCCESS; }));
            dispatcher.register(ClientCommands.literal("ghost")
                    .executes(c -> { openConfigNextTick = true; return Command.SINGLE_SUCCESS; }));
        });

        // Tick loop
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openConfigKey.consumeClick()) {
                openConfigNextTick = true;
            }
            while (openEditorKey.consumeClick()) {
                openEditorNextTick = true;
            }

            if (openEditorNextTick) {
                openEditorNextTick = false;
                client.gui.setScreen(new HudEditorScreen(config, hudOverlay, null));
            } else if (openConfigNextTick) {
                openConfigNextTick = false;
                client.gui.setScreen(new SkyTrackConfigScreen(tracker, hudOverlay));
            }

            if (tickFailed) return;
            try {
                tracker.onClientTick(client);
            } catch (RuntimeException | LinkageError e) {
                tickFailed = true;
                LOGGER.error("SkyTrack tracking switched off after an error", e);
            }
        });

        // Action bar & Chat listener (Combat XP, Rare Drops, Magic Find, 1M drop, Pet events)
        Hooks.register();

        // In-game HUD overlay (before chat so chat still stays readable)
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, HUD_ID,
                (graphics, deltaTracker) -> hudOverlay.renderGameplay(graphics));

        // Inventory Screen interactive controls (Image 5) & drag-to-move!
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
                ScreenEvents.afterExtract(screen).register((s, g, mouseX, mouseY, delta) ->
                        hudOverlay.renderInInventory(g, mouseX, mouseY));
                ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                        !hudOverlay.handleMouseClick(event.x(), event.y(), event.button()));
                ScreenMouseEvents.allowMouseDrag(screen).register((s, event, dx, dy) ->
                        !hudOverlay.handleMouseDrag(event.x(), event.y()));
                ScreenMouseEvents.allowMouseRelease(screen).register((s, event) ->
                        !hudOverlay.handleMouseRelease());
            }
        });

        // Clean save & shutdown on exit
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            data.save();
            config.save();
            priceService.shutdown();
        });

        LOGGER.info("SkyTrack (Ghost Profit Tracker) initialized! Use /skytrack or Right Shift.");
    }

    public static SkyTrackConfig getConfig() {
        return config;
    }

    public static GhostTracker getTracker() {
        return tracker;
    }

    public static GhostHudOverlay getHudOverlay() {
        return hudOverlay;
    }
}
