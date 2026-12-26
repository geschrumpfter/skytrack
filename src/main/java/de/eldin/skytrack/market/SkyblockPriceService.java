package de.eldin.skytrack.market;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import de.eldin.skytrack.config.PriceSource;
import de.eldin.skytrack.data.GhostDrop;
import de.eldin.skytrack.data.SkyblockData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;
import java.util.zip.GZIPInputStream;

/**
 * Prices of all items: Bazaar and NPC from the public Hypixel API, auction house from EliteSkyblock.
 * Everything is downloaded and read on one background thread; the game thread only looks up results.
 */
public final class SkyblockPriceService {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final String BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar";
    private static final String ITEMS_URL = "https://api.hypixel.net/v2/resources/skyblock/items";
    private static final String AUCTIONS_URL = "https://api.eliteskyblock.com/resources/auctions/neu?mode=smooth";
    public static final int BAZAAR_SECONDS = 30;
    /** The auction prices themselves are not renewed more often. */
    private static final int AUCTIONS_SECONDS = 120;
    private static final long AUCTIONS_WANTED_MS = 5 * 60_000L;

    /** instantSell: what buyers pay right now; sellOffer: what sellers ask right now. */
    public record BazaarPrice(double instantSell, double sellOffer) {}

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "skytrack-prices");
        t.setDaemon(true);
        return t;
    });

    private volatile Map<String, BazaarPrice> bazaar = Map.of();
    private volatile Map<String, Double> auctions = Map.of();
    private volatile Map<String, Double> npc = Map.of();
    private volatile long bazaarMs, auctionsMs, itemsMs, auctionsWantedMs;
    private volatile String statusText = "Loading...";
    private volatile DoubleSupplier taxPercent = () -> 0.0;

    public void setTax(DoubleSupplier percent) {
        taxPercent = percent;
    }

    public void start() {
        worker.scheduleAtFixedRate(this::loadBazaar, 0, BAZAAR_SECONDS, TimeUnit.SECONDS);
        worker.scheduleAtFixedRate(() -> {
            if (System.currentTimeMillis() - auctionsWantedMs < AUCTIONS_WANTED_MS) loadAuctions();
        }, 5, AUCTIONS_SECONDS, TimeUnit.SECONDS);
        worker.scheduleAtFixedRate(this::loadItems, 1, 6 * 3600, TimeUnit.SECONDS);
    }

    public void refreshAllAsync() {
        worker.execute(this::loadBazaar);
        worker.execute(this::loadAuctions);
    }

    public void shutdown() {
        worker.shutdownNow();
    }

    // === Loading ===

    private Reader open(String url) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "SkyTrack (github.com/geschrumpfter/skytrack)")
                .header("Accept-Encoding", "gzip")
                .build(), HttpResponse.BodyHandlers.ofInputStream());
        InputStream body = response.body();
        if (response.statusCode() != 200) {
            body.close();
            throw new IOException("HTTP " + response.statusCode());
        }
        boolean zipped = response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip");
        return new InputStreamReader(zipped ? new GZIPInputStream(body) : body, StandardCharsets.UTF_8);
    }

    private void loadBazaar() {
        try (Reader in = open(BAZAAR_URL)) {
            Map<String, BazaarPrice> loaded = readBazaar(in);
            if (loaded.isEmpty()) throw new IOException("empty answer");
            bazaar = loaded;
            bazaarMs = System.currentTimeMillis();
            statusText = "Live";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            statusText = bazaarMs == 0L ? "Offline (fallback prices)" : "Retrying (" + e.getMessage() + ")";
            LOGGER.debug("SkyTrack Bazaar prices failed: {}", e.toString());
        }
    }

    private void loadAuctions() {
        try (Reader in = open(AUCTIONS_URL)) {
            Map<String, Double> loaded = readAuctions(in);
            if (loaded.isEmpty()) throw new IOException("empty answer");
            auctions = loaded;
            auctionsMs = System.currentTimeMillis();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.debug("SkyTrack auction prices failed: {}", e.toString());
        }
    }

    private void loadItems() {
        try (Reader in = open(ITEMS_URL)) {
            Map<String, Double> loaded = new HashMap<>();
            for (JsonElement el : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("items")) {
                JsonObject item = el.getAsJsonObject();
                if (item.has("id") && item.has("npc_sell_price")) {
                    loaded.put(item.get("id").getAsString(), item.get("npc_sell_price").getAsDouble());
                }
            }
            npc = loaded;
            itemsMs = System.currentTimeMillis();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.debug("SkyTrack NPC prices failed: {}", e.toString());
        }
    }

    /** Reads the best order of each product and skips the rest of the 3.6 MB answer. */
    static Map<String, BazaarPrice> readBazaar(Reader reader) throws IOException {
        Map<String, BazaarPrice> out = new HashMap<>();
        JsonReader in = new JsonReader(reader);
        in.beginObject();
        while (in.hasNext()) {
            if (!in.nextName().equals("products")) {
                in.skipValue();
                continue;
            }
            in.beginObject();
            while (in.hasNext()) {
                String id = in.nextName();
                double sell = 0.0, buy = 0.0;
                in.beginObject();
                while (in.hasNext()) {
                    switch (in.nextName()) {
                        case "sell_summary" -> sell = firstPrice(in);
                        case "buy_summary" -> buy = firstPrice(in);
                        default -> in.skipValue();
                    }
                }
                in.endObject();
                if (sell > 0.0 || buy > 0.0) out.put(id, new BazaarPrice(sell, buy));
            }
            in.endObject();
        }
        in.endObject();
        return out;
    }

    private static double firstPrice(JsonReader in) throws IOException {
        double price = 0.0;
        boolean first = true;
        in.beginArray();
        while (in.hasNext()) {
            if (!first) {
                in.skipValue();
                continue;
            }
            first = false;
            in.beginObject();
            while (in.hasNext()) {
                if (in.nextName().equals("pricePerUnit")) price = in.nextDouble();
                else in.skipValue();
            }
            in.endObject();
        }
        in.endArray();
        return price;
    }

    static Map<String, Double> readAuctions(Reader reader) throws IOException {
        Map<String, Double> out = new HashMap<>();
        JsonReader in = new JsonReader(reader);
        in.beginObject();
        while (in.hasNext()) {
            String id = in.nextName();
            if (in.peek() == JsonToken.NUMBER) out.put(id, in.nextDouble());
            else in.skipValue();
        }
        in.endObject();
        return out;
    }

    // === Ghost drops ===

    public double unitPrice(GhostDrop drop, PriceSource source) {
        if (drop == null) return 0.0;
        if (drop.isCoins) return 1.0;
        double npcPrice = npc.getOrDefault(drop.skyblockId, drop.defaultNpcPrice);
        if (source == PriceSource.NPC || drop.bazaarId == null) return npcPrice;
        BazaarPrice bz = bazaar.get(drop.bazaarId);
        if (bz == null) return npcPrice;
        double chosen = source == PriceSource.SELL_OFFER ? Math.max(bz.sellOffer(), bz.instantSell()) : bz.instantSell();
        return chosen > 0.0 ? afterTax(chosen) : npcPrice;
    }

    private double afterTax(double price) {
        return price * (1.0 - taxPercent.getAsDouble() / 100.0);
    }

    // === Any item ===

    public boolean isOnBazaar(String id) {
        return bazaar.containsKey(id);
    }

    /** What one item costs; patient = with a buy order. 0 if it cannot be bought. */
    public double buyPrice(String id, boolean patient) {
        BazaarPrice bz = bazaar.get(id);
        if (bz != null) {
            double price = patient ? bz.instantSell() : bz.sellOffer();
            return price > 0.0 ? price : Math.max(bz.instantSell(), bz.sellOffer());
        }
        return auctions.getOrDefault(id, 0.0);
    }

    /** What one item brings after tax and fees; patient = with a sell offer. 0 if it cannot be sold. */
    public double sellPrice(String id, boolean patient) {
        BazaarPrice bz = bazaar.get(id);
        if (bz != null) return afterTax(patient ? Math.max(bz.sellOffer(), bz.instantSell()) : bz.instantSell());
        return afterAuctionFees(auctions.getOrDefault(id, 0.0));
    }

    /** Listing fee of a BIN auction (1%, from 10M 2%, from 100M 2.5%) and 1% when claiming from 1M. */
    static double afterAuctionFees(double price) {
        double listing = price >= 100_000_000.0 ? 0.025 : price >= 10_000_000.0 ? 0.02 : 0.01;
        double claim = price >= 1_000_000.0 ? 0.01 : 0.0;
        return price * (1.0 - listing - claim);
    }

    /**
     * Coins that one XP adds to the value of a pet: the price step to its next traded level (100 or
     * 200), divided by the XP in between. 0 if unknown.
     */
    public double petCoinsPerXp(String petId, SkyblockData.PetRarity rarity, boolean above100) {
        wantAuctions();
        String key = petId + ";" + rarity.ordinal();
        double low = auctions.getOrDefault(above100 ? key + "+100" : key, 0.0);
        double high = auctions.getOrDefault(above100 ? key + "+200" : key + "+100", 0.0);
        double xp = above100 ? 100.0 * SkyblockData.PET_POST_100_XP_PER_LEVEL : SkyblockData.petCumulativeXp(rarity, 100);
        if (low <= 0.0 || high <= low || xp <= 0.0) return 0.0;
        return (afterAuctionFees(high) - afterAuctionFees(low)) / xp;
    }

    /** Auction prices are only downloaded while something on screen needs them. */
    public void wantAuctions() {
        long now = System.currentTimeMillis();
        boolean first = now - auctionsWantedMs > AUCTIONS_WANTED_MS && now - auctionsMs > AUCTIONS_SECONDS * 1000L;
        auctionsWantedMs = now;
        if (first && !worker.isShutdown()) worker.execute(this::loadAuctions);
    }

    public long getLastBazaarUpdateMs() {
        return bazaarMs;
    }

    public long getLastAuctionUpdateMs() {
        return auctionsMs;
    }

    public long getLastItemsUpdateMs() {
        return itemsMs;
    }

    public String getStatusText() {
        return statusText;
    }

    /** For tests. */
    void set(Map<String, BazaarPrice> bazaarPrices, Map<String, Double> auctionPrices) {
        bazaar = bazaarPrices;
        auctions = auctionPrices;
        bazaarMs = auctionsMs = auctionsWantedMs = System.currentTimeMillis();
        statusText = "Live";
    }
}
