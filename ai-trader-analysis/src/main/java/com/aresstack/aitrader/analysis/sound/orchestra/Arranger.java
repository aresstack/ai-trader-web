package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Keeps the piece sparse and in order: one sentence at a time with a pause between, the weightier one
 * first, nothing said twice in a row, and what has waited too long is dropped instead of being said late.
 * Times are milliseconds on the player's own clock.
 */
public final class Arranger {
    /** The pause between two sentences. */
    static final int BETWEEN = 3000;

    private record Waiting(Sentence sentence, String key, int weight, long since, long staleAfter, long repeatAfter) {
    }

    private final List<Waiting> queue = new ArrayList<>();
    private final Map<String, Long> played = new HashMap<>();
    private long busyUntil;

    /**
     * @param key         names what is said; an equal key is not played again within {@code repeatAfter}
     * @param weight      the higher goes first
     * @param staleAfter  milliseconds after which it is no longer worth saying
     * @param repeatAfter milliseconds after which the same thing may be said again
     */
    public synchronized void offer(Sentence sentence, String key, int weight, long now, long staleAfter, long repeatAfter) {
        if (sentence == null || sentence.isEmpty()) return;
        Long before = played.get(key);
        if (before != null && now - before < repeatAfter) return;
        // A newer sentence of the same key replaces the one still waiting.
        queue.removeIf(waiting -> waiting.key().equals(key));
        queue.add(new Waiting(sentence, key, weight, now, staleAfter, repeatAfter));
    }

    /** The sentence to begin now; null while one is sounding, in the pause after it, or when nothing waits. */
    public synchronized Sentence next(long now) {
        for (Iterator<Waiting> each = queue.iterator(); each.hasNext(); ) {
            Waiting waiting = each.next();
            if (now - waiting.since() > waiting.staleAfter()) each.remove();
        }
        if (now < busyUntil || queue.isEmpty()) return null;
        Waiting first = queue.getFirst();
        for (Waiting waiting : queue) if (waiting.weight() > first.weight()) first = waiting;
        queue.remove(first);
        played.put(first.key(), now);
        busyUntil = now + first.sentence().length() + BETWEEN;
        return first.sentence();
    }

    /** Whether a sentence is sounding. */
    public synchronized boolean sounding(long now) {
        return now < busyUntil - BETWEEN;
    }

    /** Whether a sentence is sounding or waiting. */
    public synchronized boolean busy(long now) {
        return now < busyUntil || !queue.isEmpty();
    }

    public synchronized void reset() {
        queue.clear();
        played.clear();
        busyUntil = 0;
    }
}
