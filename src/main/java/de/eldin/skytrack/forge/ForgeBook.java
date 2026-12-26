package de.eldin.skytrack.forge;

import com.google.gson.Gson;
import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.market.SkyblockPriceService;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** All forge recipes and what they earn at the moment. */
public final class ForgeBook {
    public record Input(String id, String name, int count) {}

    public record Recipe(String id, String name, ForgeCategory category, int count, int seconds, int hotm, List<Input> inputs) {}

    /**
     * seconds: real time in the forge while farming; missing: an input that cannot be bought, or null.
     */
    public record Flip(Recipe recipe, double cost, double sells, double profit, double margin, double seconds,
                       double perHour, boolean bazaar, String missing) {}

    public enum Sort {
        PER_HOUR("Profit / hr"), PROFIT("Profit"), MARGIN("Margin");

        public final String label;

        Sort(String label) {
            this.label = label;
        }
    }

    private static List<Recipe> recipes;

    private ForgeBook() {}

    static synchronized List<Recipe> recipes() {
        if (recipes == null) {
            try (Reader in = new InputStreamReader(Objects.requireNonNull(
                    ForgeBook.class.getResourceAsStream("/assets/skytrack/forge.json")), StandardCharsets.UTF_8)) {
                recipes = List.of(new Gson().fromJson(in, Recipe[].class));
            } catch (Exception e) {
                LoggerFactory.getLogger("skytrack").error("SkyTrack forge recipes could not be read", e);
                recipes = List.of();
            }
        }
        return recipes;
    }

    /**
     * How many times faster the forge runs while ghosts are killed: Kinetic of the Gemstone Gauntlet takes
     * seconds off all timers per kill, but only once per second.
     */
    public static double kineticSpeed(double secondsPerKill, double killsPerHour) {
        if (secondsPerKill <= 0.0 || killsPerHour <= 0.0) return 1.0;
        double killsPerSecond = killsPerHour / 3600.0;
        // One second of cooldown, then the wait for the next kill
        double triggersPerSecond = 1.0 / (1.0 + 1.0 / killsPerSecond);
        return 1.0 + secondsPerKill * triggersPerSecond;
    }

    /** All recipes with known prices that pass the filters, best first. */
    public static List<Flip> flips(SkyblockPriceService prices, SkyTrackConfig config, double speed, String search) {
        String needle = search.trim().toLowerCase(Locale.ROOT);
        List<Flip> out = new ArrayList<>();
        for (Recipe r : recipes()) {
            if (config.forgeHidden.contains(r.category)) continue;
            if (!needle.isEmpty() && !matches(r, needle)) continue;
            Flip flip = value(r, prices, config, speed);
            if (flip == null || flip.profit <= 0.0) continue;
            if (config.forgeMaxCost > 0.0 && flip.cost > config.forgeMaxCost) continue;
            out.add(flip);
        }
        out.sort(Comparator.comparingDouble((Flip f) -> switch (config.forgeSort) {
            case PER_HOUR -> f.perHour;
            case PROFIT -> f.profit;
            case MARGIN -> f.margin;
        }).reversed());
        return out;
    }

    private static boolean matches(Recipe r, String needle) {
        if (r.name.toLowerCase(Locale.ROOT).contains(needle)) return true;
        for (Input in : r.inputs) if (in.name.toLowerCase(Locale.ROOT).contains(needle)) return true;
        return false;
    }

    public static Flip value(Recipe r, SkyblockPriceService prices, SkyTrackConfig config, double speed) {
        double sells = prices.sellPrice(r.id, config.forgeOrders) * r.count;
        if (sells <= 0.0) return null;
        double cost = 0.0;
        String missing = null;
        for (Input in : r.inputs) {
            if (in.id.equals("SKYBLOCK_COIN")) {
                cost += in.count;
            } else if (in.id.endsWith("_CRYSTAL") && in.name.endsWith(" Crystal") && prices.buyPrice(in.id, false) <= 0.0) {
                missing = in.name; // Crystal Hollows crystals can only be found
            } else {
                double price = prices.buyPrice(in.id, config.forgeOrders);
                if (price <= 0.0) return null;
                cost += price * in.count;
            }
        }
        double seconds = r.seconds * (1.0 - config.quickForgePercent / 100.0) / Math.max(1.0, speed);
        // A finished item earns nothing until it is collected
        double cycle = Math.max(seconds, config.forgeVisitMinutes * 60.0);
        double profit = sells - cost;
        return new Flip(r, cost, sells, profit, cost > 0.0 ? profit / cost * 100.0 : 0.0, seconds,
                profit / cycle * 3600.0, prices.isOnBazaar(r.id), missing);
    }
}
