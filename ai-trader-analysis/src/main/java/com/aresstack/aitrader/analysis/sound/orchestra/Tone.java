package com.aresstack.aitrader.analysis.sound.orchestra;

/**
 * One note of a sentence.
 *
 * @param at       when it begins, in milliseconds after the sentence's beginning
 * @param pitch    MIDI note number
 * @param velocity how hard it is struck, 1 to 127
 * @param length   how long it is held, in milliseconds
 */
public record Tone(Track track, int at, int pitch, int velocity, int length) {
    public Tone {
        pitch = Math.max(0, Math.min(127, pitch));
        velocity = Math.max(1, Math.min(127, velocity));
        at = Math.max(0, at);
        length = Math.max(50, length);
    }

    Tone shifted(int millis) {
        return new Tone(track, at + millis, pitch, velocity, length);
    }
}
