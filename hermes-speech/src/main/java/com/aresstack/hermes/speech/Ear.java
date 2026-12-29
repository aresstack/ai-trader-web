package com.aresstack.hermes.speech;

import com.aresstack.windirectml.inference.whisper.WhisperAudioSource;
import com.aresstack.windirectml.inference.whisper.WhisperDecodingOptions;
import com.aresstack.windirectml.inference.whisper.WhisperTranscriber;
import com.aresstack.windirectml.whisper.audio.AskAiWhisperPipeline;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Listens on the user's microphone until they have finished speaking and turns the recording into text with Whisper.
 * Nothing leaves the machine, and the microphone is open only during a call of {@link #listen}.
 *
 * <p>Two recognisers: {@link GpuWhisper} on the graphics card, which is what makes a large model fast enough for a
 * conversation, and the Whisper of win-directml-java, which despite its name computes on the processor (pure Java
 * with the Vector API). The second one needs nothing installed besides its model and takes over while the first is
 * being set up or when it fails.
 */
public final class Ear {
    /** @param text what was said, empty when nobody spoke; @param note anything the caller should know besides */
    public record Heard(String text, double seconds, String model, String note) {
    }

    static final int RATE = 16000;
    private static final String[] FILES = {"config.json", "model.safetensors", "tokenizer.json", "vocab.json"};
    private static final float[] CAPTURE_RATES = {16000f, 48000f, 44100f};
    /** Pause between two previews of a running recording; with the reading itself about two previews a second. */
    private static final int LIVE_REST_MILLIS = 250;

    private final Path models;
    private final Path otherModels;
    private final String wanted;
    private final String language;
    private final Downloads downloads;
    private final String microphone;
    private final GpuWhisper gpu;
    private WhisperTranscriber transcriber;
    private Path loaded;
    private AskAiWhisperPipeline pipeline;

    /**
     * @param models      Hermes' own models, one folder {@code whisper-<id>} each
     * @param otherModels models another program already fetched (Space Harvester); used until the wanted one is there
     * @param wanted      Whisper model id such as {@code large-v3-turbo}
     * @param microphone  part of the name of the microphone to use; null or blank for the Windows default
     * @param gpu         the recogniser on the graphics card, or null to use only the one on the processor
     */
    public Ear(Path models, Path otherModels, String wanted, String language, Downloads downloads,
               String microphone, GpuWhisper gpu) {
        this.models = models;
        this.otherModels = otherModels;
        this.wanted = wanted;
        this.language = language;
        this.downloads = downloads;
        this.microphone = microphone == null || microphone.isBlank() ? null : microphone.strip();
        this.gpu = gpu;
    }

    String label() {
        return "Whisper " + wanted;
    }

    public boolean installed() {
        return complete(models.resolve("whisper-" + wanted));
    }

    /** Fetches the wanted model from {@code openai/whisper-<id>} on Hugging Face if it is not there yet. */
    public void install() {
        List<Downloads.File> files = new ArrayList<>();
        for (String file : FILES) {
            files.add(new Downloads.File(
                    URI.create("https://huggingface.co/openai/whisper-" + wanted + "/resolve/main/" + file),
                    models.resolve("whisper-" + wanted).resolve(file)));
        }
        downloads.start(label(), files);
    }

    static boolean complete(Path directory) {
        for (String file : FILES) if (!Files.isRegularFile(directory.resolve(file))) return false;
        return true;
    }

    /** The wanted model, or the largest other complete one while the wanted one is still on its way. */
    Path model() throws IOException {
        Path own = models.resolve("whisper-" + wanted);
        if (complete(own)) return own;
        install();
        Path best = null;
        long bestSize = -1;
        for (Path root : new Path[]{models, otherModels}) {
            if (root == null || !Files.isDirectory(root)) continue;
            try (DirectoryStream<Path> folders = Files.newDirectoryStream(root, "whisper*")) {
                for (Path folder : folders) {
                    if (!complete(folder)) continue;
                    long size = Files.size(folder.resolve("model.safetensors"));
                    if (size > bestSize) {
                        best = folder;
                        bestSize = size;
                    }
                }
            }
        }
        if (best == null) {
            String state = downloads.describe(label());
            throw new IllegalStateException("Noch kein Whisper-Modell auf dem Rechner"
                    + (state == null ? "." : "; " + label() + ": " + state + "."));
        }
        return best;
    }

    /** The microphone listening will open, for the status tool. */
    public String microphone() {
        return microphone == null ? "Windows-Standardgerät" : "„" + microphone + "“";
    }

    /** Which model listening uses right now, for the status tool. */
    public String describe() {
        if (gpu != null) {
            return gpu.describe() + (gpu.ready() ? "" : "; bis dahin " + describeProcessor());
        }
        return describeProcessor();
    }

    private String describeProcessor() {
        try {
            Path model = model();
            String name = model.getFileName().toString();
            if (installed()) return name + " auf dem Prozessor";
            String state = downloads.describe(label());
            return name + " auf dem Prozessor als Ersatz, bis " + wanted + " da ist"
                    + (state == null ? "" : " (" + state + ")");
        } catch (IOException | RuntimeException unavailable) {
            return unavailable.getMessage();
        }
    }

    /** Ends the recording that is running, for {@link #stop}; null while the microphone is closed. */
    private volatile Runnable hearing;
    /** What Hermes itself is saying meanwhile; an ear that is never told hears only the user. */
    private volatile OwnVoice own = new OwnVoice();

    private volatile boolean muted;

    /**
     * Whether the user can take the word in the middle of Hermes's sentence right now: only the recogniser on
     * the graphics card reads fast enough for that. Without it a turn begins only while Hermes is silent.
     */
    public boolean interruptible() {
        return gpu != null && gpu.ready();
    }

    /**
     * Mutes the microphone or opens it again, also in the middle of listening: while muted nothing of it is
     * recorded or recognised, what the user had begun to say just before is thrown away, and Hermes's voice is
     * not interrupted. Listening itself goes on and waits; it stays muted until it is opened again.
     */
    public void mute(boolean on) {
        muted = on;
    }

    public boolean muted() {
        return muted;
    }

    /** Lets the ear know what Hermes says on the loudspeakers, so it can listen while Hermes speaks. */
    public void hears(OwnVoice voice) {
        own = voice;
    }

    /**
     * Listens for the user's next turn in a conversation in which the microphone stays open: no tone, and the
     * call may run while Hermes is speaking. The user may begin in the middle of Hermes's sentence; Hermes then
     * falls silent at once. What counts as beginning is words of the user's own, not loudness: see
     * {@link Interruption}. Interrupting a sentence needs the recogniser on the graphics card; without it the
     * user's turn begins only while Hermes is silent.
     *
     * @param waitSeconds  how long to wait for the first word while Hermes is silent and has nothing to say
     * @param soFar        hears the text understood so far, on another thread; null for no preview
     * @param interrupting told once when the user takes the word while Hermes has it, with the sentence the
     *                     voice was cut off in (empty when it had not begun to speak); null when nobody cares
     */
    public synchronized Heard listenOpen(int maxSeconds, int waitSeconds, int pauseMillis,
                                         java.util.function.Consumer<String> soFar,
                                         java.util.function.Consumer<String> interrupting) throws Exception {
        boolean onGraphicsCard = gpu != null && gpu.ready();
        Path model = onGraphicsCard ? null : model();
        Mixer.Info device = device(microphone);
        OpenGate gate = new OpenGate(pauseMillis, waitSeconds * 1000, maxSeconds * 1000);
        Take take = new Take();
        String[] note = {""}, name = {onGraphicsCard ? gpu.describe() : ""};
        OpenListening.Recogniser whole = audio -> {
            if (gpu != null && gpu.ready()) {
                try {
                    return gpu.transcribe(audio);
                } catch (IOException failed) {
                    note[0] = "Erkennung auf der Grafikkarte fehlgeschlagen (" + failed.getMessage()
                            + "), deshalb auf dem Prozessor erkannt.";
                }
            }
            Path processor = model != null ? model : model();
            name[0] = processor.getFileName().toString();
            return onProcessor(processor, audio);
        };
        hearing = gate::end;
        double seconds;
        try (OpenListening listening = new OpenListening(gate, take, own, onGraphicsCard ? gpu::transcribe : null,
                whole, soFar, interrupting, LIVE_REST_MILLIS, () -> muted)) {
            seconds = capture(device, take, () -> muted, level -> listening.accept(level, 20)).length
                    / (double) RATE;
            listening.close();
            if (!onGraphicsCard && gpu != null) note[0] = ("Auf dem Prozessor erkannt, deshalb kein Unterbrechen: "
                    + gpu.describe() + ". " + note[0]).strip();
            return new Heard(listening.text(), seconds, name[0],
                    listening.text().isEmpty() && note[0].isEmpty() ? listening.note() : note[0]);
        } finally {
            hearing = null;
        }
    }

    private String onProcessor(Path model, float[] audio) throws Exception {
        if (transcriber == null || !model.equals(loaded)) {
            transcriber = new WhisperTranscriber(model);
            loaded = model;
        }
        if (pipeline == null) {
            pipeline = new AskAiWhisperPipeline(AskAiWhisperPipeline.defaultSpeechProfile(),
                    WhisperDecodingOptions.defaults().withLanguage(language));
        }
        return pipeline.transcribe(new Samples(audio), transcriber, part -> { }).getText().strip();
    }

    /**
     * @param maxSeconds  longest recording
     * @param waitSeconds how long to wait for the first word
     * @param pauseMillis silence that ends the answer
     * @param cue         play a short tone when the microphone opens
     */
    public Heard listen(int maxSeconds, int waitSeconds, int pauseMillis, boolean cue) throws Exception {
        return listen(maxSeconds, waitSeconds, pauseMillis, cue, null);
    }

    /**
     * As {@link #listen(int, int, int, boolean)}, and says what has been understood so far while the user still
     * speaks. That is a preview: each call replaces the one before and may correct it, and the returned text is
     * recognised anew from the whole recording. Only the recogniser on the graphics card is fast enough for it;
     * without it nothing is said before the end.
     *
     * @param soFar hears the text understood so far, on another thread; null for no preview
     */
    public synchronized Heard listen(int maxSeconds, int waitSeconds, int pauseMillis, boolean cue,
                                     java.util.function.Consumer<String> soFar) throws Exception {
        // Fail before opening the microphone when nothing could be recognised anyway.
        boolean onGraphicsCard = gpu != null && gpu.ready();
        Path model = onGraphicsCard ? null : model();
        Mixer.Info device = device(microphone);
        if (cue) Loudspeaker.cue();
        SpeechGate gate = new SpeechGate(pauseMillis, waitSeconds * 1000, maxSeconds * 1000);
        float[] audio;
        Take take = new Take();
        boolean[] wasMuted = {muted};
        hearing = gate::end;
        LiveText live = soFar != null && onGraphicsCard
                ? new LiveText(take::soFar, gate::started, gpu::transcribe, soFar, LIVE_REST_MILLIS) : null;
        try {
            audio = record(gate, device, take, () -> {
                boolean now = muted;
                if (now) wasMuted[0] = true;
                return now;
            });
        } finally {
            hearing = null;
            // Before the whole recording is recognised: the graphics card is free and no preview follows the text.
            if (live != null) live.close();
        }
        double seconds = audio.length / (double) RATE;
        if (wasMuted[0]) {
            // Half a sentence from before the muting is not what the user wanted to say to Hermes.
            return new Heard("", seconds, "", "Das Mikrofon war stumm geschaltet.");
        }
        if (!gate.started()) {
            // Say what the microphone delivered: a muted or wrong microphone looks exactly like a silent user.
            return new Heard("", seconds, "", String.format(Locale.GERMANY,
                    "Niemand hat gesprochen. Mikrofon: %s; lautester Moment %.4f, als Sprache zählt erst über %.4f. "
                            + "Vorhandene Mikrofone: %s.",
                    device == null ? "Windows-Standardgerät" : device.getName(), gate.loudest(), gate.threshold(),
                    String.join("; ", microphones())));
        }
        String note = "";
        if (onGraphicsCard) {
            try {
                return new Heard(gpu.transcribe(audio), seconds, gpu.describe(), "");
            } catch (IOException failed) {
                // The answer is recorded; recognise it on the processor rather than lose it.
                note = "Erkennung auf der Grafikkarte fehlgeschlagen (" + failed.getMessage()
                        + "), deshalb auf dem Prozessor erkannt. ";
                model = model();
            }
        } else if (gpu != null) {
            note = "Auf dem Prozessor erkannt: " + gpu.describe() + ". ";
        }
        String name = model.getFileName().toString();
        String text = onProcessor(model, audio);
        if (!installed()) {
            note += "Ersatzmodell " + name + "; " + label() + ": " + downloads.describe(label()) + ".";
        }
        return new Heard(text, seconds, name, note.strip());
    }

    /**
     * Ends the recording that is running, without waiting for the speaker's pause: {@link #listen} then returns
     * what was said so far. Does nothing when the microphone is not open.
     *
     * @return whether a recording was running
     */
    public boolean stop() {
        Runnable end = hearing;
        if (end != null) end.run();
        return end != null;
    }

    /** The names of the microphones Windows offers, without opening one. */
    public static List<String> microphones() {
        List<String> names = new ArrayList<>();
        DataLine.Info wanted = new DataLine.Info(TargetDataLine.class, new AudioFormat(RATE, 16, 1, true, false));
        for (Mixer.Info mixer : AudioSystem.getMixerInfo()) {
            try {
                if (AudioSystem.getMixer(mixer).isLineSupported(wanted)) names.add(mixer.getName());
            } catch (RuntimeException unusable) {
                // A device that cannot even be asked is not offered.
            }
        }
        return names;
    }

    /** The microphone whose name contains {@code wanted}; null for the Windows default. */
    static Mixer.Info device(String wanted) throws LineUnavailableException {
        if (wanted == null) return null;
        String needle = wanted.toLowerCase(Locale.ROOT);
        DataLine.Info line = new DataLine.Info(TargetDataLine.class, new AudioFormat(RATE, 16, 1, true, false));
        for (Mixer.Info mixer : AudioSystem.getMixerInfo()) {
            if (mixer.getName().toLowerCase(Locale.ROOT).contains(needle)
                    && AudioSystem.getMixer(mixer).isLineSupported(line)) {
                return mixer;
            }
        }
        throw new LineUnavailableException("Kein Mikrofon heißt „" + wanted + "“. Vorhanden: "
                + String.join("; ", microphones()));
    }

    /** Says after every frame of 20 ms whether recording goes on. */
    @FunctionalInterface
    private interface Frames {
        boolean more(double level) throws Exception;
    }

    private static float[] record(SpeechGate gate, Mixer.Info device, Take take,
                                  java.util.function.BooleanSupplier muted) throws LineUnavailableException {
        try {
            return capture(device, take, muted, level -> gate.accept(level, 20) == SpeechGate.Verdict.CONTINUE);
        } catch (LineUnavailableException | RuntimeException failed) {
            throw failed;
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible); // a gate throws nothing checked
        }
    }

    /** What {@link Frames} threw, carried past the handling of microphones that cannot be opened. */
    private static final class Thrown extends RuntimeException {
        Thrown(Exception cause) {
            super(cause);
        }
    }

    private static float[] capture(Mixer.Info device, Take take, java.util.function.BooleanSupplier muted,
                                   Frames frames) throws Exception {
        try {
            return captured(device, take, muted, frames);
        } catch (Thrown thrown) {
            throw (Exception) thrown.getCause();
        }
    }

    private static float[] captured(Mixer.Info device, Take take, java.util.function.BooleanSupplier muted,
                                    Frames frames) throws LineUnavailableException {
        LineUnavailableException last = null;
        for (float rate : CAPTURE_RATES) {
            AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
            if (device == null ? !AudioSystem.isLineSupported(info)
                    : !AudioSystem.getMixer(device).isLineSupported(info)) {
                continue;
            }
            try (TargetDataLine line = (TargetDataLine) (device == null ? AudioSystem.getLine(info)
                    : AudioSystem.getMixer(device).getLine(info))) {
                line.open(format);
                line.start();
                int frameSamples = Math.round(rate / 50); // 20 ms
                byte[] frame = new byte[frameSamples * 2];
                take.begin(rate);
                boolean more = true;
                while (more) {
                    int read = 0;
                    while (read < frame.length) {
                        int got = line.read(frame, read, frame.length - read);
                        if (got <= 0) break;
                        read += got;
                    }
                    if (read < frame.length) break;
                    double energy = 0;
                    // A muted frame is read from the line and dropped: none of it reaches the recording.
                    boolean deaf = muted.getAsBoolean();
                    for (int i = 0; !deaf && i < frameSamples; i++) {
                        float value = (short) ((frame[2 * i] & 0xff) | (frame[2 * i + 1] << 8)) / 32768f;
                        take.add(value);
                        energy += value * value;
                    }
                    try {
                        more = frames.more(Math.sqrt(energy / frameSamples));
                    } catch (Exception thrown) {
                        throw new Thrown(thrown);
                    }
                }
                line.stop();
                return take.soFar();
            } catch (LineUnavailableException | IllegalArgumentException | SecurityException unavailable) {
                last = unavailable instanceof LineUnavailableException known ? known
                        : new LineUnavailableException(unavailable.getMessage());
            }
        }
        throw last != null ? last : new LineUnavailableException("Kein Mikrofon gefunden.");
    }

    /** Whisper expects 16 kHz; a microphone that only delivers another rate is averaged down to it. */
    static float[] resample(float[] samples, float rate) {
        if (Math.abs(rate - RATE) < 1f) return samples;
        double step = rate / RATE;
        float[] result = new float[(int) (samples.length / step)];
        for (int i = 0; i < result.length; i++) {
            int from = (int) (i * step), to = Math.min(samples.length, Math.max(from + 1, (int) ((i + 1) * step)));
            float sum = 0;
            for (int j = from; j < to; j++) sum += samples[j];
            result[i] = sum / (to - from);
        }
        return result;
    }

    private record Samples(float[] audio) implements WhisperAudioSource {
        @Override
        public long sampleCount() {
            return audio.length;
        }

        @Override
        public float[] readSamples(long startSample, int sampleCount) {
            int from = (int) Math.max(0, Math.min(audio.length, startSample));
            int to = (int) Math.max(from, Math.min(audio.length, startSample + sampleCount));
            return Arrays.copyOfRange(audio, from, to);
        }
    }

    static String seconds(double seconds) {
        return String.format(Locale.ROOT, "%.1f s", seconds);
    }
}
