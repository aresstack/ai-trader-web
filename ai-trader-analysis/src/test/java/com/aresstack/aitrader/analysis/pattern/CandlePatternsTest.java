package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.analysis.pattern.PatternFixtures.Trend;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.aresstack.aitrader.analysis.pattern.PatternFixtures.Trend.DOWN;
import static com.aresstack.aitrader.analysis.pattern.PatternFixtures.Trend.FLAT;
import static com.aresstack.aitrader.analysis.pattern.PatternFixtures.Trend.UP;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every candlestick pattern of issue 32 with a series that shows it and a near miss that does not. */
class CandlePatternsTest {
    private record Example(Trend trend, double[][] candles) {
    }

    private static final Map<PatternKind, Example> FOUND = new EnumMap<>(PatternKind.class);
    private static final Map<PatternKind, Example> MISSED = new EnumMap<>(PatternKind.class);

    private static double[] c(double open, double high, double low, double close) {
        return new double[] {open, high, low, close};
    }

    private static void found(PatternKind kind, Trend trend, double[]... candles) {
        FOUND.put(kind, new Example(trend, candles));
    }

    private static void missed(PatternKind kind, Trend trend, double[]... candles) {
        MISSED.put(kind, new Example(trend, candles));
    }

    private static final double[] LONG_BLACK = c(100, 100.2, 97.8, 98);
    private static final double[] LONG_WHITE = c(100, 102.2, 99.8, 102);

