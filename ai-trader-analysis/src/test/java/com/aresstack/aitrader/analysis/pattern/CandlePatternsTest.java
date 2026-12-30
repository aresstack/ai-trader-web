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

    /** The bare definitions; where a shape has to stand is a matter of its own. */
    private static final PatternSettings SHAPE = PatternSettings.of(PatternStrictness.LOOSE);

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
        found(RISING_WINDOW, FLAT, c(102, 103, 101.8, 102.5));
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
        for (PatternMatch match : patterns.detect(series, patterns.kinds(), SHAPE)) {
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
            PatternMatch match = patterns.detect(series, EnumSet.of(kind), SHAPE).stream()
                    .filter(found -> found.endIndex() == series.size() - 1).findFirst().orElseThrow();
            assertEquals(CandlePatterns.bars(kind), match.endIndex() - match.startIndex() + 1, kind.toString());
            assertEquals(match.endIndex(), match.knownIndex());
            assertEquals(kind.direction(), match.direction());
            // Without its last candle the pattern is not there yet.
            assertTrue(patterns.detect(series.prefix(series.size() - 1), EnumSet.of(kind), SHAPE).stream()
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
        assertEquals(1, patterns.detect(series, EnumSet.of(THREE_WHITE_SOLDIERS), SHAPE).size());
    }

    @Test void ordinaryCandlesShowNoPattern() {
        for (Trend trend : Trend.values()) {
            assertTrue(patterns.detect(PatternFixtures.after(trend), patterns.kinds(), SHAPE).isEmpty(), trend.toString());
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
        int warmUp = CandlePatterns.warmUp(SHAPE);
        for (PatternMatch match : patterns.detect(series, patterns.kinds(), SHAPE)) {
            assertTrue(match.startIndex() >= warmUp);
        }
    }

    @Test void aWiderDojiToleranceTurnsASmallBodyIntoADoji() {
        PatternSeries series = PatternFixtures.after(FLAT, c(100, 100.6, 99.4, 100.3));
        assertFalse(atLastCandle(series).contains(DOJI));
        PatternSettings wide = SHAPE.with(PatternTolerance.DOJI_BODY, 0.3);
        assertTrue(patterns.detect(series, EnumSet.of(DOJI), wide).stream().anyMatch(match -> match.endIndex() == series.size() - 1));
    }

    // ── Where a shape says something: the normal tolerances ─────

    private Set<PatternKind> meant(PatternSeries series) {
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        for (PatternMatch match : patterns.detect(series, patterns.kinds(), PatternSettings.defaults())) {
            if (match.endIndex() == series.size() - 1) kinds.add(match.kind());
        }
        return kinds;
    }

    @Test void theRarePatternsAreFoundWithTheNormalTolerancesToo() {
        FOUND.forEach((kind, example) -> {
            if (kind.frequent()) return;
            Set<PatternKind> kinds = meant(PatternFixtures.after(example.trend(), example.candles()));
            assertTrue(kinds.contains(kind), kind + " not found, found " + kinds);
        });
    }

    @Test void aFrequentCandleCountsOnlyAtTheEndOfAMove() {
        double[] doji = c(100, 100.6, 99.4, 100.05);
        assertTrue(atLastCandle(PatternFixtures.after(FLAT, doji)).contains(DOJI));
        assertFalse(meant(PatternFixtures.after(FLAT, doji)).contains(DOJI), "in the middle of a sideways market");
        assertTrue(meant(PatternFixtures.after(UP, doji)).contains(DOJI), "after a rise");
        assertTrue(meant(PatternFixtures.after(DOWN, doji)).contains(DOJI), "after a fall");
        // Two candles after the high of the rise: not at its end any more.
        assertFalse(meant(PatternFixtures.after(UP, c(100, 100.2, 98.8, 99), c(99, 99.6, 98.4, 99.05))).contains(DOJI));
        assertTrue(meant(PatternFixtures.after(DOWN, c(100, 100.3, 98, 100.2))).contains(LONG_LOWER_SHADOW));
        assertFalse(meant(PatternFixtures.after(FLAT, c(100, 100.3, 98, 100.2))).contains(LONG_LOWER_SHADOW));
        // A strong candle counts when it takes the price beyond the days before.
        assertTrue(meant(PatternFixtures.after(FLAT, c(100, 102, 100, 102))).contains(MARUBOZU_WHITE));
        assertFalse(meant(PatternFixtures.after(DOWN, c(100, 101.5, 100, 101.5))).contains(MARUBOZU_WHITE));
    }

    @Test void aTinyCandleSaysNothing() {
        // The shape of a hammer after a fall, but a third as large as the candles before.
        double[] tiny = c(99.9, 100, 99.5, 99.99);
        assertTrue(atLastCandle(PatternFixtures.after(DOWN, tiny)).stream().anyMatch(kind -> kind == DRAGONFLY_DOJI || kind == HAMMER));
        assertTrue(meant(PatternFixtures.after(DOWN, tiny)).isEmpty());
    }

    @Test void aReversalPatternStandsAtTheEndOfTheMove() {
        double[] spike = c(100, 100.2, 96, 99.8);
        double[] hammer = c(99.8, 100.15, 98.6, 100.1);
        PatternSeries series = PatternFixtures.after(DOWN, spike, hammer);
        assertTrue(atLastCandle(series).contains(HAMMER));
        assertFalse(meant(series).contains(HAMMER), "the price was clearly lower a candle ago");
    }

    @Test void aGapHasToBeVisible() {
        assertTrue(atLastCandle(PatternFixtures.after(FLAT, c(101.4, 102.4, 101.3, 102))).contains(RISING_WINDOW));
        assertFalse(meant(PatternFixtures.after(FLAT, c(101.4, 102.4, 101.3, 102))).contains(RISING_WINDOW));
        assertTrue(meant(PatternFixtures.after(FLAT, c(101.8, 102.8, 101.7, 102.4))).contains(RISING_WINDOW));
    }

    @Test void aSmallCandleEngulfingASmallerOneIsNoTurn() {
        PatternSeries series = PatternFixtures.after(DOWN, c(100, 100.4, 99.4, 99.7), c(99.65, 100.6, 99.3, 100.1));
        assertTrue(atLastCandle(series).contains(ENGULFING_BULLISH));
        assertFalse(meant(series).contains(ENGULFING_BULLISH));
    }

    @Test void aSecurityThatHardlyTradesDrawsNoPatterns() {
        java.util.List<double[]> candles = new java.util.ArrayList<>();
        double price = 112;
        for (int k = 0; k < 12; k++) {
            // Every second candle without a single trade.
            if (k % 2 == 0) candles.add(c(price, price + 0.1, price - 2.1, price -= 2));
            else candles.add(c(price, price, price, price));
        }
        candles.add(c(price, price + 0.35, price - 1.6, price + 0.3));
        PatternSeries series = PatternFixtures.series(candles);
        assertTrue(atLastCandle(series).contains(HAMMER));
        assertTrue(meant(series).isEmpty(), meant(series).toString());
    }

    @Test void aCandleOfTwoPriceStepsHasNoForm() {
        // A warrant at a few cents: every price is a whole cent.
        double[][] falling = new double[13][];
        for (int k = 0; k < 12; k++) falling[k] = c(0.30 - 0.01 * k, 0.30 - 0.01 * k, 0.28 - 0.01 * k, 0.29 - 0.01 * k);
        falling[12] = c(0.18, 0.18, 0.15, 0.18);
        PatternSeries cents = PatternFixtures.series(List.of(falling));
        assertTrue(atLastCandle(cents).contains(DRAGONFLY_DOJI));
        assertTrue(meant(cents).isEmpty(), meant(cents).toString());
        // The same picture at a price a hundred times as high, where a step is still a cent.
        double[][] fine = new double[13][];
        for (int k = 0; k < 13; k++) fine[k] = java.util.Arrays.stream(falling[k]).map(value -> value * 100).toArray();
        fine[5][1] += 0.01;
        assertTrue(meant(PatternFixtures.series(List.of(fine))).contains(DRAGONFLY_DOJI));
    }

    @Test void theLooseTolerancesAddNoConditionOfTheirOwn() {
        for (PatternTolerance off : List.of(PatternTolerance.LEAST_RANGE, PatternTolerance.QUIET_SHAPES, PatternTolerance.LEAST_GAP,
                PatternTolerance.ENGULFING_BODY, PatternTolerance.TRADED_SHARE, PatternTolerance.PRICE_STEPS)) {
            assertEquals(0, off.value(PatternStrictness.LOOSE), off.toString());
        }
    }
}
