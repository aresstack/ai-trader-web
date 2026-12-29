package com.aresstack.hermes.speech;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * One user's turn in a conversation in which the microphone stays open: the user may begin whenever they like,
 * also in the middle of Hermes's sentence, and Hermes then falls silent. Without a tone, and without taking every
 * noise for a turn: what stops the voice is words, and not its own (see {@link Interruption}).
 *
 * <p>The recording thread hands every frame to {@link #accept}; a second thread reads the growing recording
 * again and again, for the look at the words while the voice sounds and for the preview while the user
 * speaks. Only the recogniser on the graphics card is fast enough for that second thread. Without it the user
 * cannot interrupt a sentence, only speak when Hermes is silent.</p>
 */
final class OpenListening implements AutoCloseable {
    /** Recognises a recording of 16 kHz mono. */
    @FunctionalInterface
    interface Recogniser {
        String recognise(float[] audio) throws Exception;
    }

    /** New sound a further reading needs, in samples at 16 kHz: a third of a second. */
    private static final int STEP = Ear.RATE / 3;

    private final OpenGate gate;
    private final Take take;
    private final OwnVoice own;
    private final Recogniser whole;
    private final Consumer<String> soFar;
    private final Consumer<String> interrupting;
    private final Thread reader;
    private final Object telling = new Object();
    private final java.util.function.BooleanSupplier muted;
    /** Counts the frames that arrived muted, so a reading that began before one of them is thrown away. */
    private volatile int deafFrames;
    private volatile boolean closed;
    private boolean told;
    private boolean shownSomething;
    private String text = "";
    private String note = "";

    /**
     * @param fast         reads the recording while it grows, or null when no recogniser is fast enough
     * @param whole        recognises the finished turn
     * @param soFar        hears what has been understood of the turn so far, each call replacing the one before; or null
     * @param interrupting told once, when the user takes the word while Hermes has it: the sentence the voice was
     *                     cut off in, empty when it had not begun to speak; or null
     */
    OpenListening(OpenGate gate, Take take, OwnVoice own, Recogniser fast, Recogniser whole, Consumer<String> soFar,
                  Consumer<String> interrupting, int restMillis) {
        this(gate, take, own, fast, whole, soFar, interrupting, restMillis, () -> false);
    }

    /**
     * @param muted whether the microphone is muted right now: then nothing of it is read, what had begun before
     *              is thrown away, the voice goes on speaking, and nobody is being waited for
     */
    OpenListening(OpenGate gate, Take take, OwnVoice own, Recogniser fast, Recogniser whole, Consumer<String> soFar,
                  Consumer<String> interrupting, int restMillis, java.util.function.BooleanSupplier muted) {
        this.muted = muted;
        this.gate = gate;
        this.take = take;
        this.own = own;
        this.whole = whole;
        this.soFar = soFar;
        this.interrupting = interrupting;
        reader = fast == null ? null : new Thread(() -> read(fast, restMillis), "hermes-open-ear");
        if (reader != null) {
            reader.setDaemon(true);
            reader.start();
        }
    }

    private void read(Recogniser fast, int restMillis) {
        int read = 0;
        String last = "";
        Interruption.Readings readings = new Interruption.Readings();
        try {
            while (!closed) {
                Thread.sleep(restMillis);
                if (closed) return;
                if (muted.getAsBoolean()) {
                    read = 0;
                    last = "";
                    readings = new Interruption.Readings();
                    continue;
                }
                int deafBefore = deafFrames;
                boolean turn = gate.started();
                if (!turn && !gate.worthALook()) {
                    read = 0;
                    continue;
                }
                float[] recording = take.soFar();
                // While waiting the recording is a window that moves, so it is read anew every time.
                if (turn && recording.length < read) read = 0;
                if (turn && recording.length - read < STEP) continue;
                read = recording.length;
                String heard = LiveText.shown(fast.recognise(recording));
                if (closed || heard.isEmpty()) continue;
                // Muted while this was being read: it was not meant for Hermes.
                if (deaf(deafBefore)) continue;
                String said = own.recent();
                boolean ownInIt = !gate.started() || gate.overOwnVoice() || own.sounding();
                if (!gate.started()) {
                    // The voice is sounding: is somebody talking into it, with words of their own?
                    if (!gate.worthALook() || !readings.next(heard, said).interrupts()) continue;
                    synchronized (telling) {
                        if (deaf(deafBefore)) continue;
                        gate.bargeIn();
                        interrupt();
                    }
                    last = "";
                }
                String shown = ownInIt ? Interruption.withoutOwn(heard, said) : heard;
                if (shown.isEmpty() || shown.equals(last)) continue;
                synchronized (telling) {
                    if (closed) return;
                    if (deaf(deafBefore)) continue;
                    // Hermes has the word and this is no reason to take it away: nothing is shown for it either.
                    if (own.busy() && !told && !Interruption.of(shown, ownInIt ? said : "").interrupts()) continue;
                    if (own.busy()) interrupt();
                    last = shown;
                    shownSomething = true;
                    if (soFar != null) soFar.accept(shown);
                }
            }
        } catch (InterruptedException ended) {
            // The turn is over.
        } catch (Exception failed) {
            // No look at the words and no preview then; the finished turn is still recognised.
        }
    }

    private boolean deaf(int deafBefore) {
        return muted.getAsBoolean() || deafFrames != deafBefore;
    }

    /** Hermes falls silent, and whoever asked is told once that the user has taken the word. */
    private void interrupt() {
        synchronized (telling) {
            String sentence = own.cut();
            if (told) return;
            told = true;
            if (interrupting != null) {
                try {
                    interrupting.accept(sentence);
                } catch (RuntimeException nobodyListens) {
                    // The turn is recorded all the same.
                }
            }
        }
    }

    /**
     * The next frame, after its samples were added to the recording.
     *
     * @return false when listening is over: {@link #text} then says what the user said
     */
    boolean accept(double level, int frameMillis) throws Exception {
        if (muted.getAsBoolean() && !gate.endedByHand()) {
            // Nothing of the microphone counts, also not what had begun just before; the voice keeps the word.
            synchronized (telling) {
                deafFrames++;
                gate.deaf();
                take.clear();
                if (soFar != null && shownSomething) soFar.accept("");
                shownSomething = false;
            }
            return true;
        }
        SpeechGate.Verdict verdict = gate.accept(level, frameMillis, own.sounding(), own.busy());
        if (!gate.started()) take.keepLast(gate.keepMillis());
        if (verdict == SpeechGate.Verdict.CONTINUE) return true;
        if (verdict == SpeechGate.Verdict.SILENT) {
            note = String.format(Locale.GERMANY, "Niemand hat gesprochen; lautester Moment %.4f, als Sprache zählt "
                    + "erst über %.4f.", gate.loudest(), gate.threshold());
            return false;
        }
        String said = own.recent();
        boolean ownInIt = gate.overOwnVoice() || own.sounding();
        String heard = LiveText.shown(whole.recognise(take.soFar()));
        if (ownInIt) heard = Interruption.withoutOwn(heard, said);
        boolean byHand = gate.endedByHand();
        synchronized (telling) {
            if (!byHand && (heard.isBlank() || own.busy() && !told
                    && !Interruption.of(heard, ownInIt ? said : "").interrupts())) {
                // A noise, or somebody listening along while Hermes has the word: no turn. Listening goes on.
                gate.again();
                take.clear();
                return true;
            }
            if (own.busy() && !heard.isBlank()) interrupt();
            text = heard;
            closed = true;
        }
        return false;
    }

    /** What the user said in their turn; empty when nobody spoke. */
    String text() {
        return text;
    }

    /** Why nothing was heard, when nothing was. */
    String note() {
        return note;
    }

    /** Ends the readings and waits for one that is running, so nothing is told after this returns. */
    @Override
    public void close() {
        closed = true;
        if (reader == null) return;
        reader.interrupt();
        try {
            reader.join(5_000);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
