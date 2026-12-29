package com.aresstack.hermes.speech;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * What Hermes itself is saying on the loudspeakers right now. The ear needs it while it listens during an
 * utterance: the microphone hears the loudspeakers too, and only by knowing its own words can Hermes tell them
 * from the user's.
 */
public final class OwnVoice {
    /** How long the room and the sound card still carry the voice after its last sample was handed over. */
    static final long TAIL_NANOS = 400_000_000L;
    /** How long a sentence still counts as possibly in the ear's recording after the next one began. */
    static final long RECENT_NANOS = 6_000_000_000L;

    /**
     * How long what the voice said is still held against what the microphone hears. The first real conversation
     * showed whole sentences of an answer arriving as the user's turn seconds after the voice was thought to be
     * over, so the ear compares with far more than what should be sounding by the clock.
     */
    static final long LATELY_NANOS = 120_000_000_000L;
    /** How long after an utterance its sound is still expected in a recording that begins now. */
    static final long LINGER_NANOS = 30_000_000_000L;

    private record Said(String sentence, long at) {
    }

    private final Deque<Said> history = new ArrayDeque<>();

    private final LongSupplier clock;
    private final Runnable silence;
    private final Deque<Said> said = new ArrayDeque<>();
    private boolean uttering;
    private boolean sounded;
    private long quietSince;
    private boolean everSpoke;

    public OwnVoice() {
        this(System::nanoTime, Loudspeaker::stop);
    }

    /** @param silence makes the loudspeaker fall silent in the middle of the sound */
    OwnVoice(LongSupplier clock, Runnable silence) {
        this.clock = clock;
        this.silence = silence;
    }

    /** An utterance begins; its text may still be on its way, so nothing sounds yet. */
    synchronized void begins() {
        uttering = true;
        sounded = false;
    }

    /** This sentence starts to sound. */
    synchronized void saying(String sentence) {
        long now = clock.getAsLong();
        sounded = true;
        everSpoke = true;
        said.addLast(new Said(sentence == null ? "" : sentence, now));
        history.addLast(new Said(sentence == null ? "" : sentence, now));
        while (history.size() > 80 || !history.isEmpty() && now - history.peekFirst().at() > LATELY_NANOS) {
            history.removeFirst();
        }
        // A sentence may still be in the ear's recording for some seconds after the next one began.
        while (said.size() > 3 && now - said.peekFirst().at() > RECENT_NANOS) said.removeFirst();
    }

    /** The utterance is over or was broken off. */
    synchronized void ends() {
        uttering = false;
        quietSince = clock.getAsLong();
    }

    /** Whether the microphone may be hearing the voice: while it speaks and a moment after. */
    public synchronized boolean sounding() {
        if (uttering && sounded) return true;
        return everSpoke && clock.getAsLong() - quietSince < TAIL_NANOS;
    }

    /** An utterance is running, though its first word may not have sounded yet: Hermes has the word. */
    public synchronized boolean busy() {
        return uttering;
    }

    /** The sentences that may be in a recording of the last seconds, oldest first, as they were written. */
    public synchronized String recent() {
        StringBuilder text = new StringBuilder();
        for (Said one : said) text.append(one.sentence()).append(' ');
        return text.toString().strip();
    }

    /** Everything the voice said in the last two minutes, oldest first: what an echo in the microphone may be of. */
    public synchronized String lately() {
        long now = clock.getAsLong();
        StringBuilder text = new StringBuilder();
        for (Said one : history) if (now - one.at() <= LATELY_NANOS) text.append(one.sentence()).append(' ');
        return text.toString().strip();
    }

    /** Whether the voice spoke so lately that a recording may still hold it, whatever the clock says. */
    public synchronized boolean spokeLately() {
        if (uttering && sounded) return true;
        return everSpoke && clock.getAsLong() - quietSince < LINGER_NANOS;
    }

    /** The sentence that is sounding, or that sounded last; empty when nothing was said yet. */
    public synchronized String current() {
        return said.isEmpty() ? "" : said.peekLast().sentence();
    }

    /**
     * The user is speaking: the voice falls silent at once and says nothing more of this utterance.
     *
     * @return the sentence it was cut off in
     */
    public String cut() {
        String sentence;
        synchronized (this) {
            sentence = uttering && sounded ? current() : "";
        }
        silence.run();
        return sentence;
    }
}
