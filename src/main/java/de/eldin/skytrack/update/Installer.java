package de.eldin.skytrack.update;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

/** Runs in its own process after the game: waits for it to end, then puts the new jar in place. */
public final class Installer {
    public static void main(String[] args) throws Exception {
        Path download = Path.of(args[1]), jar = Path.of(args[2]);
        var game = ProcessHandle.of(Long.parseLong(args[0]));
        if (game.isPresent()) game.get().onExit().get(5, TimeUnit.MINUTES);

        Files.copy(jar, download.resolveSibling("previous.jar"), StandardCopyOption.REPLACE_EXISTING);
        // Complete copy first, so the mods folder never holds half a jar
        Path fresh = jar.resolveSibling(jar.getFileName() + ".new");
        Files.copy(download, fresh, StandardCopyOption.REPLACE_EXISTING);
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(fresh, jar, StandardCopyOption.REPLACE_EXISTING);
                System.out.println("Installed " + download.getFileName());
                return;
            } catch (java.io.IOException e) {
                if (attempt >= 20) {
                    Files.deleteIfExists(fresh);
                    throw e;
                }
                Thread.sleep(500);
            }
        }
    }
}
