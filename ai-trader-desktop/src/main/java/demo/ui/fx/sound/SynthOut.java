package demo.ui.fx.sound;

import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Soundbank;
import javax.sound.midi.Synthesizer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The synthesizer that comes with Java. It needs no file: without a sound bank Java makes its own simple
 * instruments. A SoundFont the user has on disk sounds better and is used when found; none is shipped with
 * the application.
 *
 * <p>The synthesizer does not play by itself: it computes the sound, and a thread of this class carries it to
 * the {@link SoundOutput}, which on Windows is the device Windows plays through by default. Left to itself,
 * the synthesizer opened a Java Sound line that played into the wrong device on Angelo's computer. Handing
 * out the computed sound is not part of Java's public interface, so the application is started with
 * {@code --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED}; without it the synthesizer plays by
 * itself as before, and the log says so.
 */
public final class SynthOut implements MidiOut {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.sound");
    private static final float SAMPLE_RATE = 44_100f;

    private final Synthesizer synthesizer;
    private final MidiChannel[] channels;
    private volatile SoundOutput output;
    private volatile boolean closed;
    /** Set when the user chooses another device: the sound moves there. */
    private volatile boolean moved;
    private Runnable unsubscribe = () -> { };

    private SynthOut(Synthesizer synthesizer, SoundOutput output) {
        this.synthesizer = synthesizer;
        this.channels = synthesizer.getChannels();
        this.output = output;
    }

    /**
     * Opens the synthesizer.
     *
     * @throws IllegalStateException when the computer has no sound output for it
     */
    public static SynthOut open() {
        SoundOutput output = null;
        try {
            Synthesizer synthesizer = MidiSystem.getSynthesizer();
            javax.sound.sampled.AudioInputStream computed = stream(synthesizer);
            String way;
            if (computed != null) {
                output = SoundOutput.open(SAMPLE_RATE, 2);
                way = output.name();
            } else {
                synthesizer.open();
                way = "Java Sound by itself, default output \"" + defaultOutput() + "\"";
            }
            Optional<Path> bank = soundFont();
            bank.ifPresent(file -> load(synthesizer, file));
            LOG.log(System.Logger.Level.INFO, "Market music: sound output open ({0}, {1}, {2})",
                    synthesizer.getDeviceInfo().getName(), way,
                    bank.map(file -> "sound bank " + file.getFileName()).orElse("Java's own instruments"));
            SynthOut out = new SynthOut(synthesizer, output);
            if (computed != null) out.carry(computed);
            return out;
        } catch (Exception failure) {
            if (output != null) output.close();
            throw new IllegalStateException("Keine Tonausgabe für die Musik: " + failure.getMessage(), failure);
        }
    }

