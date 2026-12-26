package de.eldin.skytrack.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.eldin.skytrack.config.PriceSource;
import de.eldin.skytrack.data.GhostDrop;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.DoubleSupplier;

/**
 * Lightweight, read-only public Hypixel API v2 pricing service for Ghost drops.
 * Fetches live Bazaar prices (Instant Sell & Sell Offer) and official NPC sell prices.
 */
public final class SkyblockPriceService {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final String BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar";
    private static final String ITEMS_URL = "https://api.hypixel.net/v2/resources/skyblock/items";

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "skytrack-price-poller");
        t.setDaemon(true);
        return t;
    });

    private final AtomicBoolean refreshingBazaar = new AtomicBoolean(false);
    private final AtomicBoolean refreshingItems = new AtomicBoolean(false);

    private volatile Map<String, BazaarPrice> bazaarPrices = new ConcurrentHashMap<>();
    private volatile Map<String, Double> npcPrices = new ConcurrentHashMap<>();
    private volatile long lastBazaarUpdateMs = 0L;
    private volatile long lastItemsUpdateMs = 0L;
    private volatile String statusText = "Initializing...";

    private volatile DoubleSupplier taxPercent = () -> 0.0;

    /** Bazaar prices are returned after this tax, as they arrive in the purse. */
    public void setTax(DoubleSupplier percent) {
        taxPercent = percent;
    }

    public record BazaarPrice(double instantSell, double sellOffer) {}

    public void start() {
        refreshAllAsync();
        // Refresh Bazaar every 60 seconds, Items/NPC every 6 hours
        scheduler.scheduleAtFixedRate(this::refreshBazaarAsync, 60, 60, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(this::refreshItemsAsync, 6, 6, TimeUnit.HOURS);
    }

    public void refreshAllAsync() {
        refreshBazaarAsync();
        refreshItemsAsync();
    }

    public void refreshBazaarAsync() {
        if (!refreshingBazaar.compareAndSet(false, true)) return;
        statusText = "Updating Bazaar...";
        HttpRequest req = HttpRequest.newBuilder(URI.create(BAZAAR_URL))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "SkyTrack-Fabric-26.3/1.0")
                .GET()
                .build();

        client.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(resp -> {
                    if (resp.statusCode() == 200) {
                        parseBazaar(resp.body());
                        lastBazaarUpdateMs = System.currentTimeMillis();
                        statusText = "Live";
                    } else if (resp.statusCode() == 429) {
                        statusText = "Rate limited (429)";
                    } else {
                        statusText = "HTTP " + resp.statusCode();
                    }
                })
                .exceptionally(err -> {
                    statusText = "Offline (fallback)";
                    LOGGER.debug("Bazaar fetch failed: {}", err.getMessage());
                    return null;
                })
                .whenComplete((v, t) -> refreshingBazaar.set(false));
    }

    public void refreshItemsAsync() {
        if (!refreshingItems.compareAndSet(false, true)) return;
        HttpRequest req = HttpRequest.newBuilder(URI.create(ITEMS_URL))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", "SkyTrack-Fabric-26.3/1.0")
                .GET()
                .build();

        client.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(resp -> {
                    if (resp.statusCode() == 200) {
                        parseItemsNpcPrices(resp.body());
                        lastItemsUpdateMs = System.currentTimeMillis();
                    }
                })
                .exceptionally(err -> {
                    LOGGER.debug("Items NPC fetch failed: {}", err.getMessage());
                    return null;
                })
                .whenComplete((v, t) -> refreshingItems.set(false));
    }

    private void parseBazaar(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!root.has("products") || !root.get("products").isJsonObject()) return;
        JsonObject products = root.getAsJsonObject("products");
        Map<String, BazaarPrice> updated = new ConcurrentHashMap<>();

        for (GhostDrop drop : GhostDrop.values()) {
            if (drop.bazaarId == null || !products.has(drop.bazaarId)) continue;
            JsonObject prod = products.getAsJsonObject(drop.bazaarId);
            if (!prod.has("quick_status")) continue;
            JsonObject qs = prod.getAsJsonObject("quick_status");
            double sellPrice = qs.has("sellPrice") ? qs.get("sellPrice").getAsDouble() : 0.0; // instant sell
            double buyPrice = qs.has("buyPrice") ? qs.get("buyPrice").getAsDouble() : 0.0;   // sell offer top

            // Prefer top summary order book prices when available for better precision
            if (prod.has("sell_summary") && prod.getAsJsonArray("sell_summary").size() > 0) {
                JsonObject top = prod.getAsJsonArray("sell_summary").get(0).getAsJsonObject();
                if (top.has("pricePerUnit")) sellPrice = top.get("pricePerUnit").getAsDouble();
            }
            if (prod.has("buy_summary") && prod.getAsJsonArray("buy_summary").size() > 0) {
                JsonObject top = prod.getAsJsonArray("buy_summary").get(0).getAsJsonObject();
                if (top.has("pricePerUnit")) buyPrice = top.get("pricePerUnit").getAsDouble();
            }
            updated.put(drop.bazaarId, new BazaarPrice(sellPrice, Math.max(buyPrice, sellPrice)));
        }
        this.bazaarPrices = updated;
    }

    private void parseItemsNpcPrices(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (!root.has("items") || !root.get("items").isJsonArray()) return;
        JsonArray items = root.getAsJsonArray("items");
        Map<String, Double> updated = new ConcurrentHashMap<>();

        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            if (!obj.has("id") || !obj.has("npc_sell_price")) continue;
            String id = obj.get("id").getAsString();
            if (GhostDrop.fromSkyblockId(id) != null) {
                updated.put(id, obj.get("npc_sell_price").getAsDouble());
            }
        }
        this.npcPrices = updated;
    }

    public double unitPrice(GhostDrop drop, PriceSource source) {
        if (drop == null) return 0.0;
        if (drop.isCoins) return 1.0;

        double npc = npcPrices.getOrDefault(drop.skyblockId, drop.defaultNpcPrice);
        if (source == PriceSource.NPC || drop.bazaarId == null) {
            return npc;
        }
        BazaarPrice bz = bazaarPrices.get(drop.bazaarId);
        if (bz == null) {
            return npc;
        }
        double chosen = (source == PriceSource.SELL_OFFER) ? bz.sellOffer() : bz.instantSell();
        return chosen > 0.0 ? chosen * (1.0 - taxPercent.getAsDouble() / 100.0) : npc;
    }

    public double totalValue(Map<String, Double> drops, PriceSource source) {
        if (drops == null || drops.isEmpty()) return 0.0;
        double sum = 0.0;
        for (Map.Entry<String, Double> e : drops.entrySet()) {
            GhostDrop drop = GhostDrop.fromSkyblockId(e.getKey());
            if (drop != null && e.getValue() != null && e.getValue() > 0.0) {
                sum += e.getValue() * unitPrice(drop, source);
            }
        }
        return sum;
    }

    public Map<GhostDrop, Double> valuedDrops(Map<String, Double> drops, PriceSource source) {
        EnumMap<GhostDrop, Double> out = new EnumMap<>(GhostDrop.class);
        if (drops == null) return out;
        for (Map.Entry<String, Double> e : drops.entrySet()) {
            GhostDrop drop = GhostDrop.fromSkyblockId(e.getKey());
            if (drop != null && e.getValue() != null && e.getValue() > 0.0) {
                out.put(drop, e.getValue() * unitPrice(drop, source));
            }
        }
        return out;
    }

    public long getLastBazaarUpdateMs() {
        return lastBazaarUpdateMs;
    }

    public long getLastItemsUpdateMs() {
        return lastItemsUpdateMs;
    }

    public String getStatusText() {
        return statusText;
    }

    public boolean isRefreshing() {
        return refreshingBazaar.get();
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }
}
