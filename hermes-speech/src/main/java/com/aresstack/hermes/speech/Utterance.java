package com.aresstack.hermes.speech;

import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Says a text sentence by sentence with whatever computes a sentence's sound: the next sentences are computed
 * while one is playing, so a slow generator leaves no gap between them. The same order of work as
 * {@link Voice#speak(Reader)}, for voices that are not a {@link Voice}.
 */
final class Utterance {
    /** Computes the sound of one sentence as WAV. */
    @FunctionalInterface
    interface Sound {
        byte[] of(String sentence) throws Exception;
    }

    /** Plays one WAV and returns when it has been played. */
    @FunctionalInterface
    interface Player {
        void play(byte[] wav) throws Exception;
    }

    static final Player LOUDSPEAKER = wav -> Loudspeaker.play(Loudspeaker.loud(wav));

    private Utterance() {
    }

    /** Whoever follows the sound is a guest: the voice goes on whatever happens there. */
    static void begins(Sounding sounding, String sentence, byte[] wav) {
        if (sounding == null) return;
        try {
            sounding.begins(sentence, wav);
        } catch (RuntimeException nobodyListens) {
            // The voice goes on.
        }
    }

    static void ends(Sounding sounding) {
        if (sounding == null) return;
        try {
            sounding.ends();
        } catch (RuntimeException nobodyListens) {
            // The voice goes on.
        }
    }

    static String speak(String text, Sound sound, Player player) throws Exception {
        return speak(new java.io.StringReader(text == null ? "" : text), sound, player);
    }

    /**
     * @param arriving text that may still be written; every sentence is spoken once it is complete
     * @return a line about what was spoken
     * @throws IllegalArgumentException when there was no text
     */
    static String speak(Reader arriving, Sound sound, Player player) throws Exception {
        return speak(arriving, sound, player, (Sounding) null);
    }

    /** One sentence on its way to the loudspeaker: as it was written, and its sound once computed. */
    private record Piece(String sentence, Future<byte[]> sound) {
    }

    /**
     * As above; {@code saying} is told every sentence, as it was written, at the moment it starts to play.
     */
    static String speak(Reader arriving, Sound sound, Player player, java.util.function.Consumer<String> saying)
            throws Exception {
        return speak(arriving, sound, player, Sounding.of(saying));
    }

    /** As above; {@code sounding} is told when the sound of every sentence begins and ends. */
    static String speak(Reader arriving, Sound sound, Player player, Sounding sounding) throws Exception {
        long started = System.nanoTime();
        ExecutorService ahead = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "hermes-generator-ahead");
            thread.setDaemon(true);
            return thread;
        });
        BlockingQueue<Piece> computed = new LinkedBlockingQueue<>();
        Piece end = new Piece("", CompletableFuture.completedFuture(new byte[0]));
        AtomicReference<Exception> failure = new AtomicReference<>();
        // Somebody silenced the loudspeaker, e.g. because the user began to speak: the rest is not said.
        int stops = Loudspeaker.stops();
        Thread playing = new Thread(() -> {
            try {
                while (true) {
                    Piece next = computed.take();
                    if (next == end) return;
                    if (Loudspeaker.stops() != stops) continue;
                    byte[] wav = next.sound().get();
                    if (Loudspeaker.stops() != stops) continue;
                    begins(sounding, next.sentence(), wav);
                    try {
                        player.play(wav);
                    } finally {
                        ends(sounding);
                    }
                }
            } catch (ExecutionException failed) {
                failure.set(failed.getCause() instanceof Exception cause ? cause : failed);
            } catch (Exception failed) {
                failure.set(failed);
            }
        }, "hermes-generator-stream");
        playing.setDaemon(true);
        playing.start();
        int spoken = 0;
        try {
            StringBuilder waiting = new StringBuilder();
            char[] chunk = new char[512];
            int read;
            while (failure.get() == null && Loudspeaker.stops() == stops && (read = arriving.read(chunk)) >= 0) {
                waiting.append(chunk, 0, read);
                for (String sentence : Voice.complete(waiting)) {
                    computed.add(new Piece(sentence, ahead.submit(() -> sound.of(sentence))));
                    spoken++;
                }
            }
            if (Loudspeaker.stops() != stops) waiting.setLength(0);
            List<String> rest = Voice.sentences(waiting.toString());
            for (String sentence : rest) {
                computed.add(new Piece(sentence, ahead.submit(() -> sound.of(sentence))));
                spoken++;
            }
        } catch (IOException brokenOff) {
            // The writer went away, e.g. because its user hung up: not one more word.
            computed.clear();
            Loudspeaker.stop();
            throw brokenOff;
        } finally {
            computed.add(end);
            playing.join();
            ahead.shutdownNow();
        }
        if (failure.get() != null) throw failure.get();
        if (Loudspeaker.stops() != stops) return "Unterbrochen nach " + Ear.seconds((System.nanoTime() - started) / 1e9);
        if (spoken == 0) throw new IllegalArgumentException("Kein Text zum Sprechen.");
        return String.format(Locale.ROOT, "Gesprochen: %d %s, %.1f s", spoken, spoken == 1 ? "Satz" : "Sätze",
                (System.nanoTime() - started) / 1e9);
    }
}
