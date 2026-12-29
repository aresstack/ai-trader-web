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
 * The synthesizer that comes with Java, playing through the default sound output. It needs no file: without
 * a sound bank Java makes its own simple instruments. A SoundFont the user has on disk sounds better and is
 * used when found; none is shipped with the application.
 */
public final class SynthOut implements MidiOut {
    private static final System.Logger LOG = System.getLogger("demo.ui.fx.sound");

    private final Synthesizer synthesizer;
    private final MidiChannel[] channels;

    private SynthOut(Synthesizer synthesizer) {
        this.synthesizer = synthesizer;
        this.channels = synthesizer.getChannels();
    }

    /**
     * Opens the synthesizer.
     *
     * @throws IllegalStateException when the computer has no sound output for it
     */
    public static SynthOut open() {
        try {
            Synthesizer synthesizer = MidiSystem.getSynthesizer();
            synthesizer.open();
            Optional<Path> bank = soundFont();
            bank.ifPresent(file -> load(synthesizer, file));
            LOG.log(System.Logger.Level.INFO, "Market music: sound output open ({0}, default output \"{1}\", {2})",
                    synthesizer.getDeviceInfo().getName(), defaultOutput(),
                    bank.map(file -> "sound bank " + file.getFileName()).orElse("Java's own instruments"));
            return new SynthOut(synthesizer);
        } catch (Exception failure) {
            throw new IllegalStateException("Keine Tonausgabe für die Musik: " + failure.getMessage(), failure);
        }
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
        try {
            for (MidiChannel channel : channels) if (channel != null) channel.allSoundOff();
            synthesizer.close();
        } catch (RuntimeException failure) {
            // Closing a synthesizer that is already gone.
        }
    }
}
