package de.eldin.skytrack.gui;

import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.forge.ForgeBook;
import de.eldin.skytrack.forge.ForgeCategory;
import de.eldin.skytrack.forge.ForgeShopping;
import de.eldin.skytrack.forge.ForgeSlots;
import de.eldin.skytrack.market.SkyblockPriceService;
import de.eldin.skytrack.tracker.GhostTracker;
import de.eldin.skytrack.util.FormatUtil;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** The forge tab of the settings: filters and a table of flips. */
final class ForgePanel {
    interface Host {
        String search();
        boolean searching();
        void startSearch();
        void scrollToTop();
        void number(String title, String subtitle, String initial, Consumer<Double> onSave);
    }

    private static final int GREEN = 0xFF3DDC97, GREEN_BG = 0x2A34D399;
    private static final float SMALL = 7.2f, TEXT = 7.9f, LINE = 8.6f;

    private final GhostTracker tracker;
    private final SkyTrackConfig config;
    private final Host host;

    private List<ForgeBook.Flip> flips = List.of();
    private String flipsFor = "";
    private long flipsMs;
    private final Map<String, List<String>> wrapped = new HashMap<>();
    private int wrappedWidth;

    ForgePanel(GhostTracker tracker, Host host) {
        this.tracker = tracker;
        this.config = tracker.getConfig();
        this.host = host;
    }

    /** Returns the lower end of the content. Rows outside top..bottom are not drawn. */
    int draw(Canvas g, List<SkyTrackConfigScreen.Zone> zones, int mx, int my, int x, int y, int w, int top, int bottom) {
        SkyblockPriceService prices = tracker.getPrices();
        prices.wantAuctions();
        double speed = tracker.getForgeSpeed();
        update(prices, speed);

        if (tracker.getForgeShopping().recipe() != null) return shopping(g, zones, prices, speed, mx, my, x, y, w);
        y = info(g, prices, speed, x, y, w);
        y = controls(g, zones, mx, my, x, y, w);
        y = chips(g, zones, mx, my, x, y, w);
        return table(g, zones, mx, my, prices, x, y, w, top, bottom);
    }

    private void update(SkyblockPriceService prices, double speed) {
        String key = config.forgeHidden + "|" + config.forgeSort + "|" + config.forgeMaxCost + "|" + config.forgeOrders + "|"
                + config.forgeVisitMinutes + "|" + config.quickForgePercent + "|" + host.search() + "|"
                + prices.getLastBazaarUpdateMs() + "|" + prices.getLastAuctionUpdateMs();
        long now = System.currentTimeMillis();
        if (key.equals(flipsFor) && now - flipsMs < 5000L) return;
        flips = ForgeBook.flips(prices, config, speed, host.search());
        flipsFor = key;
        flipsMs = now;
    }

    // === Above the table ===

