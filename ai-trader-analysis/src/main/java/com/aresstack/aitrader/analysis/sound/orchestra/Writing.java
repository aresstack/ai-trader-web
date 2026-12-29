package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.Tonality;

import java.util.ArrayList;
import java.util.List;

/**
 * The fixed sentences of the piece: the walk through the time levels, the ending of a phrase and the
 * overture. Each is written from figures of the market by one rule, so that the same situation always
 * gives the same sentence.
 */
public final class Writing {
    /** From one member of the level sentence to the next. */
    static final int MEMBER = 950;
    /** The overture has at most this many notes, and a doubling of the price is this many steps: an octave. */
    static final int OVERTURE_POINTS = 28;
    /** Fewer daily closes than this are no long course. */
    static final int OVERTURE_FEWEST = 60;
    static final int STEPS_PER_DOUBLING = 5;
    /** The running leg of the long course began where the price last turned by this much, in logarithms. */
    static final double TURN = 0.12;

    private Writing() {
    }

    /**
     * The seam of the piece: once through the time levels from long to short, from low to high. Each level
     * is one chord on the home note with the third its direction asks for: rising major, falling minor, and
     * no third where the level has no direction. Where the indicators of a level speak against its course,
     * the witness answers once at the end, two notes against the member, in that level's register.
     */
    public static Sentence levels(Levels levels) {
        List<Tone> tones = new ArrayList<>();
        int at = 0, member = 0;
        for (Levels.Level level : levels.levels()) {
            Tonality tonality = level.direction().tonality();
            int third = tonality == Tonality.MAJOR ? 4 : tonality == Tonality.MINOR ? 3 : -1;
            int[] chord = switch (level.span()) {
                case YEARS -> new int[]{36, 43, third < 0 ? 48 : 48 + third};
                case MONTHS -> new int[]{48, 55, third < 0 ? 60 : 60 + third};
                case WEEKS -> new int[]{55, 60, third < 0 ? 67 : 60 + third};
                case NOW -> new int[]{60, 67, third < 0 ? 72 : 72 + third};
            };
            for (int note : chord) tones.add(new Tone(Track.LEVELS, at, note, 62 + 4 * member, MEMBER));
            at += MEMBER;
            member++;
        }
        Levels.Contradiction against = levels.contradiction();
        if (against != null) {
            int centre = switch (against.span()) {
                case YEARS -> 60;
                case MONTHS -> 60;
                case WEEKS -> 72;
                case NOW -> 72;
            };
            // Months and now sit a third higher than years and weeks, so that all four registers differ.
            int lift = against.span() == Levels.Span.MONTHS || against.span() == Levels.Span.NOW ? 2 : 0;
            int from = against.witness() == Direction.UP ? lift : lift + 1, to = against.witness() == Direction.UP ? lift + 1 : lift;
            Tonality scale = against.witness().tonality();
            tones.add(new Tone(Track.WITNESS, at + 150, Voicing.pitch(scale, from, centre), 68, 300));
            tones.add(new Tone(Track.WITNESS, at + 450, Voicing.pitch(scale, to, centre), 68, 450));
        }
        return new Sentence("levels " + levels.signature(), tones);
    }

    /**
     * How a phrase ends says where the price stands. At home: the full home chord under the last note. Away
     * or on old ground: an open fifth on the fifth note, which does not rest. Without ground: two high notes
     * and no bass. Where nothing is known nothing sounds.
     */
    public static Sentence ending(Home.State state, Tonality tonality, int lastPitch) {
        List<Tone> tones = new ArrayList<>();
        switch (state) {
            case HOME -> {
                tones.add(new Tone(Track.HOME, 0, 48, 72, 1700));
                // The two notes of the home triad next below the melody's last note, as Pärt's second voice takes them.
                int found = 0;
                for (int pitch = Math.min(lastPitch - 1, 79); pitch > 48 && found < 2; pitch--) {
                    for (int member : Voicing.triad(tonality)) {
                        if (Math.floorMod(pitch, 12) == member) {
                            tones.add(new Tone(Track.HOME, 0, pitch, 64 - 4 * found, 1700));
                            found++;
                        }
                    }
                }
            }
            case AWAY, OLD_GROUND -> {
                tones.add(new Tone(Track.HOME, 0, 43, 70, 1700));
                tones.add(new Tone(Track.HOME, 0, 50, 62, 1700));
            }
            case FLOATING -> {
                tones.add(new Tone(Track.HOME, 0, 74, 58, 1500));
                tones.add(new Tone(Track.HOME, 0, 81, 52, 1500));
            }
            default -> {
            }
        }
        return new Sentence("ending " + state.name().toLowerCase(), tones);
    }

    /**
     * The overture: the long course of the share in time-lapse, on its lead instrument. Pitch is the price
     * on a logarithmic scale, a doubling an octave, counted from the first price; a note sounds where the
     * course reaches another step. Under the last note the home voice holds, the longer the longer the
     * running leg of the course has lasted: one second under a month, one and a half up to six months, two beyond.
     *
     * @param daily daily closes of closed days, oldest first
     * @param step  milliseconds from one note to the next
     */
    public static Sentence overture(double[] daily, Tonality tonality, int step) {
        if (daily.length < OVERTURE_FEWEST) return Sentence.empty("overture");
        List<Tone> tones = new ArrayList<>();
        int points = Math.min(OVERTURE_POINTS, daily.length), at = 0, last = Integer.MIN_VALUE;
        for (int i = 0; i < points; i++) {
            double price = daily[(int) Math.round((daily.length - 1) * (i / (double) (points - 1)))];
            int reached = (int) Math.round(Math.log(price / daily[0]) / Math.log(2) * STEPS_PER_DOUBLING);
            reached = Math.max(-2 * STEPS_PER_DOUBLING, Math.min(2 * STEPS_PER_DOUBLING, reached));
            if (reached == last) continue;
            last = reached;
            tones.add(new Tone(Track.LEAD, at, Voicing.pitch(tonality, reached, 60), 84, step + 220));
            at += step;
        }
        int days = legDays(daily), hold = days < 21 ? 1000 : days <= 126 ? 1500 : Voicing.LONGEST;
        // The plucked colours could not carry the length: the home voice holds the same note an octave lower.
        int closing = Voicing.pitch(tonality, last, 60);
        tones.add(new Tone(Track.LEAD, at, closing, 80, hold));
        tones.add(new Tone(Track.HOME, at, closing - 12, 70, hold));
        return new Sentence("overture", tones);
    }

    /** Trading days since the course last turned by {@link #TURN}: how long its running leg has lasted. */
    static int legDays(double[] daily) {
        int extreme = 0, direction = 0, turnedAt = 0;
        for (int i = 1; i < daily.length; i++) {
            double move = Math.log(daily[i] / daily[extreme]);
            if (direction >= 0 && move > 0 || direction <= 0 && move < 0) {
                if (direction == 0 && Math.abs(move) < TURN) continue;
                direction = move > 0 ? 1 : -1;
                extreme = i;
            } else if (Math.abs(move) >= TURN) {
                turnedAt = extreme;
                direction = -direction;
                extreme = i;
            }
        }
        return daily.length - 1 - turnedAt;
    }
}
