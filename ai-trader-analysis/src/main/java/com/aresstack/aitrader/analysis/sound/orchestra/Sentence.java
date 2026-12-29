package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.ArrayList;
import java.util.List;

/**
 * A short passage that says one thing: the notes of one or several tracks with their times. Sentences are
 * played one after another, never two at once.
 *
 * @param name what it says, for the log and for tests
 */
public record Sentence(String name, List<Tone> tones) {
    public Sentence {
        tones = List.copyOf(tones);
    }

    public static Sentence empty(String name) {
        return new Sentence(name, List.of());
    }

    public boolean isEmpty() {
        return tones.isEmpty();
    }

    /** From its beginning to the end of its last note, in milliseconds. */
    public int length() {
        int end = 0;
        for (Tone tone : tones) end = Math.max(end, tone.at() + tone.length());
        return end;
    }

    /** Whether a track has notes in it. */
    public boolean uses(Track track) {
        for (Tone tone : tones) if (tone.track() == track) return true;
        return false;
    }

    /** This sentence, then after a pause the other one; an empty part adds nothing, not even the pause. */
    public Sentence then(Sentence next, int pause) {
        if (next == null || next.isEmpty()) return this;
        if (isEmpty()) return new Sentence(name, next.tones);
        List<Tone> all = new ArrayList<>(tones);
        int shift = length() + pause;
        for (Tone tone : next.tones) all.add(tone.shifted(shift));
        return new Sentence(name, all);
    }

    /** The same notes at the same time as the other's: what belongs together sounds together. */
    public Sentence with(Sentence other) {
        if (other == null || other.isEmpty()) return this;
        List<Tone> all = new ArrayList<>(tones);
        all.addAll(other.tones);
        return new Sentence(name, all);
    }
}