    private int info(Canvas g, SkyblockPriceService prices, double speed, int x, int y, int w) {
        RenderUtil.drawCard(g, x, y, w, 38, 6, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        String title, detail;
        if (config.kineticSeconds <= 0.0) {
            title = "Gemstone Gauntlet not seen yet";
            detail = "Put it in your inventory once. Kinetic makes the forge faster with every kill.";
        } else {
            boolean measured = tracker.getForgeSlots().measured() > 0.0;
            title = String.format(Locale.US, "Your forge runs %.1fx as fast while you farm", speed);
            detail = measured ? "Measured from your own forge timers."
                    : String.format(Locale.US, "Estimate: Kinetic %.1fs per kill at %s kills/h.", config.kineticSeconds,
                    FormatUtil.integer(Math.round(tracker.getForgeKillsPerHour())));
        }
        g.text(title, x + 12, y + 15.5f, 9.4f, Painter.SEMIBOLD, RenderUtil.COL_TEXT);
        g.text(detail, x + 12, y + 28, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_MUTED);

        ForgeSlots slots = tracker.getForgeSlots();
        if (slots.seen() && slots.total() > 0) {
            String state = slots.busy() + " / " + slots.total() + " slots busy";
            String next = slots.ready() > 0 ? slots.ready() + " ready to collect"
                    : slots.busy() > 0 ? "Next in " + FormatUtil.durationShort(slots.nextReadyMs(), 60_000L) : "Nothing is running";
            boolean good = slots.ready() == 0 && slots.busy() == slots.total();
            g.textRight(state, x + w - 12, y + 15.5f, 9, Painter.SEMIBOLD, good ? GREEN : RenderUtil.COL_AMBER);
            g.textRight(next, x + w - 12, y + 28, SMALL, Painter.MEDIUM, slots.ready() > 0 ? GREEN : RenderUtil.COL_TEXT_MUTED);
        }
        return y + 43;
    }

    private int controls(Canvas g, List<SkyTrackConfigScreen.Zone> zones, int mx, int my, int x, int y, int w) {
        // Search
        int searchW = Math.min(150, w * 23 / 100);
        boolean hovered = RenderUtil.inside(mx, my, x, y, searchW, 20);
        g.round(x, y, searchW, 20, 7, 0xFF101517);
        g.outline(x, y, searchW, 20, 7, host.searching() ? RenderUtil.COL_ACCENT : hovered ? RenderUtil.COL_TEXT_DIM : RenderUtil.COL_BORDER);
        g.arc(x + 11, y + 9.2f, 3, 1.1f, 1f, RenderUtil.COL_TEXT_DIM);
        g.fill(x + 13.4f, y + 11.6f, x + 15.4f, y + 13.2f, RenderUtil.COL_TEXT_DIM);
        String text = host.search();
        boolean caret = host.searching() && System.currentTimeMillis() / 500 % 2 == 0;
        if (text.isEmpty() && !host.searching()) g.text("Search items...", x + 21, y + 13, TEXT, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        else g.text(RenderUtil.trim(text, searchW - 30, TEXT, Painter.MEDIUM) + (caret ? "|" : ""), x + 21, y + 13, TEXT, Painter.MEDIUM, RenderUtil.COL_TEXT);
        zones.add(new SkyTrackConfigScreen.Zone(x, y, searchW, 20, host::startSearch));

        // Values, right of the search and in the next line if there is no room
        float cx = x + searchW + 6;
        int line = y;
        String[] labels = {
                "Sort: " + config.forgeSort.label,
                config.forgeOrders ? "Prices: Orders" : "Prices: Instant",
                "Visit: " + minutes(config.forgeVisitMinutes),
                "Max Cost: " + (config.forgeMaxCost > 0.0 ? FormatUtil.compact(config.forgeMaxCost) : "Off"),
                String.format(Locale.US, "Quick Forge: %s%%", FormatUtil.compact(config.quickForgePercent))
        };
        Runnable[] actions = {
                () -> set(() -> config.forgeSort = ForgeBook.Sort.values()[(config.forgeSort.ordinal() + 1) % ForgeBook.Sort.values().length]),
                () -> set(() -> config.forgeOrders = !config.forgeOrders),
                () -> host.number("Forge Visits", "Minutes between two visits (5 - 1440)", Integer.toString(config.forgeVisitMinutes),
                        v -> set(() -> config.forgeVisitMinutes = (int) Math.max(5, Math.min(1440, v)))),
                () -> host.number("Max Cost", "Million coins per item, 0 = no limit", FormatUtil.compact(config.forgeMaxCost / 1e6),
                        v -> set(() -> config.forgeMaxCost = Math.max(0.0, v) * 1e6)),
                () -> host.number("Quick Forge", "Percent from your HotM perk (0 - 30)", FormatUtil.compact(config.quickForgePercent),
                        v -> set(() -> config.quickForgePercent = Math.max(0.0, Math.min(30.0, v))))
        };
        for (int i = 0; i < labels.length; i++) {
            float bw = Painter.width(labels[i], SMALL, Painter.SEMIBOLD) + 12;
            if (cx + bw > x + w) {
                cx = x;
                line += 24;
            }
            boolean hov = RenderUtil.inside(mx, my, cx, line, bw, 20);
            g.round(cx, line, bw, 20, 7, hov ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL);
            g.text(labels[i], cx + 6, line + 12.6f, SMALL, Painter.SEMIBOLD, i == 0 ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_TEXT_SOFT);
            zones.add(new SkyTrackConfigScreen.Zone((int) cx, line, (int) Math.ceil(bw), 20, actions[i]));
            cx += bw + 4;
        }
        return line + 25;
    }

    private static String minutes(int m) {
        return FormatUtil.durationShort(m * 60_000L, 60_000L);
    }

    private void set(Runnable change) {
        change.run();
        config.save();
    }

    /** One pill per group; a grey one is hidden. */
    private int chips(Canvas g, List<SkyTrackConfigScreen.Zone> zones, int mx, int my, int x, int y, int w) {
        float cx = x;
        for (ForgeCategory cat : ForgeCategory.values()) {
            boolean on = !config.forgeHidden.contains(cat);
            float bw = Painter.width(cat.label, SMALL, Painter.SEMIBOLD) + 18;
            if (cx + bw > x + w) {
                cx = x;
                y += 19;
            }
            boolean hov = RenderUtil.inside(mx, my, cx, y, bw, 16);
            g.round(cx, y, bw, 16, 8, on ? (hov ? 0x50FF7D3C : RenderUtil.COL_ACCENT_BG) : (hov ? RenderUtil.COL_CONTROL : 0xFF171E20));
            g.outline(cx, y, bw, 16, 8, on ? 0x90FF7D3C : RenderUtil.COL_BORDER);
            g.round(cx + 5, y + 5.7f, 4.6f, 4.6f, 2.3f, on ? RenderUtil.COL_ACCENT : 0xFF465357);
            g.text(cat.label, cx + 12.5f, y + 10.8f, SMALL, Painter.SEMIBOLD, on ? RenderUtil.COL_TEXT : RenderUtil.COL_TEXT_DIM);
            zones.add(new SkyTrackConfigScreen.Zone((int) cx, y, (int) Math.ceil(bw), 16, () -> set(() -> {
                if (!config.forgeHidden.remove(cat)) config.forgeHidden.add(cat);
            })));
            cx += bw + 3;
        }
        return y + 22;
    }

    // === Table ===

    private int table(Canvas g, List<SkyTrackConfigScreen.Zone> zones, int mx, int my, SkyblockPriceService prices, int x, int y, int w, int top, int bottom) {
        // Right edges of the number columns
        float hour = x + w - 10, profit = hour - w * 0.11f, time = profit - w * 0.125f, sells = time - w * 0.095f, cost = sells - w * 0.105f;
        float mats = x + w * 0.24f, matsW = cost - w * 0.08f - mats;
        if (wrappedWidth != (int) matsW) {
            wrapped.clear();
            wrappedWidth = (int) matsW;
        }

        g.round(x, y, w, 17, 6, RenderUtil.COL_CARD_ALT);
        float base = y + 11.2f;
        g.text("FORGE", x + 10, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.text("MATERIALS", mats, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.textRight("COST", cost, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.textRight("SELLS", sells, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.textRight("TIME", time, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.textRight("PROFIT", profit, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        g.textRight("PER HOUR", hour, base, 6.4f, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        y += 19;

        if (flips.isEmpty()) {
            String why = prices.getLastBazaarUpdateMs() == 0L || prices.getLastAuctionUpdateMs() == 0L ? "Loading prices..."
                    : host.search().isBlank() ? "Nothing earns coins with these filters right now." : "No profitable item found for this search.";
            g.textCenter(why, x + w / 2f, y + 20, 8.8f, Painter.MEDIUM, RenderUtil.COL_TEXT_MUTED);
            return y + 36;
        }
        for (ForgeBook.Flip flip : flips) {
            List<String> lines = wrapped.computeIfAbsent(flip.recipe().id(), k -> wrap(flip, matsW));
            int h = Math.max(30, Math.round(lines.size() * LINE) + 11);
            if (y + h >= top && y <= bottom) {
                if (RenderUtil.inside(mx, my, x, y, w, h)) g.round(x + 2, y + 1, w - 4, h - 1, 6, 0x1CFF7D3C);
                row(g, flip, lines, x, y, w, h, mats, cost, sells, time, profit, hour);
                zones.add(new SkyTrackConfigScreen.Zone(x, y, w, h, () -> {
                    tracker.getForgeShopping().open(flip.recipe());
                    host.scrollToTop();
                }));
            }
            y += h + 1;
        }
        g.text("Profit / hr is per forge slot. AH prices: eliteskyblock.com, after auction fees. Items marked AH can take a while to sell.",
                x + 4, y + 11, 6.8f, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        return y + 18;
    }

    private void row(Canvas g, ForgeBook.Flip f, List<String> lines, int x, int y, int w, int h,
                     float mats, float cost, float sells, float time, float profit, float hour) {
        g.fill(x + 4, y + h, x + w - 4, y + h + 0.6f, RenderUtil.COL_DIVIDER);
        float mid = y + h / 2f, base = mid + 2.8f;

        g.item(f.recipe().category().icon(), x + 7, mid - 7, 0.85f);
        float nameX = x + 25, nameW = mats - nameX - 6;
        List<String> name = split(shortName(f.recipe().name()), nameW, TEXT, Painter.SEMIBOLD, 2);
        String note = f.missing() != null ? "+ " + f.missing() : (f.bazaar() ? "Bazaar" : "AH") + (f.recipe().hotm() > 0 ? " • HotM " + f.recipe().hotm() : "");
        float ty = mid - (name.size() * LINE + 7.6f) / 2 + 6.4f;
        for (String line : name) {
            g.text(line, nameX, ty, TEXT, Painter.SEMIBOLD, RenderUtil.COL_TEXT);
            ty += LINE;
        }
        g.text(RenderUtil.trim(note, nameW, 6.4f, Painter.MEDIUM), nameX, ty - 0.4f, 6.4f, Painter.MEDIUM,
                f.missing() != null ? RenderUtil.COL_AMBER : RenderUtil.COL_TEXT_DIM);

        ty = mid - lines.size() * LINE / 2 + 6.2f;
        for (String line : lines) {
            g.text(line, mats, ty, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_MUTED);
            ty += LINE;
        }

        g.textRight(FormatUtil.compact(f.cost()), cost, base, TEXT, Painter.MEDIUM, RenderUtil.COL_TEXT_SOFT);
        g.textRight(FormatUtil.compact(f.sells()), sells, base, TEXT, Painter.MEDIUM, RenderUtil.COL_TEXT_SOFT);

        String real = FormatUtil.durationShort(Math.max(1000L, Math.round(f.seconds() * 1000.0)), 60_000L);
        String normal = FormatUtil.durationShort(f.recipe().seconds() * 1000L, 60_000L);
        if (real.equals(normal)) {
            g.textRight(real, time, base, TEXT, Painter.MEDIUM, RenderUtil.COL_TEXT_SOFT);
        } else {
            g.textRight(real, time, mid - 1, TEXT, Painter.SEMIBOLD, RenderUtil.COL_TEXT);
            g.textRight("of " + normal, time, mid + 8, 6.4f, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        }

        String plus = "+" + FormatUtil.compact(f.profit());
        float pw = Painter.width(plus, TEXT, Painter.SEMIBOLD) + 8;
        g.round(profit - pw + 4, mid - 10.5f, pw, 12, 4, GREEN_BG);
        g.textRight(plus, profit, mid - 1.7f, TEXT, Painter.SEMIBOLD, GREEN);
        g.textRight(FormatUtil.percent1(f.margin()), profit, mid + 9.5f, 6.4f, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        g.textRight(FormatUtil.compact(f.perHour()), hour, base, TEXT, Painter.SEMIBOLD, GREEN);
    }

    // === Shopping list ===

    private int shopping(Canvas g, List<SkyTrackConfigScreen.Zone> zones, SkyblockPriceService prices, double speed,
                         int mx, int my, int x, int y, int w) {
        ForgeShopping shop = tracker.getForgeShopping();
        ForgeBook.Recipe r = shop.recipe();
        int slots = config.forgeSlots;
        ForgeBook.Flip flip = ForgeBook.value(r, prices, config, speed);

        // Back
        boolean hov = RenderUtil.inside(mx, my, x, y, 74, 18);
        g.round(x, y, 74, 18, 9, hov ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL);
        g.textCenter("< All flips", x + 37, y + 12, TEXT, Painter.SEMIBOLD, RenderUtil.COL_TEXT_SOFT);
        zones.add(new SkyTrackConfigScreen.Zone(x, y, 74, 18, () -> {
            shop.close();
            host.scrollToTop();
        }));
        y += 24;

        // Item, slots and result
        RenderUtil.drawCard(g, x, y, w, 74, 8, RenderUtil.COL_CARD, RenderUtil.COL_BORDER);
        g.item(r.category().icon(), x + 12, y + 9, 1.2f);
        g.text(RenderUtil.trim(shortName(r.name()), w - 170, 12, Painter.BOLD), x + 38, y + 18, 12, Painter.BOLD, RenderUtil.COL_TEXT);
        String time = FormatUtil.durationShort(r.seconds() * 1000L, 60_000L);
        if (flip != null && !FormatUtil.durationShort(Math.max(1000L, Math.round(flip.seconds() * 1000.0)), 60_000L).equals(time)) {
            time = FormatUtil.durationShort(Math.max(1000L, Math.round(flip.seconds() * 1000.0)), 60_000L) + " while farming, normally " + time;
        }
        g.text(time, x + 38, y + 29, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_MUTED);
        if (flip != null) {
            boolean gain = flip.profit() >= 0.0;
            g.textRight((gain ? "+" : "") + FormatUtil.compact(flip.profit() * slots), x + w - 14, y + 19, 13, Painter.BOLD, gain ? GREEN : RenderUtil.COL_RED);
            g.textRight("profit for " + slots + (slots == 1 ? " slot" : " slots"), x + w - 14, y + 29, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_MUTED);
        }
        g.fill(x + 12, y + 38, x + w - 12, y + 38.6f, RenderUtil.COL_DIVIDER);
        g.text("FORGE SLOTS", x + 14, y + 58.5f, 7, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        int px = x + 76;
        for (int i = 1; i <= ForgeShopping.MAX_SLOTS; i++, px += 27) {
            int n = i;
            boolean on = i == slots, over = RenderUtil.inside(mx, my, px, y + 45, 23, 21);
            g.round(px, y + 45, 23, 21, 7, on ? RenderUtil.COL_ACCENT : over ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL);
            g.textCenter(Integer.toString(i), px + 11.5f, y + 59, 9.4f, Painter.BOLD, on ? 0xFF14191B : RenderUtil.COL_TEXT);
            zones.add(new SkyTrackConfigScreen.Zone(px, y + 45, 23, 21, () -> set(() -> config.forgeSlots = n)));
        }
        if (flip != null) {
            g.textRight("Cost " + FormatUtil.compact(flip.cost() * slots) + "   Sells " + FormatUtil.compact(flip.sells() * slots),
                    x + w - 14, y + 58.5f, TEXT, Painter.SEMIBOLD, RenderUtil.COL_TEXT_SOFT);
        }
        y += 82;

        g.text("SHOPPING LIST", x + 4, y + 7, 7, Painter.LABEL, RenderUtil.COL_TEXT_MUTED);
        y += 13;
        for (ForgeBook.Input in : r.inputs()) {
            material(g, zones, prices, shop, in, slots, mx, my, x, y, w);
            y += 37;
        }
        g.text("Click an item: the amount is copied and the Bazaar opens. Close it and you are back here.",
                x + 4, y + 9, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        g.text("Purchases are ticked off by themselves. Click the circle for items you already have.",
                x + 4, y + 19, SMALL, Painter.MEDIUM, RenderUtil.COL_TEXT_DIM);
        return y + 26;
    }

    private void material(Canvas g, List<SkyTrackConfigScreen.Zone> zones, SkyblockPriceService prices, ForgeShopping shop,
                          ForgeBook.Input in, int slots, int mx, int my, int x, int y, int w) {
        boolean coins = in.id().equals("SKYBLOCK_COIN"), bazaar = prices.isOnBazaar(in.id());
        double price = coins ? 1.0 : prices.buyPrice(in.id(), config.forgeOrders);
        boolean buyable = !coins && price > 0.0;
        int total = in.count() * slots, missing = shop.missing(in, slots);
        boolean done = missing == 0, hov = !coins && RenderUtil.inside(mx, my, x + 28, y, w - 28, 33);

        g.round(x, y, w, 33, 8, hov ? 0xFF232D30 : RenderUtil.COL_CARD);
        g.outline(x, y, w, 33, 8, done ? 0x803DDC97 : hov ? RenderUtil.COL_ACCENT : RenderUtil.COL_BORDER);

        // Circle: share already bought
        float cx = x + 17, cy = y + 16.5f;
        g.arc(cx, cy, 7.5f, 1.7f, 1f, 0xFF36444A);
        if (done) {
            g.round(cx - 8.3f, cy - 8.3f, 16.6f, 16.6f, 8.3f, GREEN);
            g.check(cx - 5, cy - 5, 10, 0xFF10201A);
        } else if (missing < total) {
            g.arc(cx, cy, 7.5f, 1.7f, 1f - missing / (float) total, GREEN);
        }
        zones.add(new SkyTrackConfigScreen.Zone(x, y, 28, 33, () -> shop.toggle(in, slots)));

        g.text(RenderUtil.trim(coins ? "Coins" : shortName(in.name()), w * 0.42f, 9.4f, Painter.SEMIBOLD), x + 34, y + 14.5f, 9.4f, Painter.SEMIBOLD,
                done ? RenderUtil.COL_TEXT_MUTED : RenderUtil.COL_TEXT);
        String detail = slots > 1 ? FormatUtil.integer(in.count()) + " x " + slots + " slots" : "1 slot";
        if (!coins) detail += buyable ? "  •  " + FormatUtil.compact(price) + " each" : "  •  Cannot be bought";
        g.text(detail, x + 34, y + 25, SMALL, Painter.MEDIUM, buyable || coins ? RenderUtil.COL_TEXT_MUTED : RenderUtil.COL_AMBER);

        String amount = coins ? FormatUtil.compact(total) : FormatUtil.integer(done ? total : missing);
        g.textRight(amount, x + w - 14, y + 16, 12.5f, Painter.BOLD, done ? GREEN : RenderUtil.COL_ACCENT_BRIGHT);
        String below = done ? "Done" : hov ? (buyable ? (bazaar ? "Copy & open Bazaar" : "Copy & open AH") : "Copy")
                : shop.copied().equals(in.id()) ? "Copied" : buyable ? FormatUtil.compact(price * missing) + " coins" : "";
        g.textRight(below, x + w - 14, y + 26, SMALL, Painter.SEMIBOLD, done ? GREEN : hov ? RenderUtil.COL_TEXT : RenderUtil.COL_TEXT_MUTED);
        if (!coins) {
            zones.add(new SkyTrackConfigScreen.Zone(x + 28, y, w - 28, 33,
                    () -> shop.shop(Minecraft.getInstance(), in, slots, bazaar, buyable)));
        }
    }

    private List<String> wrap(ForgeBook.Flip f, float width) {
        StringBuilder text = new StringBuilder();
        for (ForgeBook.Input in : f.recipe().inputs()) {
            if (!text.isEmpty()) text.append(" +\u00a0");
            if (in.id().equals("SKYBLOCK_COIN")) text.append(FormatUtil.compact(in.count())).append(" Coins");
            else text.append(FormatUtil.integer(in.count())).append("x\u00a0").append(shortName(in.name()));
        }
        return split(text.toString(), width, SMALL, Painter.MEDIUM, 5);
    }

    /** "Flawless Jade Gemstone" becomes "Flawless Jade Gem". */
    private static String shortName(String name) {
        return name.replaceFirst("^((?:Rough|Flawed|Fine|Flawless|Perfect) \\w+ Gem)stone$", "$1");
    }

    /** Breaks text at spaces into at most max lines. */
    private static List<String> split(String text, float width, float size, int weight, int max) {
        List<String> out = new ArrayList<>();
        String line = "";
        String[] words = text.split(" ");
        for (int i = 0; i < words.length; i++) {
            String longer = line.isEmpty() ? words[i] : line + " " + words[i];
            if (line.isEmpty() || Painter.width(longer, size, weight) <= width) {
                line = longer;
                continue;
            }
            if (out.size() == max - 1) {
                line = RenderUtil.trim(line + " " + String.join(" ", List.of(words).subList(i, words.length)), width, size, weight);
                break;
            }
            out.add(line);
            line = words[i];
        }
        out.add(RenderUtil.trim(line, width, size, weight));
        return out;
    }
}
