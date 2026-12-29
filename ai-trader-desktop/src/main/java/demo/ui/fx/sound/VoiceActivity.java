package demo.ui.fx.sound;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Whether the spoken conversation with an advisor is using ear or mouth right now. Whatever else makes sound
 * asks here, so that it steps back while an advisor speaks or a call is running, and is silent while the
 * microphone is open for a dictation (the microphone would hear it).
 */
public final class VoiceActivity {
    private static final VoiceActivity INSTANCE = new VoiceActivity();

    private final AtomicInteger speaking = new AtomicInteger();
    private final AtomicInteger listening = new AtomicInteger();
    private final AtomicInteger conversing = new AtomicInteger();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** The application's conversation. */
    public static VoiceActivity get() {
        return INSTANCE;
    }

    public boolean speaking() {
        return speaking.get() > 0;
    }

    public boolean listening() {
        return listening.get() > 0;
    }

    /** Whether a call is waiting for the user's turn with the microphone open all the time. */
    public boolean conversing() {
        return conversing.get() > 0;
    }

    /**
     * A call begins to wait for the user's turn. Its microphone stays open for the whole call and takes only the
     * user's own words, so other sound steps back for it instead of falling silent.
     */
    public Runnable beginConversing() {
        return begin(conversing);
    }

    /** An advisor begins to speak; the returned handle says that it has ended and counts only once. */
    public Runnable beginSpeaking() {
        return begin(speaking);
    }

    /** The microphone opens; the returned handle says that it has closed and counts only once. */
    public Runnable beginListening() {
        return begin(listening);
    }

    /** Tells the listener at every beginning and end, on the thread that speaks or listens. */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private Runnable begin(AtomicInteger counter) {
        counter.incrementAndGet();
        changed();
        java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (ended.compareAndSet(false, true)) {
                counter.decrementAndGet();
                changed();
            }
        };
    }

    private void changed() {
        for (Runnable listener : listeners) listener.run();
    }
}
