package de.eldin.skytrack.tracker;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/skytrack_debug.log: what the tracker actually receives. New file on every game start. */
final class DebugLog {
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("skytrack_debug.log");
    private static long written = -1L;
    private static String lastBar = "";
    private static Writer out;
    private static long lastFlushMs = 0L;

    static void log(String kind, String text) {
        if (written > 3_000_000L) return;
        if (kind.equals("BAR")) {
            if (text.equals(lastBar)) return;
            lastBar = text;
        }
        String line = System.currentTimeMillis() + " " + kind + " " + text.replace("\n", " | ") + "\n";
        try {
            if (out == null) {
                // One buffered writer: opening the file for every message stalls the game
                out = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8);
                written = 0;
            }
            out.write(line);
            written += line.length();
            long now = System.currentTimeMillis();
            if (now - lastFlushMs > 2000L) {
                out.flush();
                lastFlushMs = now;
            }
        } catch (IOException ignored) {
            written = Long.MAX_VALUE;
        }
    }
}
