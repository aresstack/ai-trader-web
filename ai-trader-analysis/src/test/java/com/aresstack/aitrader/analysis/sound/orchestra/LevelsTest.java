package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.Tonality;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LevelsTest {
    /** Eight years up, the last weeks down. */
    private static double[] upThenPullBack() {
        double[] closes = Courses.closes(Courses.candles(2000, 86_400, 0, Courses.rising(40, 0.0005)));
        for (int i = 0; i < 30; i++) closes[1970 + i] = closes[1969] * Math.exp(-0.006 * (i + 1));
        return closes;
    }

    @Test void everyLevelHasTheDirectionOfItsOwnCourse() {
        double[] chart = Courses.closes(Courses.candles(100, 60, 0, i -> 100 - 0.05 * i));
        Levels levels = Levels.of(upThenPullBack(), Direction.DOWN, chart);
        assertEquals(List.of(Levels.Span.YEARS, Levels.Span.MONTHS, Levels.Span.WEEKS, Levels.Span.NOW),
                levels.levels().stream().map(Levels.Level::span).toList());
        assertEquals(Direction.UP, levels.levels().get(0).direction());
        assertEquals(Direction.DOWN, levels.levels().get(2).direction());
        assertEquals(Direction.DOWN, levels.levels().get(3).direction());
        assertEquals(Direction.UP, levels.longest());
    }

    @Test void aLevelThePricesDoNotReachIsLeftOut() {
        double[] halfAYear = Courses.closes(Courses.candles(130, 86_400, 0, Courses.rising(40, 0.001)));
        Levels levels = Levels.of(halfAYear, Direction.NONE, new double[0]);
        assertEquals(List.of(Levels.Span.MONTHS, Levels.Span.WEEKS, Levels.Span.NOW),
                levels.levels().stream().map(Levels.Level::span).toList());
        assertEquals(List.of(Levels.Span.NOW), Levels.of(new double[0], Direction.UP, new double[0]).levels().stream().map(Levels.Level::span).toList());
    }

    @Test void theLongestLevelWhoseIndicatorsPointAgainstItIsNamed() {
        Levels steady = Levels.of(Courses.closes(Courses.candles(2000, 86_400, 0, Courses.rising(40, 0.0005))), Direction.UP, new double[0]);
        assertNull(steady.contradiction(), "a share that runs as before has no level against itself");

        // Six years up, then two years down: over all the years the course still rises, but the averages of
        // its monthly closes have turned. The level of the years is the longest one that is spoken against.
        double[] closes = Courses.closes(Courses.candles(2000, 86_400, 0,
                i -> Courses.rising(40, 0.001).applyAsDouble(Math.min(i, 1500)) * Math.exp(-0.0008 * Math.max(0, i - 1500))));
        Levels turned = Levels.of(closes, Direction.DOWN, new double[0]);
        assertEquals(Direction.UP, turned.longest());
        assertNotNull(turned.contradiction());
        assertEquals(Levels.Span.YEARS, turned.contradiction().span());
        assertEquals(Direction.DOWN, turned.contradiction().witness());
        assertTrue(turned.signature().endsWith("!Y"), turned.signature());
    }

    @Test void theSameSituationHasTheSameSignature() {
        assertEquals(Levels.of(upThenPullBack(), Direction.DOWN, new double[0]).signature(),
                Levels.of(upThenPullBack(), Direction.DOWN, new double[0]).signature());
        assertTrue(!Levels.of(upThenPullBack(), Direction.DOWN, new double[0]).signature()
                .equals(Levels.of(upThenPullBack(), Direction.UP, new double[0]).signature()));
        assertEquals(Tonality.MAJOR, Direction.UP.tonality());
    }
}
