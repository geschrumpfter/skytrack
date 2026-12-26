package de.eldin.skytrack.update;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import de.eldin.skytrack.config.SkyTrackConfig;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.zip.ZipFile;

/**
 * Looks for a newer SkyTrack in the GitHub repository when the game starts, downloads and checks it
 * in the background, and lets {@link Installer} replace the jar once the game has closed.
 */
public final class Updater {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final long MAX_SIZE = 20_000_000L;
    static String source = "https://raw.githubusercontent.com/geschrumpfter/skytrack/main/release/";

    private static volatile String readyVersion;
    private static volatile boolean announced;

    private Updater() {}

    public static String currentVersion() {
        return FabricLoader.getInstance().getModContainer("skytrack")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    public static void start(SkyTrackConfig config) {
        if (!config.autoUpdate) return;
        Thread thread = new Thread(() -> {
            try {
                check(config);
            } catch (Exception | LinkageError e) {
                LOGGER.warn("SkyTrack update check failed: {}", e.toString());
            }
        }, "skytrack-update");
        thread.setDaemon(true);
        thread.start();
    }

    /** The version waiting to be installed, once; null otherwise. */
    public static String pollNotice() {
        if (readyVersion == null || announced) return null;
        announced = true;
        return readyVersion;
    }

    static void check(SkyTrackConfig config) throws Exception {
        FabricLoader loader = FabricLoader.getInstance();
        Path jar = loader.getModContainer("skytrack").orElseThrow().getOrigin().getPaths().getFirst().toAbsolutePath();
        if (!Files.isRegularFile(jar) || !jar.toString().endsWith(".jar")) return;

        JsonObject latest = new Gson().fromJson(new String(get("latest.json"), StandardCharsets.UTF_8), JsonObject.class);
        String version = latest.get("version").getAsString(), sha256 = latest.get("sha256").getAsString();
        String minecraft = loader.getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        if (!version.matches("\\d+\\.\\d+\\.\\d+") || !isNewer(version, currentVersion())) return;
        if (!latest.get("minecraft").getAsString().equals(minecraft)) {
            LOGGER.info("SkyTrack {} is for another Minecraft version", version);
            return;
        }

        Path folder = loader.getConfigDir().toAbsolutePath().resolve("skytrack_update");
        Files.createDirectories(folder);
        Path download = folder.resolve("skytrack-" + version + ".jar");
        if (!Files.exists(download) || !sha256.equalsIgnoreCase(sha256(Files.readAllBytes(download)))) {
            byte[] bytes = get("skytrack-" + version + ".jar");
            if (!sha256.equalsIgnoreCase(sha256(bytes))) throw new IOException("checksum does not match");
            Files.write(download, bytes);
        }
        checkMod(download, version);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (config.autoUpdate) install(download, jar, folder);
        }, "skytrack-install"));
        readyVersion = version;
        LOGGER.info("SkyTrack {} is ready and will be installed when the game closes", version);
    }

    static boolean isNewer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("[^0-9]+");
        for (int i = 0; i < x.length; i++) {
            int left = Integer.parseInt(x[i]), right = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (left != right) return left > right;
        }
        return false;
    }

    private static void checkMod(Path file, String version) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            var entry = zip.getEntry("fabric.mod.json");
            if (entry == null) throw new IOException("not a mod");
            JsonObject mod = new Gson().fromJson(new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8), JsonObject.class);
            if (!mod.get("id").getAsString().equals("skytrack") || !mod.get("version").getAsString().equals(version)) {
                throw new IOException("not SkyTrack " + version);
            }
        }
    }

    /** Windows locks the jar while the game runs, so a small second process does the replacing. */
    private static void install(Path download, Path jar, Path folder) {
        try {
            boolean windows = File.separatorChar == '\\';
            Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
            new ProcessBuilder(java.toString(), "-Xmx64m", "-cp", download.toString(), Installer.class.getName(),
                    Long.toString(ProcessHandle.current().pid()), download.toString(), jar.toString())
                    .directory(folder.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(folder.resolve("install.log").toFile())
                    .start();
        } catch (IOException e) {
            LOGGER.warn("SkyTrack update could not be installed: {}", e.toString());
        }
    }

    private static byte[] get(String name) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            HttpResponse<byte[]> response = client.send(HttpRequest.newBuilder(URI.create(source + name))
                    .timeout(Duration.ofSeconds(60)).header("User-Agent", "SkyTrack").build(), HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw new IOException(name + ": HTTP " + response.statusCode());
            if (response.body().length > MAX_SIZE) throw new IOException(name + " is too large");
            return response.body();
        }
    }

    static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
