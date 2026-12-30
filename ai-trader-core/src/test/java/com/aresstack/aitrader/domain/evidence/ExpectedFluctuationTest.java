package com.aresstack.aitrader.domain.evidence;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpectedFluctuationTest {
    private static final int CRASH = 300;

    /** A share that goes up and down by the same percentage every day, with other moves from one day on. */
    private static float[] share(int days, double percent, double... crash) {
        float[] close = new float[days];
        double price = 100;
        for (int i = 0; i < days; i++) {
            close[i] = (float) price;
            int since = i + 1 - CRASH;
            price *= Math.exp((since >= 0 && since < crash.length ? crash[since] : i % 2 == 0 ? percent : -percent) / 100);
        }
        return close;
    }

    @Test
    void aShareThatGoesOnAsBeforeIsExpectedTo() {
        float[] expected = ExpectedFluctuation.of(share(600, 2));
        assertTrue(Float.isNaN(expected[ExpectedFluctuation.LEAST - 1]), "too few prices for a statement");
        for (int i = ExpectedFluctuation.LEAST; i < expected.length; i++) assertEquals(0.02 * Math.sqrt(252), expected[i], 1e-3, "day " + i);
    }

    @Test
    void aCrashMakesItJumpAndThenItFadesAway() {
        float[] expected = ExpectedFluctuation.of(share(700, 1.5, -8));
        double before = expected[CRASH - 1], crash = expected[CRASH];
        assertEquals(0.238, before, 0.001);
        assertTrue(crash > before + 0.03 && crash < before + 0.05, "after the crash: " + crash);
        assertTrue(expected[CRASH + 10] < crash - 0.003 && expected[CRASH + 10] > before + 0.02, "ten days later: " + expected[CRASH + 10]);
        assertTrue(expected[CRASH + 60] < crash - 0.013, "after three months: " + expected[CRASH + 60]);
        assertEquals(before, expected[CRASH + 350], 0.002, "a year later nothing is left of it");
        for (int i = CRASH + 1; i < CRASH + 240; i++) assertTrue(expected[i] < expected[i - 1] + 1e-5, "it only gets less, day " + i);
    }

    /** One terrible day is no reason to expect many; days of turmoil are. */
    @Test
    void daysOfTurmoilCountMoreThanOneCrash() {
        double bad = ExpectedFluctuation.of(share(400, 1.5, -8))[CRASH], terrible = ExpectedFluctuation.of(share(400, 1.5, -25))[CRASH];
        assertTrue(terrible < bad + 0.07, bad + " and " + terrible);
        double turmoil = ExpectedFluctuation.of(share(400, 1.5, -8, 6, -7, 5, -9, 6, -6, 7))[CRASH + 7];
        assertTrue(turmoil > bad + 0.15, bad + " and " + turmoil);
    }

    @Test
    void itKnowsNothingOfTheDaysToCome() {
        float[] close = share(500, 1.5, -8);
        float[] whole = ExpectedFluctuation.of(close);
        for (int days : new int[] {61, CRASH, CRASH + 1, 420}) {
            assertArrayEquals(Arrays.copyOf(whole, days), ExpectedFluctuation.of(Arrays.copyOf(close, days)));
        }
    }
}
