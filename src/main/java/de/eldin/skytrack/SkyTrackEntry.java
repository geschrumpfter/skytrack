package de.eldin.skytrack;

import de.eldin.skytrack.config.SkyTrackConfig;
import de.eldin.skytrack.update.Updater;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;

/**
 * Starts the updater first and the mod after it. If the mod cannot start, the game runs without it
 * and the updater can still fetch a repaired version.
 */
public final class SkyTrackEntry implements ClientModInitializer {
    static SkyTrackConfig config;

    @Override
    public void onInitializeClient() {
        try {
            config = SkyTrackConfig.load();
            Updater.start(config);
            new SkyTrackClient().onInitializeClient();
        } catch (Throwable t) {
            LoggerFactory.getLogger("skytrack").error("SkyTrack could not start and is switched off", t);
        }
    }
}
