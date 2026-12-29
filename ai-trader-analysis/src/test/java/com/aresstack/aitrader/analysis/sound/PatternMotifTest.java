package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.sound.PatternMotif.Family;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The motifs of the pattern families and the places at which a candlestick pattern counts. */
class PatternMotifTest {
    @Test void everyFormationAndCandlePatternHasAFamilyAndTheTrendChannelNone() {
        for (PatternKind kind : PatternKind.values()) {
            assertEquals(kind.category() != PatternCategory.TREND, PatternMotif.family(kind).isPresent(), kind.name());
        }
        assertEquals(Family.TOP, PatternMotif.family(PatternKind.HEAD_AND_SHOULDERS).orElseThrow());
        assertEquals(Family.BOTTOM, PatternMotif.family(PatternKind.CUP_AND_HANDLE).orElseThrow());
        assertEquals(Family.CANDLE, PatternMotif.family(PatternKind.HAMMER).orElseThrow());
    }

    @Test void aMotifFollowsTheShapeAndALongFormationSoundsLower() {
        int[] top = PatternMotif.notes(Family.TOP, PatternDirection.BEARISH, 80);
        assertEquals(top[1], top[3], "the top is reached twice");
        assertTrue(top[4] < top[0], "and then it breaks down");
        int[] up = PatternMotif.notes(Family.NARROWING, PatternDirection.BULLISH, 80);
        int[] down = PatternMotif.notes(Family.NARROWING, PatternDirection.BEARISH, 80);
        assertTrue(up[up.length - 1] > up[0] && down[down.length - 1] < down[1], "the way out tells the direction");
        assertEquals(6, PatternMotif.notes(Family.NARROWING, PatternDirection.NEUTRAL, 80).length, "no way out, no last note");
        assertEquals(top[0] - 12, PatternMotif.notes(Family.TOP, PatternDirection.BEARISH, 300)[0]);
        assertEquals(top[0] + 12, PatternMotif.notes(Family.TOP, PatternDirection.BEARISH, 20)[0]);
        assertArrayEquals(PatternMotif.notes(Family.CANDLE, PatternDirection.BULLISH, 1), PatternMotif.notes(Family.CANDLE, PatternDirection.BULLISH, 300));
    }

    @Test void aCandleCountsOnlyAtALine() {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            candles.add(new Candle(Instant.parse("2026-01-05T09:00:00Z").plusSeconds(60L * i), BigDecimal.valueOf(100),
                    BigDecimal.valueOf(100.5), BigDecimal.valueOf(99.5), BigDecimal.valueOf(100), 1));
        }
        assertFalse(PatternMotif.atLevel(candles, 29, List.of(), List.of()), "nothing drawn, nothing to stand at");
        assertTrue(PatternMotif.atLevel(candles, 29, List.of(average(100.2)), List.of()), "the average runs through the candle");
        assertTrue(PatternMotif.atLevel(candles, 29, List.of(average(100.58)), List.of()), "just above the high still counts");
        assertFalse(PatternMotif.atLevel(candles, 29, List.of(average(103)), List.of()));
        PatternMatch formation = new PatternMatch(PatternKind.DOUBLE_TOP, PatternDirection.BEARISH, 5, 20, 20, PatternMatch.Status.FORMING, -1,
                List.of(), List.of(new PatternMatch.Line(5, 99.6, 20, 99.6, PatternMatch.LineRole.TRIGGER)), "");
        assertTrue(PatternMotif.atLevel(candles, 29, List.of(), List.of(formation)), "the neckline of an open formation, drawn on");
    }

    private static IndicatorResult average(double value) {
        double[] values = new double[30];
        Arrays.fill(values, value);
        return new IndicatorResult(IndicatorSpec.of(IndicatorType.SMA), List.of(new IndicatorLine("value", "SMA", values, IndicatorLine.Style.LINE)), 0);
    }
}
