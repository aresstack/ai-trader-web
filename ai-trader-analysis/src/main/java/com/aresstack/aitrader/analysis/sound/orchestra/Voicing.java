package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.SoundProfile;
import com.aresstack.aitrader.analysis.sound.Tonality;

/**
 * How the tracks sound: everything that is a matter of taste in one place, as {@link SoundProfile} holds it
 * for the melody. Instruments are General MIDI program numbers counted from 0, pitches MIDI note numbers.
 * Everything is in C, as the melody is, so that whatever meets fits together.
 */
public final class Voicing {
    /** Warm pad, low: a resting pole. */
    public static final int HOME_PROGRAM = 89;
    /** String ensemble: carries harmonies without pushing forward. */
    public static final int LEVELS_PROGRAM = 48;
    /** Flute, high and short: the answers. */
    public static final int WITNESS_PROGRAM = 73;
    /** Koto: a clear plucked contour for motifs of several steps. */
    public static final int FORMATION_PROGRAM = 107;
    /** Woodblock: a dry knock, apart from everything that is held. */
    public static final int THRESHOLD_PROGRAM = 115;

    /** The pause between the parts of one sentence. */
    public static final int PAUSE = 300;
    /** The lowest note of the home voice; under an event it is the body that volume gives. */
    public static final int GROUND = 36;
    /** No held sound lasts longer than this. */
    public static final int LONGEST = 2000;

    private static final SoundProfile PROFILE = SoundProfile.calm();

    private Voicing() {
    }

    /** The note that many steps of the tonality's five-note scale away from a centre; the centre is a C. */
    public static int pitch(Tonality tonality, int step, int centre) {
        int[] scale = PROFILE.scales().get(tonality);
        return Math.max(0, Math.min(127, centre + 12 * Math.floorDiv(step, 5) + scale[Math.floorMod(step, 5)]));
    }

    /** The home triad as semitones above C: with the third the direction asks for, without one where there is none. */
    public static int[] triad(Tonality tonality) {
        return tonality == Tonality.MAJOR ? new int[]{0, 4, 7} : tonality == Tonality.MINOR ? new int[]{0, 3, 7} : new int[]{0, 7};
    }
}
