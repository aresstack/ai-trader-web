package com.aresstack.hermes.speech;

import com.aresstack.enterpriseai.speech.local.LocalVoiceSpeechAdapter;
import com.aresstack.enterpriseai.speech.onnx.OnnxSpeechRuntime;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Speaks text on the user's loudspeakers with a local Piper voice: nothing leaves the machine. The voice is the code
 * of enterprise-ai-client (German phonemizer, Piper reader, ONNX Runtime); Hermes adds fetching the voice once and
 * playing the result.
 */
public final class Voice implements AutoCloseable {
    private static final String PIPER = "https://huggingface.co/rhasspy/piper-voices/resolve/main/";
    private final Path root;
    private final String id;
    private final Downloads downloads;
    private final OnnxSpeechRuntime runtime = new OnnxSpeechRuntime();
    private final LocalVoiceSpeechAdapter adapter;
    private final NeuralVoice neural;
    private final Pronunciation pronunciation;
    private final PiperProgram piper;
    private final boolean preferLifelike;

    /** @param root one folder per voice; @param id Piper voice id such as {@code de_DE-thorsten-high} */
    public Voice(Path root, String id, Downloads downloads) {
        this(root, id, downloads, null, null);
    }

    /**
     * @param neural        the lifelike voice on the graphics card, or null to speak with the Piper voice only
     * @param pronunciation words the voice needs spelled differently to say them right, or null for none
     */
    public Voice(Path root, String id, Downloads downloads, NeuralVoice neural, Pronunciation pronunciation) {
        this(root, id, downloads, neural, pronunciation, null, neural != null);
    }

    /**
     * @param piper          Piper's own program for this voice: fast enough for a live conversation; or null
     * @param preferLifelike speak with the lifelike voice when it is ready, although it answers seconds later
     */
    public Voice(Path root, String id, Downloads downloads, NeuralVoice neural, Pronunciation pronunciation,
                 PiperProgram piper, boolean preferLifelike) {
        this.neural = neural;
        this.pronunciation = pronunciation;
        this.piper = piper;
        this.preferLifelike = preferLifelike;
        this.root = root;
        this.id = id;
        this.downloads = downloads;
        this.adapter = new LocalVoiceSpeechAdapter("hermes", root, runtime);
    }

    public String id() {
        return id;
    }

    public boolean installed() {
        return Files.isRegularFile(root.resolve(id).resolve(id + ".onnx"))
                && Files.isRegularFile(root.resolve(id).resolve(id + ".onnx.json"));
    }

    /** Fetches the voice from the Piper collection on Hugging Face if it is not there yet. */
    public void install() {
        downloads.start(label(), files(root, id));
    }

    String label() {
        return "Stimme " + id;
    }

    /** {@code de_DE-thorsten-high} lies under {@code de/de_DE/thorsten/high/} in the Piper collection. */
    static List<Downloads.File> files(Path root, String id) {
        String[] parts = id.split("-");
        if (parts.length != 3 || !parts[0].contains("_")) {
            throw new IllegalArgumentException("VOICE must look like de_DE-thorsten-high: " + id);
        }
        String folder = parts[0].substring(0, parts[0].indexOf('_')) + "/" + parts[0] + "/" + parts[1] + "/"
                + parts[2] + "/";
        List<Downloads.File> files = new ArrayList<>();
        for (String suffix : new String[]{".onnx", ".onnx.json"}) {
            files.add(new Downloads.File(URI.create(PIPER + folder + id + suffix),
                    root.resolve(id).resolve(id + suffix)));
        }
        return files;
    }

    /** Which voice speaks right now, for the status tool. */
    public String describe() {
        String fast = id + (!installed() ? ", noch nicht auf dem Rechner"
                : piper != null && piper.installed() ? " mit Piper, bereit"
                : ", bereit (eingebaute Aussprache, weil Piper noch fehlt)");
        if (!preferLifelike || neural == null || !neural.installed()) return fast;
        return neural.describe() + (neural.ready() ? "" : "; bis dahin " + fast);
    }

