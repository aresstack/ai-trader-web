package com.aresstack.aitrader.analysis.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceMelodyTest {
    private static final SoundProfile PROFILE = SoundProfile.calm();
    /** A usual candle range of 25 points makes 5 points a step. */
    private static final double RANGE = 25;

    @Test void thePriceWalksTheScaleFivePointsAStep() {
        PriceMelody melody = new PriceMelody(PROFILE);
        PriceMelody.Tone first = melody.next(26400, 1, RANGE, Tonality.MAJOR);
        assertTrue(first.strike());
        assertEquals(72, first.pitch(), "the first price is the centre, C");
        assertEquals(5.0, melody.pointsPerStep(), 1e-9);

        // C D E G A of the major pentatonic, then the C above.
        int[] expected = {74, 76, 79, 81, 84};
        for (int i = 0; i < expected.length; i++) {
            PriceMelody.Tone tone = melody.next(26400 + 5 * (i + 1), 1, RANGE, Tonality.MAJOR);
            assertTrue(tone.strike());
            assertEquals(expected[i], tone.pitch());
            assertEquals(1, tone.jump());
        }
        PriceMelody.Tone down = melody.next(26400 - 10, 1, RANGE, Tonality.MAJOR);
        assertEquals(67, down.pitch(), "two steps under C is the G below");
        assertEquals(7, down.jump());
    }

    @Test void aFallBeyondTheKeyboardCarriesOnTwoOctavesHigherAndStillFalls() {
        PriceMelody melody = new PriceMelody(PROFILE);
        melody.next(26400, 1, RANGE, Tonality.MAJOR);
        int before = 72, folds = 0;
        for (int i = 1; i <= 60; i++) {
            PriceMelody.Tone tone = melody.next(26400 - 5 * i, 1, RANGE, Tonality.MAJOR);
            assertTrue(tone.strike());
            assertTrue(tone.pitch() >= PriceMelody.LOWEST && tone.pitch() <= PriceMelody.HIGHEST, "note " + tone.pitch());
            if (tone.pitch() > before) {
                folds++;
                assertTrue(tone.pitch() - 24 < before, "the next note down, two octaves up");
            }
            before = tone.pitch();
        }
        assertEquals(5, folds, "twelve octaves of fall: three to the lowest note, then two at a time");
        // Back up it takes the same way.
        assertTrue(melody.next(26400 - 5 * 59, 1, RANGE, Tonality.MAJOR).pitch() > before);
    }

    @Test void aPriceThatStaysStrikesNothingAndAPriceOnTheBorderDoesNotTrill() {
        PriceMelody melody = new PriceMelody(PROFILE);
        melody.next(26400, 1, RANGE, Tonality.NEUTRAL);
        int struck = 0;
        // The border between C and D lies at 26402.5; the price flickers around it.
        for (double price : new double[]{26402, 26403, 26402, 26403.5, 26402, 26403, 26401.5, 26403.5}) {
            if (melody.next(price, 1, RANGE, Tonality.NEUTRAL).strike()) struck++;
        }
        assertEquals(0, struck, "0.35 of a step past the border is 26404.25");
        assertTrue(melody.next(26404.5, 1, RANGE, Tonality.NEUTRAL).strike());
        // Back down it has to pass the same border by as much.
        assertFalse(melody.next(26402, 1, RANGE, Tonality.NEUTRAL).strike());
        assertTrue(melody.next(26400.5, 1, RANGE, Tonality.NEUTRAL).strike());
    }

    @Test void aNewCandleReturnsToTheMiddleOnTheSameNoteNameWithoutStrikingANote() {
        PriceMelody melody = new PriceMelody(PROFILE);
        melody.next(26400, 1, RANGE, Tonality.MINOR);
        PriceMelody.Tone low = melody.next(26400 - 5 * 13, 1, RANGE, Tonality.MINOR);
        assertEquals(72 - 36 + 5, low.pitch(), "13 steps down in C minor pentatonic is the F nearly three octaves below");

        PriceMelody.Tone candle = melody.next(26400 - 5 * 13, 2, RANGE, Tonality.MINOR);
        assertTrue(candle.newCandle());
        assertFalse(candle.strike(), "the change of candle is not a move of the price");
        assertEquals(low.pitch() % 12, candle.pitch() % 12, "same note name");
        assertEquals(72 + 5, candle.pitch(), "in the middle register");

        // The next real step is one step from there, not three octaves away: E flat under the F.
        PriceMelody.Tone next = melody.next(26400 - 5 * 14, 2, RANGE, Tonality.MINOR);
        assertTrue(next.strike());
        assertEquals(72 + 3, next.pitch());
        assertEquals(1, next.jump());
    }

    @Test void pointsPerStepFollowTheUsualRangeAndStayFixedWithinACandle() {
        PriceMelody melody = new PriceMelody(PROFILE);
        melody.next(100, 1, 2.0, Tonality.NEUTRAL);
        assertEquals(0.4, melody.pointsPerStep(), 1e-9);
        melody.next(100.5, 1, 9.0, Tonality.NEUTRAL);
        assertEquals(0.4, melody.pointsPerStep(), 1e-9, "unchanged within the candle");
        melody.next(100.5, 2, 9.0, Tonality.NEUTRAL);
        assertEquals(1.8, melody.pointsPerStep(), 1e-9);

        PriceMelody unknown = new PriceMelody(PROFILE);
        unknown.next(50, 1, 0, Tonality.NEUTRAL);
        assertEquals(0.01, unknown.pointsPerStep(), 1e-9, "without candles: two hundredths of a per cent");
    }

    @Test void aChangeOfScaleReStrikesOnlyANoteThatChangesWithIt() {
        PriceMelody melody = new PriceMelody(PROFILE);
        melody.next(26400, 1, RANGE, Tonality.NEUTRAL);
        assertFalse(melody.next(26400, 1, RANGE, Tonality.MINOR).strike(), "C is C in every scale");
        melody.next(26405, 1, RANGE, Tonality.MINOR);
        PriceMelody.Tone major = melody.next(26405, 1, RANGE, Tonality.MAJOR);
        assertTrue(major.strike(), "the second step is E flat in minor and D in major");
        assertEquals(74, major.pitch());
        assertEquals(0, major.jump());
    }

    @Test void unrestGrowsWithTheMovesOfTheLastPrices() {
        PriceMelody quiet = new PriceMelody(PROFILE);
        PriceMelody wild = new PriceMelody(PROFILE);
        double q = 0, w = 0;
        for (int i = 0; i < 30; i++) {
            q = quiet.next(26400 + (i % 2), 1, RANGE, Tonality.NEUTRAL).unrest();
            w = wild.next(26400 + (i % 2) * 6, 1, RANGE, Tonality.NEUTRAL).unrest();
        }
        assertEquals(0, q, 1e-9, "a point back and forth is a fifth of a step");
        assertEquals(1, w, 1e-9);
    }
}