    static {
        found(DOJI, FLAT, c(100, 100.6, 99.4, 100.05));
        missed(DOJI, FLAT, c(100, 100.6, 99.4, 100.5));
        found(DRAGONFLY_DOJI, FLAT, c(100, 100.02, 99, 100.01));
        missed(DRAGONFLY_DOJI, FLAT, c(100, 100.5, 99, 100.01));
        found(GRAVESTONE_DOJI, FLAT, c(100, 101, 99.98, 99.99));
        missed(GRAVESTONE_DOJI, FLAT, c(100, 101, 99.5, 99.99));
        found(LONG_LOWER_SHADOW, FLAT, c(100, 100.3, 98, 100.2));
        missed(LONG_LOWER_SHADOW, FLAT, c(100, 100.3, 99.5, 100.2));
        found(LONG_UPPER_SHADOW, FLAT, c(100, 102, 99.7, 99.8));
        missed(LONG_UPPER_SHADOW, FLAT, c(100, 100.5, 99.7, 99.8));
        found(MARUBOZU_WHITE, FLAT, c(100, 102, 100, 102));
        missed(MARUBOZU_WHITE, FLAT, c(100, 102.5, 100, 102));
        found(MARUBOZU_BLACK, FLAT, c(100, 100, 98, 98));
        missed(MARUBOZU_BLACK, FLAT, c(100, 100, 97.5, 98));
        found(SPINNING_TOP_WHITE, FLAT, c(100, 100.8, 99.5, 100.3));
        missed(SPINNING_TOP_WHITE, FLAT, c(100, 101.2, 99.5, 100.9));
        found(SPINNING_TOP_BLACK, FLAT, c(100.3, 100.8, 99.5, 100));
        missed(SPINNING_TOP_BLACK, FLAT, c(100.9, 101.2, 99.5, 100));
        // The same candle is a hammer after a fall and a hanging man after a rise; without a trend it is neither.
        found(HAMMER, DOWN, c(100, 100.35, 98.8, 100.3));
        missed(HAMMER, FLAT, c(100, 100.35, 98.8, 100.3));
        found(HANGING_MAN, UP, c(100, 100.35, 98.8, 100.3));
        missed(HANGING_MAN, UP, c(100, 100.9, 98.8, 100.3));
        found(INVERTED_HAMMER, DOWN, c(100, 101.5, 99.95, 100.3));
        missed(INVERTED_HAMMER, DOWN, c(100, 101.5, 99.4, 100.3));
        found(SHOOTING_STAR, UP, c(100, 101.5, 99.95, 100.3));
        missed(SHOOTING_STAR, FLAT, c(100, 101.5, 99.95, 100.3));
        found(RISING_WINDOW, FLAT, c(102, 103, 101.5, 102.5));
        missed(RISING_WINDOW, FLAT, c(101, 102, 100.9, 101.8));
        found(FALLING_WINDOW, FLAT, c(98, 98.5, 97, 97.5));
        missed(FALLING_WINDOW, FLAT, c(99.5, 100, 98.9, 99));
        found(ENGULFING_BULLISH, DOWN, c(99.8, 101.5, 99.7, 101.3));
        missed(ENGULFING_BULLISH, DOWN, c(100.3, 101.5, 100.2, 101.3));
        found(ENGULFING_BEARISH, UP, c(100.2, 100.3, 98.5, 98.7));
        missed(ENGULFING_BEARISH, UP, c(99.8, 99.9, 98.5, 98.7));
        found(HARAMI_BULLISH, DOWN, LONG_BLACK, c(98.5, 99.3, 98.3, 99.2));
        missed(HARAMI_BULLISH, DOWN, LONG_BLACK, c(98.5, 100.6, 98.3, 100.5));
        found(HARAMI_BEARISH, UP, LONG_WHITE, c(101.5, 101.7, 100.7, 100.8));
        missed(HARAMI_BEARISH, UP, LONG_WHITE, c(101.5, 101.7, 99.4, 99.5));
        found(HARAMI_CROSS_BULLISH, DOWN, LONG_BLACK, c(99, 99.5, 98.5, 99.05));
        missed(HARAMI_CROSS_BULLISH, FLAT, LONG_BLACK, c(99, 99.5, 98.5, 99.05));
        found(HARAMI_CROSS_BEARISH, UP, LONG_WHITE, c(101, 101.5, 100.5, 100.95));
        missed(HARAMI_CROSS_BEARISH, FLAT, LONG_WHITE, c(101, 101.5, 100.5, 100.95));
        found(PIERCING, DOWN, LONG_BLACK, c(97.8, 99.6, 97.6, 99.5));
        missed(PIERCING, DOWN, LONG_BLACK, c(97.8, 98.9, 97.6, 98.8));
        found(DARK_CLOUD_COVER, UP, LONG_WHITE, c(102.2, 102.4, 100.4, 100.5));
        missed(DARK_CLOUD_COVER, UP, LONG_WHITE, c(102.2, 102.4, 101.1, 101.2));
        found(ON_NECK, DOWN, LONG_BLACK, c(97.2, 97.85, 97.1, 97.8));
        missed(ON_NECK, DOWN, LONG_BLACK, c(97.2, 98.4, 97.1, 98.3));
        found(DOJI_STAR_BULLISH, DOWN, LONG_BLACK, c(97.5, 97.9, 97.1, 97.52));
        missed(DOJI_STAR_BULLISH, DOWN, LONG_BLACK, c(98.5, 98.9, 98.1, 98.52));
        found(DOJI_STAR_BEARISH, UP, LONG_WHITE, c(102.5, 102.9, 102.1, 102.48));
        missed(DOJI_STAR_BEARISH, UP, LONG_WHITE, c(101.5, 101.9, 101.1, 101.48));
        found(TWEEZER_BOTTOM, DOWN, c(100, 100.2, 98.5, 99), c(99, 99.9, 98.5, 99.8));
        missed(TWEEZER_BOTTOM, DOWN, c(100, 100.2, 98.5, 99), c(99, 99.9, 98.0, 99.8));
        found(TWEEZER_TOP, UP, c(100, 101.5, 99.8, 101), c(101, 101.5, 100.1, 100.2));
        missed(TWEEZER_TOP, UP, c(100, 101.5, 99.8, 101), c(101, 102.0, 100.1, 100.2));
        found(KICKING_BULLISH, FLAT, c(100, 100, 98, 98), c(100.5, 102.5, 100.5, 102.5));
        missed(KICKING_BULLISH, FLAT, c(100, 100, 98, 98), c(99.5, 101.5, 99.5, 101.5));
        found(KICKING_BEARISH, FLAT, c(100, 102, 100, 102), c(99.5, 99.5, 97.5, 97.5));
        missed(KICKING_BEARISH, FLAT, c(100, 102, 100, 102), c(100.5, 100.5, 98.5, 98.5));
        found(MORNING_STAR, DOWN, LONG_BLACK, c(97.6, 97.9, 97.2, 97.3), c(97.5, 99.7, 97.4, 99.5));
        missed(MORNING_STAR, DOWN, LONG_BLACK, c(97.6, 97.9, 97.2, 97.3), c(97.5, 98.7, 97.4, 98.6));
        found(MORNING_DOJI_STAR, DOWN, LONG_BLACK, c(97.5, 97.9, 97.1, 97.52), c(97.6, 99.7, 97.5, 99.5));
        missed(MORNING_DOJI_STAR, DOWN, LONG_BLACK, c(97.5, 97.9, 97.1, 97.52), c(97.6, 98.7, 97.5, 98.6));
        found(EVENING_STAR, UP, LONG_WHITE, c(102.4, 102.8, 102.1, 102.7), c(102.5, 102.6, 100.3, 100.5));
        missed(EVENING_STAR, UP, LONG_WHITE, c(102.4, 102.8, 102.1, 102.7), c(102.5, 102.6, 101.3, 101.5));
        found(EVENING_DOJI_STAR, UP, LONG_WHITE, c(102.5, 102.9, 102.1, 102.48), c(102.4, 102.5, 100.3, 100.5));
        missed(EVENING_DOJI_STAR, UP, LONG_WHITE, c(102.5, 102.9, 102.1, 102.48), c(102.4, 102.5, 101.3, 101.5));
        found(ABANDONED_BABY_BULLISH, DOWN, LONG_BLACK, c(97, 97.4, 96.6, 97.02), c(98, 99.8, 97.6, 99.5));
        missed(ABANDONED_BABY_BULLISH, DOWN, LONG_BLACK, c(97.5, 97.9, 97.1, 97.52), c(98, 99.8, 97.6, 99.5));
        found(ABANDONED_BABY_BEARISH, UP, LONG_WHITE, c(103, 103.4, 102.6, 102.98), c(102, 102.4, 100.2, 100.5));
        missed(ABANDONED_BABY_BEARISH, UP, LONG_WHITE, c(102.5, 102.9, 102.1, 102.48), c(102, 102.4, 100.2, 100.5));
        found(THREE_WHITE_SOLDIERS, FLAT, c(100, 101.6, 99.9, 101.5), c(101, 102.9, 100.9, 102.8), c(102, 104.1, 101.9, 104));
        missed(THREE_WHITE_SOLDIERS, FLAT, c(100, 101.6, 99.9, 101.5), c(101, 102.9, 100.9, 102.8), c(103, 105.1, 102.9, 105));
        found(THREE_BLACK_CROWS, FLAT, c(100, 100.1, 98.4, 98.5), c(99, 99.1, 97.1, 97.2), c(98, 98.1, 95.9, 96));
        missed(THREE_BLACK_CROWS, FLAT, c(100, 100.1, 98.4, 98.5), c(99, 99.1, 97.1, 97.2), c(97, 97.1, 94.9, 95));
        found(TRI_STAR_BULLISH, DOWN, c(99.5, 99.9, 99.1, 99.52), c(98.5, 98.9, 98.1, 98.52), c(99.3, 99.7, 98.9, 99.32));
        missed(TRI_STAR_BULLISH, FLAT, c(99.5, 99.9, 99.1, 99.52), c(98.5, 98.9, 98.1, 98.52), c(99.3, 99.7, 98.9, 99.32));
        found(TRI_STAR_BEARISH, UP, c(100.5, 100.9, 100.1, 100.52), c(101.5, 101.9, 101.1, 101.48), c(100.7, 101.1, 100.3, 100.72));
        missed(TRI_STAR_BEARISH, FLAT, c(100.5, 100.9, 100.1, 100.52), c(101.5, 101.9, 101.1, 101.48), c(100.7, 101.1, 100.3, 100.72));
        found(UPSIDE_TASUKI_GAP, FLAT, c(100, 101.2, 99.9, 101), c(102, 103.2, 101.8, 103), c(102.5, 102.6, 101.4, 101.5));
        missed(UPSIDE_TASUKI_GAP, FLAT, c(100, 101.2, 99.9, 101), c(102, 103.2, 101.8, 103), c(102.5, 102.6, 101.0, 101.1));
        found(DOWNSIDE_TASUKI_GAP, FLAT, c(100, 100.1, 98.8, 99), c(98, 98.2, 96.8, 97), c(97.5, 98.6, 97.4, 98.5));
        missed(DOWNSIDE_TASUKI_GAP, FLAT, c(100, 100.1, 98.8, 99), c(98, 98.2, 96.8, 97), c(97.5, 99.0, 97.4, 98.9));
        found(RISING_THREE_METHODS, FLAT, c(100, 103.2, 99.8, 103), c(102.5, 102.7, 101.9, 102), c(102, 102.2, 101.4, 101.5),
                c(101.5, 101.7, 100.9, 101), c(101.2, 104.2, 101.1, 104));
        missed(RISING_THREE_METHODS, FLAT, c(100, 103.2, 99.8, 103), c(102.5, 102.7, 101.9, 102), c(102, 102.2, 99.5, 101.5),
                c(101.5, 101.7, 100.9, 101), c(101.2, 104.2, 101.1, 104));
        found(FALLING_THREE_METHODS, FLAT, c(100, 100.2, 96.8, 97), c(97.5, 98.1, 97.3, 98), c(98, 98.6, 97.8, 98.5),
                c(98.5, 99.1, 98.3, 99), c(98.8, 98.9, 95.8, 96));
        missed(FALLING_THREE_METHODS, FLAT, c(100, 100.2, 96.8, 97), c(97.5, 98.1, 97.3, 98), c(98, 98.6, 97.8, 98.5),
                c(98.5, 99.1, 98.3, 99), c(98.8, 98.9, 97.2, 97.4));
    }

