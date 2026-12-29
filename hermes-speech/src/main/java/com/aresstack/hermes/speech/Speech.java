package com.aresstack.hermes.speech;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Ear and voice on this computer, for any program: open it once, speak with {@link #voices()}, hear with
 * {@link #ear()}, close it when the program ends. Everything runs on the machine itself; models and voices lie in
 * Hermes's home folder ({@code ~/.hermes}), which every program that uses this library shares, so what one of
 * them fetched is there for the others.
 *
 * <p>Opening costs nothing: no file is fetched, no model loaded and no program started. The voices are prepared
 * with the first call of {@link #voices()}, the recognition with the first call of {@link #ear()}; what is
 * missing on the machine is fetched then, in the background. {@link #warmUp()} loads ahead what is already on
 * the machine, {@link #start()} prepares and fetches everything at once.</p>
 */
public final class Speech implements AutoCloseable {
    /**
     * @param home           models, voices and the programs that compute them
     * @param voice          Piper voice id, e.g. {@code de_DE-thorsten-high}; speaks when no other voice is named
     * @param voiceEngine    {@code piper}: answers at once, for a live conversation; {@code chatterbox}:
     *                       lifelike, but it starts speaking seconds later
     * @param voiceReference a recording whose voice the lifelike voice takes over, or null for its own voice
     * @param whisperEngine  {@code gpu}: whisper.cpp on the NVIDIA graphics card; {@code java}: on the processor
     * @param whisperModel   Whisper model id for that engine, e.g. {@code large-v3}
     * @param language       language Whisper is told to expect, e.g. {@code de}
     * @param microphone     part of the name of the microphone to use; null for the system's default
     * @param ollamaUrl      the Ollama server on this computer that runs Orpheus
     * @param orpheusModel   Orpheus' name in Ollama; a model on Hugging Face is named {@code hf.co/<owner>/<name>}
     * @param qwenModel      the Qwen3-TTS CustomVoice model on Hugging Face, 1.7B or the smaller 0.6B
     */
    public record Settings(Path home, String voice, String voiceEngine, Path voiceReference, String whisperEngine,
                           String whisperModel, String language, String microphone, String ollamaUrl,
                           String orpheusModel, String qwenModel) {
        public static final String VOICE = "de_DE-thorsten-high";
        public static final String VOICE_ENGINE = "piper";
        public static final String WHISPER_ENGINE = "gpu";
        /** The model on the graphics card: about a second per answer on a current card. */
        public static final String GPU_MODEL = "large-v3";
        /** The model the recogniser on the processor uses: the largest that still answers within seconds there. */
        public static final String PROCESSOR_MODEL = "small";
        public static final String LANGUAGE = "de";
        public static final String OLLAMA_URL = "http://127.0.0.1:11434";
        public static final String ORPHEUS_MODEL = "hf.co/freddyaboulton/3b-de-ft-research_release-Q4_K_M-GGUF";
        public static final String QWEN_MODEL = "Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice";

        /** Hermes's usual place, {@code ~/.hermes}, with everything as Hermes sets it when nothing is said. */
        public static Settings usual() {
            return usual(Path.of(System.getProperty("user.home"), ".hermes"));
        }

        /** As {@link #usual()}, in another home folder. */
        public static Settings usual(Path home) {
            return new Settings(home, VOICE, VOICE_ENGINE, null, WHISPER_ENGINE, GPU_MODEL, LANGUAGE, null,
                    OLLAMA_URL, ORPHEUS_MODEL, QWEN_MODEL);
        }
    }

    private final Settings settings;
    private final Downloads downloads = new Downloads();
    private final NeuralVoice neural;
    private final PiperProgram piper;
    private final Voice voice;
    private final Voices voices;
    private final GpuWhisper gpu;
    private final Ear ear;
    private final boolean lifelike;
    private boolean voicesPrepared;
    private boolean earPrepared;
    private boolean gpuLoading;
    private boolean closed;

    private Speech(Settings settings) {
        this.settings = settings;
        Path home = settings.home();
        lifelike = "chatterbox".equals(settings.voiceEngine());
        neural = new NeuralVoice(home.resolve("tts"), settings.language(), settings.voiceReference(), downloads);
        piper = new PiperProgram(home, home.resolve("voices").resolve(settings.voice())
                .resolve(settings.voice() + ".onnx"), downloads);
        Pronunciation pronunciation = new Pronunciation(home.resolve("aussprache.txt"));
        voice = new Voice(home.resolve("voices"), settings.voice(), downloads, neural, pronunciation, piper, lifelike);
        // Further Piper voices a caller names for single utterances, each fetched when first asked for.
        // The generators on the graphics card: nothing of them is fetched or loaded until the user asks for it or
        // a caller names one that is on the machine.
        voices = new Voices(home, voice, downloads, pronunciation)
                .with(new OrpheusVoice(home, settings.ollamaUrl(), settings.orpheusModel(), downloads))
                .with(new QwenVoice(home, settings.qwenModel(), settings.language(), downloads));
        boolean onGraphicsCard = "gpu".equals(settings.whisperEngine());
        gpu = onGraphicsCard ? new GpuWhisper(home, settings.whisperModel(), settings.language(), downloads) : null;
        ear = new Ear(home.resolve("models"),
                Path.of(System.getProperty("user.home"), ".space-harvester", "models"),
                onGraphicsCard ? Settings.PROCESSOR_MODEL : settings.whisperModel(), settings.language(), downloads,
                settings.microphone(), gpu);
        // The ear knows what the voices are saying, so it can listen while they speak and tell the user from them.
        ear.hears(voices.own());
    }

    /** Ear and voice in Hermes's usual place with its usual settings. */
    public static Speech open() throws IOException {
        return open(Settings.usual());
    }

    /** Fetches, loads and starts nothing yet; only the home folder is created. */
    public static Speech open(Settings settings) throws IOException {
        Files.createDirectories(settings.home());
        return new Speech(settings);
    }

    public Settings settings() {
        return settings;
    }

    /** The voices; the first call prepares them and fetches the usual voice if it is not on the machine. */
    public Voices voices() {
        prepareVoices();
        return voices;
    }

    /** The ear; the first call prepares the recognition and fetches what of it is not on the machine. */
    public Ear ear() {
        prepareEar();
        return ear;
    }

    /**
     * The speech generators beyond Piper as JSON, see {@link Voices#catalogue()}. Asking prepares and fetches
     * nothing, so a program can show the choice of voices without touching the machine.
     */
    public String catalogue() {
        return voices.catalogue();
    }

    /** Fetches a generator's runtime and model because the user asked for it, see {@link Voices#install}. */
    public String install(String generator) {
        return voices.install(generator);
    }

    /** Stops that, see {@link Voices#cancel}. */
    public String cancel(String generator) {
        return voices.cancel(generator);
    }

    /** What is being fetched, and how far it is. */
    public Downloads downloads() {
        return downloads;
    }

    /** Prepares voices and recognition now; whatever is missing is fetched once, in the background. */
    public void start() {
        prepareVoices();
        prepareEar();
    }

    /**
     * Loads ahead what is already on the machine, so the first sentence and the first answer do not wait for it:
     * above all the recognition on the graphics card, whose first answer after a start takes up to a minute.
     * Fetches nothing; on a machine that has nothing yet this does nothing.
     */
    public void warmUp() {
        if (voice.installed() && piper.installed()) prepareVoices();
        if (gpu != null && gpu.installed()) loadGraphicsCard();
    }

    /** Starts the recogniser on the graphics card, which fetches what of it is missing first. */
    private synchronized void loadGraphicsCard() {
        if (gpuLoading || closed || gpu == null) return;
        gpuLoading = true;
        gpu.install();
    }

    private synchronized void prepareVoices() {
        if (voicesPrepared || closed) return;
        voicesPrepared = true;
        piper.install();
        // The lifelike voice takes four gigabytes of graphics memory; load it only where it is asked for.
        if (lifelike) neural.warmUp();
        voice.install();
    }

    private synchronized void prepareEar() {
        if (earPrepared || closed) return;
        earPrepared = true;
        ear.install();
        loadGraphicsCard();
    }

    /** Voice, recognition, microphone and pending downloads, in the user's language. */
    public String describe() {
        String pending = downloads.describe();
        return "Stimme: " + voices.describe()
                + "\nSpracherkennung: " + ear.describe()
                + "\nMikrofon: " + ear.microphone() + " (vorhanden: " + String.join("; ", Ear.microphones()) + ")"
                + (pending.isEmpty() ? "" : "\nDownloads:\n" + pending);
    }

    /** Ends the programs that compute voices and recognition and frees the graphics memory they hold. */
    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        ear.stop();
        voices.close();
        if (gpu != null) gpu.close();
    }
}
