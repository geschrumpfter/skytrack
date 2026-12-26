package de.eldin.skytrack;

import com.mojang.brigadier.arguments.StringArgumentType;
import de.eldin.skytrack.data.GhostSessionData;
import de.eldin.skytrack.gui.Canvas;
import de.eldin.skytrack.gui.GhostBoxes;
import de.eldin.skytrack.gui.SkyTrackConfigScreen;
import de.eldin.skytrack.gui.GlassBlur;
import de.eldin.skytrack.hit.HitFeedback;
import de.eldin.skytrack.tracker.GhostTracker;
import de.eldin.skytrack.update.Updater;
import de.eldin.skytrack.util.FormatUtil;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;

final class Hooks {
    static void register() {
        // Read messages before other mods hide or rewrite them (action bar XP, sack messages)
        Identifier early = Identifier.fromNamespaceAndPath("skytrack", "early");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            try {
                if (!overlay) SkyTrackClient.getTracker().getForgeShopping().chat(message.getString());
                SkyTrackClient.getTracker().onGameMessage(message, overlay);
            } catch (Exception | LinkageError e) {
                SkyTrackClient.LOGGER.warn("SkyTrack message handling failed", e);
            }
            return true;
        });

        GlassBlur.init(SkyTrackClient.getConfig());
        LevelRenderEvents.COLLECT_SUBMITS.register(GhostBoxes::render);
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

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (SkyTrackClient.getTracker().getForgeShopping().tick(client, System.currentTimeMillis())) {
                client.gui.setScreen(SkyTrackConfigScreen.forge(SkyTrackClient.getTracker(), SkyTrackClient.getHudOverlay()));
            }
            GhostBoxes.tick(client);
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

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
            for (String name : new String[]{"skytrack", "st"}) {
                dispatcher.register(ClientCommands.literal(name).then(ClientCommands.literal("goal")
                        .executes(c -> goal(c.getSource(), ""))
                        .then(ClientCommands.argument("amount", StringArgumentType.greedyString())
                                .executes(c -> goal(c.getSource(), StringArgumentType.getString(c, "amount"))))));
            }
        });

        try {
            hitFeedback();
        } catch (RuntimeException | LinkageError e) {
            SkyTrackClient.LOGGER.warn("SkyTrack hit feedback could not be started", e);
        }

        // Loading fonts takes a moment; do it before the HUD is first shown
        Thread fonts = new Thread(Canvas::warmUp, "skytrack-fonts");
        fonts.setDaemon(true);
        fonts.start();
    }

    private static void hitFeedback() {
        AttackEntityCallback.EVENT.register(HitFeedback::attack);
        ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
            if (clicks > 0) HitFeedback.clicked();
            return false;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            HitFeedback.clicked();
            return InteractionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(HitFeedback::tick);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath("skytrack", "hit_feedback"),
                (graphics, delta) -> HitFeedback.render(graphics));
    }

    /** /skytrack goal 500m, /skytrack goal off, /skytrack goal */
    private static int goal(FabricClientCommandSource source, String text) {
        GhostTracker tracker = SkyTrackClient.getTracker();
        GhostSessionData data = tracker.getData();
        String answer;
        if (text.isBlank()) {
            answer = data.goalCoins > 0.0
                    ? "§fGoal: " + FormatUtil.compact(tracker.getGoalProfit()) + " of " + FormatUtil.compact(data.goalCoins) + ". §7/st goal off removes it."
                    : "§fNo goal set. §7Example: /st goal 500m or /st goal 1.5b";
        } else if (text.strip().matches("(?i)off|clear|reset|0")) {
            data.setGoal(0.0);
            answer = "§fGoal removed.";
        } else {
            double coins = FormatUtil.parseCoins(text);
            if (coins >= 1000.0) {
                data.setGoal(coins);
                answer = "§aGoal set: " + FormatUtil.compact(coins) + " coins. §7It counts everything you farm from now on.";
            } else {
                answer = "§cI don't understand \"" + text + "\". §7Example: 500m or 1.5b";
            }
        }
        source.sendFeedback(Component.literal("§6[SkyTrack] " + answer));
        return 1;
    }
}