    private final CandlePatterns patterns = new CandlePatterns();

    private Set<PatternKind> atLastCandle(PatternSeries series) {
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        for (PatternMatch match : patterns.detect(series, patterns.kinds(), PatternSettings.defaults())) {
            if (match.endIndex() == series.size() - 1) kinds.add(match.kind());
        }
        return kinds;
    }

    @Test void theCatalogueHasFortyFourCandlestickPatternsAndEachHasBothExamples() {
        List<PatternKind> catalogue = PatternKind.of(PatternCategory.CANDLE);
        assertEquals(44, catalogue.size());
        assertEquals(EnumSet.copyOf(catalogue), patterns.kinds());
        assertEquals(EnumSet.copyOf(catalogue), FOUND.keySet());
        assertEquals(EnumSet.copyOf(catalogue), MISSED.keySet());
    }

    @Test void everyPatternIsFoundInItsExample() {
        FOUND.forEach((kind, example) -> {
            PatternSeries series = PatternFixtures.after(example.trend(), example.candles());
            assertTrue(atLastCandle(series).contains(kind), kind + " not found, found " + atLastCandle(series));
        });
    }

    @Test void theNearMissIsNotThePattern() {
        MISSED.forEach((kind, example) -> {
            PatternSeries series = PatternFixtures.after(example.trend(), example.candles());
            assertFalse(atLastCandle(series).contains(kind), kind + " found in its near miss");
        });
    }

