package de.eldin.skytrack.hit;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Plays the sounds, from Minecraft or from the user's own .wav files. */
public final class HitSounds {
    private static final Logger LOGGER = LoggerFactory.getLogger("skytrack");
    private static final long MAX_FILE = 10L << 20;
    private static final int MAX_CLIPS = 8;
    /** Half tones above the first kill. */
    private static final int[] MELODY = {0, 2, 4, 7, 9, 7, 4, 2};

    private record Wav(AudioFormat format, byte[] data) {}

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "skytrack-sounds");
        t.setDaemon(true);
        return t;
    });
    private static final Map<String, Wav> wavs = new HashMap<>(); // only used by the worker
    private static final AtomicInteger playing = new AtomicInteger();
    private static final AtomicBoolean picking = new AtomicBoolean();
    private static boolean broken;
    private static Method play;

    private HitSounds() {}

    static void play(HitConfig config, HitSound.Kind kind, int streak) {
        boolean kill = kind == HitSound.Kind.KILL;
        HitSound sound = kill ? config.killSound : config.hitSound;
        float volume = config.volume / 100f;
        if (volume <= 0f) return;
        String file = kill ? config.killWav : config.hitWav;
        if (sound == HitSound.CUSTOM && !file.isEmpty()) {
            WORKER.execute(() -> playWav(file, volume));
            return;
        }
        if (broken) return;
        try {
            float pitch = switch (kind) {
                // A streak plays a melody
                case KILL -> (float) Math.pow(2, MELODY[(Math.max(1, streak) - 1) % MELODY.length] / 12.0);
                case ABILITY -> 0.84f + ThreadLocalRandom.current().nextFloat() * 0.05f;
                default -> 0.97f + ThreadLocalRandom.current().nextFloat() * 0.06f;
            };
            var manager = Minecraft.getInstance().getSoundManager();
            var instance = SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(
                    Identifier.fromNamespaceAndPath(sound.namespace(), sound.path(kind))), pitch, volume);
            if (play == null) {
                for (Method m : manager.getClass().getMethods()) {
                    if (m.getName().equals("play") && m.getParameterCount() == 1) play = m;
                }
                if (play == null) throw new NoSuchMethodException("play");
            }
            play.invoke(manager, instance);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            LOGGER.warn("SkyTrack hit sounds are switched off after an error", e);
        }
    }

    private static void playWav(String file, float volume) {
        if (playing.get() >= MAX_CLIPS) return;
        try {
            Wav wav = wavs.get(file);
            if (wav == null) wavs.put(file, wav = load(Path.of(file)));
            if (wav.data.length == 0) return;
            Clip clip = AudioSystem.getClip();
            clip.addLineListener(event -> {
                if (event.getType() == LineEvent.Type.STOP) clip.close();
                if (event.getType() == LineEvent.Type.CLOSE) playing.decrementAndGet();
            });
            playing.incrementAndGet();
            try {
                clip.open(wav.format, wav.data, 0, wav.data.length);
            } catch (Exception e) {
                playing.decrementAndGet();
                throw e;
            }
            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), (float) (20 * Math.log10(volume)))));
            }
            clip.start();
        } catch (Exception e) {
            LOGGER.warn("SkyTrack could not play the sound file: {}", e.toString());
            wavs.putIfAbsent(file, new Wav(null, new byte[0])); // do not try again on every hit
        }
    }

    static Wav load(Path file) throws Exception {
        if (Files.size(file) > MAX_FILE) throw new IllegalArgumentException("larger than 10 MB");
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile())) {
            AudioFormat f = in.getFormat();
            AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, f.getSampleRate(), 16, f.getChannels(),
                    f.getChannels() * 2, f.getSampleRate(), false);
            try (AudioInputStream plain = AudioSystem.getAudioInputStream(pcm, in)) {
                return new Wav(pcm, plain.readAllBytes());
            }
        }
    }

    public static String name(String file) {
        return file.isEmpty() ? "No file" : file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
    }

    /** Opens the file dialog of the system in its own process, so that it can never disturb the game. */
    public static void browse(Consumer<String> chosen) {
        if (!picking.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                String jar = FabricLoader.getInstance().getModContainer("skytrack").orElseThrow()
                        .getOrigin().getPaths().getFirst().toString();
                boolean windows = File.separatorChar == '\\';
                Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java");
                Process process = new ProcessBuilder(java.toString(), "-Xmx64m", "-Djava.awt.headless=false", "-cp", jar,
                        WavPicker.class.getName()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                String file = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                if (file.isEmpty()) return;
                WORKER.execute(() -> wavs.remove(file));
                chosen.accept(file);
            } catch (Exception e) {
                LOGGER.warn("SkyTrack could not open the file dialog: {}", e.toString());
            } finally {
                picking.set(false);
            }
        }, "skytrack-file-dialog");
        t.setDaemon(true);
        t.start();
    }
}
