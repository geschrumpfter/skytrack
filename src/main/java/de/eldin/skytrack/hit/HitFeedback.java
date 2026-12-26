package de.eldin.skytrack.hit;

import de.eldin.skytrack.SkyTrackClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds out when the player hits or kills something. A melee swing counts at the click. Abilities, arrows
 * and crits are only known from the damage number that Hypixel shows as the name of an armor stand.
 */
public final class HitFeedback {
    /** Also matches numbers that other mods shortened, like 2,167k. */
    private static final Pattern NUMBER = Pattern.compile("([✧✯]?)\\d[\\d.,]*[kKmMbBtT]?[✧✯]?[❤+⚔☄♞]?");
    private static final Pattern FORMATTING = Pattern.compile("§.");
    private static final double RANGE = 40, NEAR = 6, ACTION_MS = 3000;

    private record Target(LivingEntity entity, double hitAt) {}

    private static final HitMarker MARKER = new HitMarker();
    private static final Map<Integer, Target> targets = new HashMap<>();
    private static final Set<Integer> counted = new HashSet<>();
    private static final Set<Integer> dead = new HashSet<>();
    private static Object world;
    private static double actionAt = -1e9, meleeAt = -1e9;
    private static boolean broken;

    private HitFeedback() {}

    private static HitConfig config() {
        return SkyTrackClient.getConfig().hit;
    }

    /** Left click on a mob. Never changes the attack itself. */
    public static InteractionResult attack(Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
        try {
            if (!broken && config().enabled && player == Minecraft.getInstance().player
                    && entity instanceof LivingEntity target && !(entity instanceof ArmorStand) && target.isAlive() && isMob(target)) {
                double now = HitMarker.now();
                actionAt = now;
                targets.put(target.getId(), new Target(target, now));
                meleeAt = now;
                if (config().meleeSwings) hit(MARKER, config(), HitSound.Kind.HIT, now);
            }
        } catch (RuntimeException | LinkageError e) {
            off(e);
        }
        return InteractionResult.PASS;
    }

    /** Any left or right click, also into the air. */
    public static void clicked() {
        actionAt = HitMarker.now();
    }

    public static void tick(Minecraft client) {
        if (broken) return;
        try {
            if (client.level != world) {
                world = client.level;
                targets.clear();
                counted.clear();
                dead.clear();
            }
            if (client.player == null || client.level == null || !config().enabled) return;
            double now = HitMarker.now();
            numbers(client, now);
            kills(client, now);
        } catch (RuntimeException | LinkageError e) {
            off(e);
        }
    }

    private static void numbers(Minecraft client, double now) {
        List<ArmorStand> found = new ArrayList<>();
        List<LivingEntity> mobs = new ArrayList<>();
        boolean any = false, crit = false;
        for (Entity e : client.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity living) || e == client.player) continue;
            if (!(e instanceof ArmorStand stand)) {
                // Version 4 is a real player, Hypixel's own ones have another
                if (!(e instanceof Player) || e.getUUID().version() != 4) mobs.add(living);
                continue;
            }
            if (stand.tickCount > 20 || counted.contains(stand.getId())) continue;
            Component name = stand.getCustomName();
            if (name == null) continue;
            var match = NUMBER.matcher(FORMATTING.matcher(name.getString()).replaceAll("").strip());
            if (!match.matches()) continue;
            counted.add(stand.getId());
            double distance = distance(client.player, stand);
            // Far away it only counts shortly after an own click, so other players' hits stay silent
            if (distance > RANGE || distance > NEAR && now - actionAt > ACTION_MS) continue;
            any = true;
            crit |= !match.group(1).isEmpty();
            found.add(stand);
        }
        if (!any) return;
        for (ArmorStand stand : found) {
            LivingEntity nearest = null;
            double best = 5;
            for (LivingEntity mob : mobs) {
                double distance = distance(mob, stand);
                if (distance < best && !dead.contains(mob.getId()) && isMob(mob)) {
                    best = distance;
                    nearest = mob;
                }
            }
            if (nearest != null) targets.put(nearest.getId(), new Target(nearest, now));
        }
        if (config().damageNumbers) {
            // Without a swing just before, the damage comes from an ability or an arrow
            boolean melee = now - meleeAt < 500;
            hit(MARKER, config(), crit ? HitSound.Kind.CRIT : melee ? HitSound.Kind.HIT : HitSound.Kind.ABILITY, now);
        }
    }

    private static void kills(Minecraft client, double now) {
        for (Iterator<Target> it = targets.values().iterator(); it.hasNext(); ) {
            Target target = it.next();
            double age = now - target.hitAt;
            if (target.entity.isAlive()) {
                if (age > 5000) it.remove();
                continue;
            }
            it.remove();
            // Without a death it only vanished, for example because it was too far away
            boolean died = target.entity.getHealth() <= 0f;
            if (age < (died ? 3000 : 800) && dead.add(target.entity.getId())) kill(MARKER, config(), now);
        }
    }

    /**
     * NPCs like the Bazaar are players or villagers with "CLICK" above them. Mobs that look like players
     * have their health there instead.
     */
    private static boolean isMob(LivingEntity target) {
        boolean health = false;
        for (Entity e : Minecraft.getInstance().level.entitiesForRendering()) {
            if (!(e instanceof ArmorStand stand)) continue;
            double x = e.getX() - target.getX(), y = e.getY() - target.getY(), z = e.getZ() - target.getZ();
            if (x * x + z * z > 1 || y < -2 || y > 5) continue;
            Component name = stand.getCustomName();
            if (name == null) continue;
            String text = FORMATTING.matcher(name.getString()).replaceAll("").strip();
            if (text.equals("CLICK")) return false;
            health |= text.contains("❤");
        }
        return health || !(target instanceof Player);
    }

    private static double distance(Entity a, Entity b) {
        double x = a.getX() - b.getX(), y = a.getY() - b.getY(), z = a.getZ() - b.getZ();
        return Math.sqrt(x * x + y * y + z * z);
    }

    public static void hit(HitMarker marker, HitConfig config, HitSound.Kind kind, double now) {
        if (marker.hit(kind == HitSound.Kind.CRIT, now, config.cooldownMs) && config.sounds) HitSounds.play(config, kind, 0);
    }

    public static void kill(HitMarker marker, HitConfig config, double now) {
        if (marker.kill(now, config.cooldownMs) && config.sounds) HitSounds.play(config, HitSound.Kind.KILL, marker.streak());
    }

    public static void render(GuiGraphicsExtractor g) {
        if (broken || !config().enabled) return;
        try {
            var window = Minecraft.getInstance().getWindow();
            float w = window.getGuiScaledWidth(), h = window.getGuiScaledHeight();
            MARKER.draw(g, config(), w / 2f, h / 2f, HitMarker.unit(h), HitMarker.now());
        } catch (RuntimeException | LinkageError e) {
            off(e);
        }
    }

    private static void off(Throwable t) {
        broken = true;
        LoggerFactory.getLogger("skytrack").warn("SkyTrack hit feedback is switched off after an error", t);
    }
}