    @Test void aPatternSpansItsCandlesAndIsKnownAtItsLastOne() {
        FOUND.forEach((kind, example) -> {
            PatternSeries series = PatternFixtures.after(example.trend(), example.candles());
            PatternMatch match = patterns.detect(series, EnumSet.of(kind), PatternSettings.defaults()).stream()
                    .filter(found -> found.endIndex() == series.size() - 1).findFirst().orElseThrow();
            assertEquals(CandlePatterns.bars(kind), match.endIndex() - match.startIndex() + 1, kind.toString());
            assertEquals(match.endIndex(), match.knownIndex());
            assertEquals(kind.direction(), match.direction());
            // Without its last candle the pattern is not there yet.
            assertTrue(patterns.detect(series.prefix(series.size() - 1), EnumSet.of(kind), PatternSettings.defaults()).stream()
                    .noneMatch(found -> found.endIndex() >= series.size() - 1));
        });
    }

    @Test void aDragonflyOrGravestoneIsNotReportedAsPlainDojiToo() {
        assertFalse(atLastCandle(PatternFixtures.after(FLAT, c(100, 100.02, 99, 100.01))).contains(DOJI));
        assertFalse(atLastCandle(PatternFixtures.after(FLAT, c(100, 101, 99.98, 99.99))).contains(DOJI));
    }

