package com.aresstack.aitrader.application.advisors;

import java.util.function.LongSupplier;

/**
 * How far a voice has got with what it was handed: follows the sentences as they begin and end to sound, and knows
 * when the last one is over. Safe to use from any thread.
 */
public final class VoiceProgress implements AdvisorVoice.Sounding {
    /**
     * So long a voice may take before the next sentence sounds, in milliseconds. A voice that skipped a sentence, or
     * never tells where it is, must not be waited for without an end.
     */
    private static final long PATIENCE = 15_000;
    /** So long a sentence takes to be spoken at most, in milliseconds per letter, for a voice that does not tell its end. */
    private static final long LETTER = 90;

    private final LongSupplier clock;
    private final StringBuilder handed = new StringBuilder();
    private int reached;
    private boolean sounding;
    private boolean told;
    private int sentence;
    private long last;

    public VoiceProgress() {
        this(() -> System.nanoTime() / 1_000_000);
    }

    /** @param clock milliseconds, from any starting point */
    VoiceProgress(LongSupplier clock) {
        this.clock = clock;
        this.last = clock.getAsLong();
    }

    /** The voice was given this to say. */
    public synchronized void handed(String piece) {
        handed.append(piece);
        last = clock.getAsLong();
    }

    /** What was handed over is not said any more: the voice was broken off. */
    public synchronized void reset() {
        reached = handed.length();
        sounding = false;
    }

    @Override public synchronized void begins(String spoken, AdvisorVoice.Sound sound) {
        String wanted = spoken == null ? "" : spoken.strip();
        int at = wanted.isEmpty() ? -1 : handed.indexOf(wanted, reached);
        if (at >= 0) reached = at + wanted.length();
        sentence = wanted.length();
        sounding = true;
        told = sound != null;
        last = clock.getAsLong();
    }

    @Override public synchronized void ends() {
        sounding = false;
        last = clock.getAsLong();
    }

    /** Whether something that was handed over has still to be heard. */
    public synchronized boolean speaking() {
        long since = clock.getAsLong() - last;
        // A voice that knows only which sentence begins says nothing when it is over.
        if (sounding) return told ? since < PATIENCE * 4 : since < sentence * LETTER + 500;
        return !handed.substring(Math.min(reached, handed.length())).isBlank() && since < PATIENCE;
    }
}