    /** Speaks the text sentence by sentence and returns when the last sample has been played. */
    public synchronized String speak(String text) throws Exception {
        List<String> sentences = sentences(pronunciation == null ? text : pronunciation.apply(text));
        if (sentences.isEmpty()) throw new IllegalArgumentException("Kein Text zum Sprechen.");
        boolean lifelike = preferLifelike && neural != null && neural.ready();
        if (!lifelike && !installed()) {
            install();
            String state = downloads.describe(label());
            throw new IllegalStateException("Die Stimme " + id + " ist noch nicht auf dem Rechner"
                    + (state == null ? "." : ": " + state + "."));
        }
        long started = System.nanoTime();
        // The lifelike voice needs about as long to compute a sentence as to say it, so the next sentence is
        // computed while the current one plays.
        boolean[] stillLifelike = {lifelike};
        String[] note = {""};
        java.util.concurrent.ExecutorService ahead = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "hermes-voice-ahead");
            thread.setDaemon(true);
            return thread;
        });
        try {
            java.util.concurrent.Future<byte[]> next = ahead.submit(() -> wav(sentences.get(0), stillLifelike, note));
            int stops = Loudspeaker.stops();
            for (int i = 0; i < sentences.size() && Loudspeaker.stops() == stops; i++) {
                byte[] wav;
                try {
                    wav = next.get();
                } catch (java.util.concurrent.ExecutionException failed) {
                    throw failed.getCause() instanceof Exception cause ? cause : failed;
                }
                if (i == 0 && lifelike) Thread.sleep(headStart(sentences));
                if (i + 1 < sentences.size()) {
                    String following = sentences.get(i + 1);
                    next = ahead.submit(() -> wav(following, stillLifelike, note));
                }
                Loudspeaker.play(Loudspeaker.loud(wav));
            }
        } finally {
            ahead.shutdownNow();
        }
        return String.format(java.util.Locale.ROOT, "Gesprochen: %d %s, %.1f s%s", sentences.size(),
                sentences.size() == 1 ? "Satz" : "Sätze", (System.nanoTime() - started) / 1e9, note[0]);
    }

    /**
     * Speaks text that is still being written, e.g. the answer of a language model: every sentence is spoken as
     * soon as it is complete, and the next ones are computed while one is playing, so the listener hears the
     * beginning long before the end exists. Returns when the text has ended and the last sample has been played.
     * When the text breaks off (the writer went away), what has not been said yet is dropped.
     */
    public synchronized String speak(java.io.Reader arriving) throws Exception {
        return speak(arriving, (Sounding) null);
    }

    /** One sentence on its way to the loudspeaker: as it was written, and its sound once computed. */
    private record Piece(String sentence, java.util.concurrent.Future<byte[]> sound) {
    }

    /**
     * As {@link #speak(java.io.Reader)}, and tells which sentence is beginning to sound, so a program that shows
     * the text can mark where the voice is.
     *
     * @param saying told every sentence, as it was written, at the moment it starts to play; or null
     */
    public synchronized String speak(java.io.Reader arriving, java.util.function.Consumer<String> saying)
            throws Exception {
        return speak(arriving, Sounding.of(saying));
    }

    /**
     * As {@link #speak(java.io.Reader)}, and tells when the sound of every sentence begins and ends, with the
     * sound itself.
     *
     * @param sounding told on the thread that plays; or null
     */
    public synchronized String speak(java.io.Reader arriving, Sounding sounding) throws Exception {
        boolean lifelike = preferLifelike && neural != null && neural.ready();
        if (!lifelike && !installed()) {
            install();
            String state = downloads.describe(label());
            throw new IllegalStateException("Die Stimme " + id + " ist noch nicht auf dem Rechner"
                    + (state == null ? "." : ": " + state + "."));
        }
        long started = System.nanoTime();
        boolean[] stillLifelike = {lifelike};
        String[] note = {""};
        java.util.concurrent.ExecutorService ahead = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "hermes-voice-ahead");
            thread.setDaemon(true);
            return thread;
        });
        java.util.concurrent.BlockingQueue<Piece> computed = new java.util.concurrent.LinkedBlockingQueue<>();
        Piece end = new Piece("", java.util.concurrent.CompletableFuture.completedFuture(new byte[0]));
        java.util.concurrent.atomic.AtomicReference<Exception> failure = new java.util.concurrent.atomic.AtomicReference<>();
        // Somebody silenced the loudspeaker, e.g. because the user began to speak: the rest is not said.
        int stops = Loudspeaker.stops();
        Thread player = new Thread(() -> {
            try {
                while (true) {
                    Piece next = computed.take();
                    if (next == end) return;
                    if (Loudspeaker.stops() != stops) continue;
                    byte[] sound = Loudspeaker.loud(next.sound().get());
                    if (Loudspeaker.stops() != stops) continue;
                    Utterance.begins(sounding, next.sentence(), sound);
                    try {
                        Loudspeaker.play(sound);
                    } finally {
                        Utterance.ends(sounding);
                    }
                }
            } catch (Exception failed) {
                failure.set(failed.getCause() instanceof Exception cause ? cause : failed);
            }
        }, "hermes-voice-stream");
        player.setDaemon(true);
        player.start();
        int spoken = 0;
        try {
            StringBuilder waiting = new StringBuilder();
            char[] chunk = new char[512];
            int read;
            while (failure.get() == null && Loudspeaker.stops() == stops && (read = arriving.read(chunk)) >= 0) {
                waiting.append(chunk, 0, read);
                for (String sentence : complete(waiting)) {
                    computed.add(new Piece(sentence, ahead.submit(() -> wav(spelled(sentence), stillLifelike, note))));
                    spoken++;
                }
            }
            if (Loudspeaker.stops() != stops) waiting.setLength(0);
            for (String sentence : sentences(waiting.toString())) {
                computed.add(new Piece(sentence, ahead.submit(() -> wav(spelled(sentence), stillLifelike, note))));
                spoken++;
            }
        } catch (java.io.IOException brokenOff) {
            // The writer went away, e.g. because its user hung up: not one more word.
            computed.clear();
            Loudspeaker.stop();
            throw brokenOff;
        } finally {
            computed.add(end);
            player.join();
            ahead.shutdownNow();
        }
        if (failure.get() != null) throw failure.get();
        if (Loudspeaker.stops() != stops) return "Unterbrochen nach " + Ear.seconds((System.nanoTime() - started) / 1e9);
        if (spoken == 0) throw new IllegalArgumentException("Kein Text zum Sprechen.");
        return String.format(java.util.Locale.ROOT, "Gesprochen: %d %s, %.1f s%s", spoken,
                spoken == 1 ? "Satz" : "Sätze", (System.nanoTime() - started) / 1e9, note[0]);
    }

    private String spelled(String sentence) {
        return pronunciation == null ? sentence : pronunciation.apply(sentence);
    }

    /**
     * Takes the sentences that are complete out of text that is still arriving and leaves the unfinished rest. A
     * sentence counts as complete once the space or line break after its end has arrived, so "3.5" or a
     * sentence whose last word is still being written is not cut.
     */
    static List<String> complete(StringBuilder arriving) {
        java.util.regex.Matcher ends = SENTENCE_END.matcher(arriving);
        int cut = -1;
        while (ends.find()) cut = ends.end();
        if (cut < 0) return List.of();
        String done = arriving.substring(0, cut);
        arriving.delete(0, cut);
        return sentences(done);
    }

    private static final java.util.regex.Pattern SENTENCE_END = java.util.regex.Pattern.compile("(?<=[.!?…:;])\\s+|\\R+");

    /**
     * How long to hold the first sentence back so that the following ones are ready when their turn comes. The
     * lifelike voice computes more slowly than it speaks (measured: about 1.35 s per second of speech), so
     * starting at once leaves a gap before every further sentence, and the user heard that as chopped speech.
     * Waiting a little longer once, before the first word, lets the rest follow without gaps.
     */
    static long headStart(List<String> sentences) {
        double following = 0;
        for (int i = 1; i < sentences.size(); i++) following += sentences.get(i).length() * SECONDS_PER_CHARACTER;
        return Math.round(following * (COMPUTE_PER_SECOND_OF_SPEECH - 1) * 1000);
    }

    /** German speech of this voice: about 15 characters per second. */
    static final double SECONDS_PER_CHARACTER = 0.065;
    static final double COMPUTE_PER_SECOND_OF_SPEECH = 1.35;

    private byte[] wav(String sentence, boolean[] lifelike, String[] note) throws Exception {
        if (lifelike[0]) {
            try {
                return neural.synthesize(sentence);
            } catch (java.io.IOException failed) {
                // Finish what is being said with the built-in voice rather than fall silent.
                lifelike[0] = false;
                note[0] = " Chatterbox ist ausgefallen (" + failed.getMessage() + "), weiter mit " + id + ".";
                if (!installed()) throw failed;
            }
        }
        if (piper != null && piper.installed()) {
            try {
                return piper.synthesize(sentence);
            } catch (java.io.IOException failed) {
                note[0] = " Piper ist ausgefallen (" + failed.getMessage() + "), weiter mit der eingebauten Aussprache.";
            }
        }
        return adapter.synthesize(id, null, sentence).wav();
    }

    /**
     * One sentence as WAV from this Piper voice alone, without the lifelike voice: what a speech generator falls
     * back on when it fails in the middle of an utterance.
     */
    byte[] plain(String sentence) throws Exception {
        return wav(spelled(sentence), new boolean[]{false}, new String[]{""});
    }

    /** Short pieces keep the wait before the first sound small and stay inside the voice's token limit. */
    static List<String> sentences(String text) {
        List<String> sentences = new ArrayList<>();
        if (text == null) return sentences;
        for (String piece : text.strip().split("(?<=[.!?…:;])\\s+|\\R+")) {
            String sentence = piece.strip();
            while (sentence.length() > 400) {
                int cut = sentence.lastIndexOf(' ', 400);
                if (cut < 100) cut = 400;
                sentences.add(sentence.substring(0, cut).strip());
                sentence = sentence.substring(cut).strip();
            }
            if (!sentence.isEmpty()) sentences.add(sentence);
        }
        return sentences;
    }

    @Override
    public void close() {
        if (neural != null) neural.close();
        if (piper != null) piper.close();
        runtime.close();
    }
}
