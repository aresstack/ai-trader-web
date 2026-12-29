package com.aresstack.hermes.speech;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Says what has been understood so far while a recording is still running: again and again the whole recording up
 * to now is recognised, so a later reading may correct an earlier one. It is a preview only; what counts is the
 * text recognised from the finished recording.
 *
 * <p>One reading at a time, the next one only when there is new sound, and none before the speaker has started,
 * because Whisper invents sentences for silence.</p>
 */
final class LiveText implements AutoCloseable {
    /** Recognises a recording; as {@link GpuWhisper#transcribe}. */
    @FunctionalInterface
    interface Recogniser {
        String recognise(float[] audio) throws Exception;
    }

    /** New sound a further reading needs, in samples at 16 kHz: a third of a second. */
    private static final int STEP = Ear.RATE / 3;

    private final Thread reader;
    private volatile boolean closed;

    /**
     * @param audio    the recording so far, 16 kHz mono
     * @param speaking whether the speaker has started
     * @param soFar    hears every new reading, on this object's own thread
     * @param restMillis pause between two readings
     */
    LiveText(Supplier<float[]> audio, BooleanSupplier speaking, Recogniser recogniser, Consumer<String> soFar,
             int restMillis) {
        reader = new Thread(() -> {
            int read = 0;
            String last = "";
            try {
                while (!closed) {
                    Thread.sleep(restMillis);
                    if (closed || !speaking.getAsBoolean()) continue;
                    float[] recording = audio.get();
                    if (recording.length - read < STEP) continue;
                    read = recording.length;
                    String text = shown(recogniser.recognise(recording));
                    if (closed || text.isEmpty() || text.equals(last)) continue;
                    last = text;
                    soFar.accept(text);
                }
            } catch (InterruptedException ended) {
                // The recording is over.
            } catch (Exception failed) {
                // No preview then; the finished recording is still recognised, with its own way around a failure.
            }
        }, "hermes-live-text");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Whisper's remarks about sound that is not speech, such as {@code [BLANK_AUDIO]} or {@code (Musik)}, are no
     * text, also when the closing bracket was cut off.
     */
    static String shown(String text) {
        String line = text == null ? "" : text.replaceAll("\\[[^\\]]*(\\]|$)|\\([^)]*(\\)|$)", " ").replaceAll("\\s+", " ").strip();
        return line;
    }

    /** Ends the preview and waits for a reading that is running, so nothing is said after this returns. */
    @Override
    public void close() {
        closed = true;
        reader.interrupt();
        try {
            reader.join(5_000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
