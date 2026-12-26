package de.eldin.skytrack;

import de.eldin.skytrack.gui.Canvas;
import de.eldin.skytrack.gui.GlassBlur;
import de.eldin.skytrack.update.Updater;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class Hooks {
    static void register() {
        // Read messages before other mods hide or rewrite them (action bar XP, sack messages)
        Identifier early = Identifier.fromNamespaceAndPath("skytrack", "early");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            try {
                SkyTrackClient.getTracker().onGameMessage(message, overlay);
            } catch (Exception e) {
                SkyTrackClient.LOGGER.warn("SkyTrack message handling failed", e);
            }
            return true;
        });

        GlassBlur.init(SkyTrackClient.getConfig());
        LevelRenderEvents.END_MAIN.register(context -> GlassBlur.copyWorld());

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen) {
                ScreenMouseEvents.allowMouseScroll(screen).register((s, x, y, horizontal, vertical) ->
                        !SkyTrackClient.getHudOverlay().handleMouseScroll(x, y, vertical));
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            SkyTrackClient.getConfig().blurStarting = false;
            SkyTrackClient.getConfig().flush();
        });

        Updater.start(SkyTrackClient.getConfig());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            String ready = Updater.pollNotice();
            if (ready == null) return;
            try {
                client.player.sendSystemMessage(Component.literal("§6[SkyTrack] §fUpdate " + ready
                        + " is ready. It is installed when you close Minecraft."));
            } catch (LinkageError e) {
                SkyTrackClient.LOGGER.warn("SkyTrack could not show the update message", e);
            }
        });

        // Loading fonts takes a moment; do it before the HUD is first shown
        Thread fonts = new Thread(Canvas::warmUp, "skytrack-fonts");
        fonts.setDaemon(true);
        fonts.start();
    }
}