    /** The synthesizer opened so that it hands out its sound; null where Java does not allow that. */
    private static javax.sound.sampled.AudioInputStream stream(Synthesizer synthesizer) {
        try {
            java.lang.reflect.Method open = synthesizer.getClass().getMethod("openStream",
                    javax.sound.sampled.AudioFormat.class, java.util.Map.class);
            return (javax.sound.sampled.AudioInputStream) open.invoke(synthesizer,
                    new javax.sound.sampled.AudioFormat(SAMPLE_RATE, 16, 2, true, false), null);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Market music: the synthesizer does not hand out its sound ({0}); "
                    + "it plays through Java Sound, which may be another device than Windows'' default. "
                    + "Start option missing: --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED",
                    failure.toString());
            return null;
        }
    }

    /** Carries the computed sound to the output for as long as this is open. */
    private void carry(javax.sound.sampled.AudioInputStream computed) {
        Thread thread = new Thread(() -> {
            byte[] block = new byte[(int) (SAMPLE_RATE / 20) * 4];
            boolean heard = false;
            try {
                while (!closed) {
                    int read = computed.read(block, 0, block.length);
                    if (read <= 0) break;
                    if (!heard) {
                        int peak = peak(block, read);
                        if (peak > 0) {
                            heard = true;
                            LOG.log(System.Logger.Level.INFO, "Market music: first sound sent to {0} (level {1} % of full)",
                                    output.name(), Math.round(peak * 100.0 / Short.MAX_VALUE));
                        }
                    }
                    if (moved) {
                        moved = false;
                        output.close();
                        output = SoundOutput.open(SAMPLE_RATE, 2);
                        LOG.log(System.Logger.Level.INFO, "Market music: sound output moved to {0}", output.name());
                    }
                    output.write(block, 0, read);
                }
            } catch (java.io.IOException | RuntimeException failure) {
                if (!closed) LOG.log(System.Logger.Level.WARNING, "Market music: sound output broke off: {0}", failure.toString());
            }
        }, "market-music-output");
        thread.setDaemon(true);
        thread.start();
        unsubscribe = SoundDevice.get().onChange(() -> moved = true);
    }

    /** The loudest sample of 16 bit little endian sound. */
    static int peak(byte[] samples, int length) {
        int peak = 0;
        for (int i = 0; i + 1 < length; i += 2) {
            peak = Math.max(peak, Math.abs((short) ((samples[i] & 0xff) | samples[i + 1] << 8)));
        }
        return peak;
    }

    /**
     * The SoundFont to play with: the first {@code .sf2} file in {@code ~/.ai-trader/sound}, otherwise the
     * GeneralUser GS bank the Audio Studio downloaded into {@code ~/.aresstack/audio/libraries}.
     */
    static Optional<Path> soundFont() {
        Path home = Path.of(System.getProperty("user.home", "."));
        return first(home.resolve(".ai-trader").resolve("sound"), 1, "")
                .or(() -> first(home.resolve(".aresstack").resolve("audio").resolve("libraries"), 4, "generaluser"));
    }

    /** The name of the sound output Java plays through by default, for the log. */
    private static String defaultOutput() {
        try {
            return javax.sound.sampled.AudioSystem.getMixer(null).getMixerInfo().getName();
        } catch (RuntimeException failure) {
            return "unknown";
        }
    }

    static Optional<Path> first(Path folder, int depth, String nameStart) {
        if (!Files.isDirectory(folder)) return Optional.empty();
        try (Stream<Path> files = Files.walk(folder, depth)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> {
                        String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                        return name.endsWith(".sf2") && name.startsWith(nameStart);
                    })
                    .sorted()
                    .findFirst();
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private static void load(Synthesizer synthesizer, Path file) {
        try {
            Soundbank bank = MidiSystem.getSoundbank(file.toFile());
            Soundbank builtIn = synthesizer.getDefaultSoundbank();
            if (builtIn != null) synthesizer.unloadAllInstruments(builtIn);
            synthesizer.loadAllInstruments(bank);
            LOG.log(System.Logger.Level.INFO, "Market music plays with the sound bank {0}", file.getFileName());
        } catch (Exception failure) {
            // The built-in instruments stay.
            LOG.log(System.Logger.Level.WARNING, "Sound bank {0} not usable, playing with Java''s own instruments: {1}",
                    file.getFileName(), failure.getMessage());
        }
    }

    @Override
    public void program(int channel, int program) {
        channels[channel].programChange(program);
    }

    @Override
    public void noteOn(int channel, int pitch, int velocity) {
        channels[channel].noteOn(pitch, velocity);
    }

    @Override
    public void noteOff(int channel, int pitch) {
        channels[channel].noteOff(pitch);
    }

    @Override
    public void control(int channel, int controller, int value) {
        channels[channel].controlChange(controller, value);
    }

    @Override
    public void close() {
        closed = true;
        unsubscribe.run();
        try {
            for (MidiChannel channel : channels) if (channel != null) channel.allSoundOff();
            synthesizer.close();
        } catch (RuntimeException failure) {
            // Closing a synthesizer that is already gone.
        }
        SoundOutput last = output;
        if (last != null) last.close();
    }
}
