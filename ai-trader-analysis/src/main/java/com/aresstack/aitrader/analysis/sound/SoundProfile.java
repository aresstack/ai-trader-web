package com.aresstack.aitrader.analysis.sound;

import java.util.Map;

/**
 * How the market music sounds: everything that is a matter of taste in one place, so that the sound can be
 * changed without touching the rules that turn prices into notes. Pitches are MIDI note numbers, instruments
 * General MIDI program numbers counted from 0, loudness values MIDI values from 0 to 127.
 *
 * @param centre          the note the melody starts on with every new candle
 * @param scales          per tonality the five notes of the scale as semitones above the centre's note name;
 *                        five in each, so that a change of tonality never changes how far a step is
 * @param chords          per tonality the held chord of the strings
 * @param stepsPerRange   how many scale steps the usual range of one candle spans
 * @param hysteresis      how far, in steps, the price must go past the border between two notes before the
 *                        note changes; keeps a price that sits on a border from trilling
 * @param melodyProgram   instrument of the melody
 * @param chordProgram    instrument of the held chord
 * @param markProgram     instrument of the quiet note that marks a new candle
 * @param melodyVelocity  how hard a melody note is struck on a quiet market
 * @param melodyUnrest    what is added to that on a restless market
 * @param melodyJump      what is added for a note two or more steps away from the one before
 * @param chordFloor      loudness of the chord on a still market; 0, a still market has no background
 * @param chordUnrest     what is added to that on a fully restless market
 * @param markVelocity    how hard the mark of a new candle is struck
 * @param spokenShare     share of the channel volume that stays while an advisor speaks or a call runs, 0 to 1;
 *                        the ear hears 0.6 as roughly half as loud
 */
public record SoundProfile(int centre, Map<Tonality, int[]> scales, Map<Tonality, int[]> chords,
                           double stepsPerRange, double hysteresis,
                           int melodyProgram, int chordProgram, int markProgram,
                           int melodyVelocity, int melodyUnrest, int melodyJump,
                           int chordFloor, int chordUnrest, int markVelocity, double spokenShare) {
    public SoundProfile {
        for (Tonality tonality : Tonality.values()) {
            int[] scale = scales.get(tonality);
            if (scale == null || scale.length != 5) throw new IllegalArgumentException("Five notes per scale: " + tonality);
            if (chords.get(tonality) == null) throw new IllegalArgumentException("No chord: " + tonality);
        }
        if (stepsPerRange <= 0 || hysteresis < 0) throw new IllegalArgumentException("Steps and hysteresis");
    }

    /**
     * The sound of the listening sample "kerze-live-v2": electric piano over quiet strings in C, a harp note
     * for a new candle. Minor is thoughtful and calm, major confident without cheering.
     */
    public static SoundProfile calm() {
        return new SoundProfile(72,
                Map.of(Tonality.NEUTRAL, new int[]{0, 2, 5, 7, 9},
                        Tonality.MAJOR, new int[]{0, 2, 4, 7, 9},
                        Tonality.MINOR, new int[]{0, 3, 5, 7, 10}),
                Map.of(Tonality.NEUTRAL, new int[]{36, 43, 50, 55, 62},
                        Tonality.MAJOR, new int[]{36, 43, 52, 55, 64},
                        Tonality.MINOR, new int[]{36, 43, 51, 58, 63}),
                5, 0.35, 4, 48, 46, 46, 16, 10, 0, 92, 38, 0.6);
    }

    /** The pitch that many scale steps away from the centre. */
    public int pitch(int step, Tonality tonality) {
        int[] scale = scales.get(tonality);
        return Math.max(0, Math.min(127, centre + 12 * Math.floorDiv(step, 5) + scale[Math.floorMod(step, 5)]));
    }
}
