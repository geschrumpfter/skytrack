package de.eldin.skytrack.forge;

import de.eldin.skytrack.gui.SkyTrackConfigScreen;
import de.eldin.skytrack.util.FormatUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shopping list for one forge recipe. A click on a material copies the amount and opens its Bazaar
 * page; once that menu is closed, the list comes back.
 */
public final class ForgeShopping {
    public static final int MAX_SLOTS = 7;
    private static final Pattern BOUGHT = Pattern.compile("^\\[Bazaar] (?:Bought|Buy Order Setup!) ([\\d,]+)x (.+?) for [\\d,.]+");

    private static final long NO_ANSWER_MS = 5000L;
    /** Menus replace each other within a moment, but after typing an amount the server takes longer. */
    private static final long AFTER_MENU_MS = 300L, AFTER_INPUT_MS = 2500L;

    private ForgeBook.Recipe recipe;
    private final Map<String, Integer> bought = new HashMap<>();
    private String copied = "";

    private boolean away, menuSeen, menuWasLast;
    private long leftMs, nothingOpenMs;

    public ForgeBook.Recipe recipe() {
        return recipe;
    }

    public void open(ForgeBook.Recipe r) {
        if (recipe != null && recipe.id().equals(r.id())) return;
        recipe = r;
        bought.clear();
        copied = "";
    }

    public void close() {
        recipe = null;
        bought.clear();
        copied = "";
    }

    /** Material that was clicked last. */
    public String copied() {
        return copied;
    }

    public int bought(ForgeBook.Input in, int slots) {
        return Math.min(in.count() * slots, bought.getOrDefault(in.id(), 0));
    }

    public int missing(ForgeBook.Input in, int slots) {
        return in.count() * slots - bought(in, slots);
    }

    /** Ticks a material off by hand, or back on. */
    public void toggle(ForgeBook.Input in, int slots) {
        bought.put(in.id(), missing(in, slots) > 0 ? in.count() * slots : 0);
    }

    /** Copies the missing amount and opens the Bazaar, or the auction house for items sold there. */
    public void shop(Minecraft client, ForgeBook.Input in, int slots, boolean bazaar, boolean buyable) {
        int amount = missing(in, slots) > 0 ? missing(in, slots) : in.count() * slots;
        client.keyboardHandler.setClipboard(Integer.toString(amount));
        copied = in.id();
        if (!buyable || client.player == null) return;
        away = true;
        menuSeen = menuWasLast = false;
        leftMs = System.currentTimeMillis();
        nothingOpenMs = 0L;
        client.gui.setScreen(null);
        client.player.connection.sendCommand((bazaar ? "bz " : "ahs ") + in.name().replaceFirst(" Pet$", ""));
    }

    /** Counts what is bought or ordered while the list is in use. */
    public void chat(String message) {
        if (recipe == null) return;
        Matcher m = BOUGHT.matcher(FormatUtil.stripColor(message).trim());
        if (!m.find()) return;
        String name = plain(m.group(2));
        for (ForgeBook.Input in : recipe.inputs()) {
            if (plain(in.name()).equals(name)) bought.merge(in.id(), Integer.parseInt(m.group(1).replace(",", "")), Integer::sum);
        }
    }

    private static String plain(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Every game tick; true when the list should be opened again. */
    public boolean tick(Minecraft client, long now) {
        if (!away) return false;
        Screen screen = client.gui.screen();
        if (client.player == null || recipe == null || screen instanceof SkyTrackConfigScreen) {
            away = false;
            return false;
        }
        if (screen != null) {
            nothingOpenMs = 0L;
            menuWasLast = screen instanceof AbstractContainerScreen<?> && !(screen instanceof InventoryScreen);
            menuSeen |= menuWasLast;
            return false;
        }
        if (!menuSeen) {
            if (now - leftMs > NO_ANSWER_MS) away = false;
            return false;
        }
        if (nothingOpenMs == 0L) nothingOpenMs = now;
        if (now - nothingOpenMs < (menuWasLast ? AFTER_MENU_MS : AFTER_INPUT_MS)) return false;
        away = false;
        return true;
    }
}