    @Test void aRunOfLongWhiteCandlesIsThreeWhiteSoldiersOnceNotAtEveryFurtherCandle() {
        PatternSeries series = PatternFixtures.after(FLAT, c(100, 101.6, 99.9, 101.5), c(101, 102.9, 100.9, 102.8), c(102, 104.1, 101.9, 104),
                c(103.5, 106.1, 103.4, 106), c(105.5, 108.1, 105.4, 108));
        assertEquals(1, patterns.detect(series, EnumSet.of(THREE_WHITE_SOLDIERS), PatternSettings.defaults()).size());
    }

    @Test void ordinaryCandlesShowNoPattern() {
        for (Trend trend : Trend.values()) {
            assertTrue(patterns.detect(PatternFixtures.after(trend), patterns.kinds(), PatternSettings.defaults()).isEmpty(), trend.toString());
        }
    }

    @Test void aCandleWithoutRangeOrWithMissingPricesIsPartOfNoPattern() {
        // A minute without a trade: open = high = low = close. It would pass as a doji by its body alone.
        assertTrue(atLastCandle(PatternFixtures.after(FLAT, c(100, 100, 100, 100))).isEmpty());
        assertTrue(atLastCandle(PatternFixtures.after(FLAT, c(100, Double.NaN, 99, 100))).isEmpty());
        // A broken candle in the run-up: the averages are not trustworthy, so nothing is reported after it either.
        assertTrue(atLastCandle(PatternFixtures.after(FLAT, c(0, 0, 0, 0), c(100, 100.6, 99.4, 100.05))).isEmpty());
    }

    @Test void nothingIsReportedBeforeTheAveragesExist() {
        PatternSeries series = PatternFixtures.after(FLAT, c(100, 100.6, 99.4, 100.05));
        int warmUp = CandlePatterns.warmUp(PatternSettings.defaults());
        for (PatternMatch match : patterns.detect(series, patterns.kinds(), PatternSettings.defaults())) {
            assertTrue(match.startIndex() >= warmUp);
        }
    }

    @Test void aWiderDojiToleranceTurnsASmallBodyIntoADoji() {
        PatternSeries series = PatternFixtures.after(FLAT, c(100, 100.6, 99.4, 100.3));
        assertFalse(atLastCandle(series).contains(DOJI));
        PatternSettings d = PatternSettings.defaults();
        PatternSettings wide = new PatternSettings(d.averagePeriod(), d.longBody(), d.shortBody(), 0.3, d.shortShadow(),
                d.longShadowShare(), d.equalRange(), d.trendPeriod(), d.trendMove(), d.swingStrength(), d.atrPeriod(),
                d.minHeightAtr(), d.levelTolerance(), d.flatSlope(), d.maxFormationBars(), d.followBars(), d.poleAtr(),
                d.poleMaxBars(), d.flagRetrace(), d.cupMinBars(), d.handleRetrace(), d.trendStrength());
        assertTrue(patterns.detect(series, EnumSet.of(DOJI), wide).stream().anyMatch(match -> match.endIndex() == series.size() - 1));
    }
}
