package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.analysis.pattern.PatternMatch.Status;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static com.aresstack.aitrader.analysis.pattern.PatternFixtures.path;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every chart formation of issue 32 on a price path that shows it and on a near miss that does not. */
class ChartFormationsTest {
    private static final Map<PatternKind, PatternSeries> FOUND = new EnumMap<>(PatternKind.class);
    private static final Map<PatternKind, PatternSeries> MISSED = new EnumMap<>(PatternKind.class);

    static {
        // Paths are (candles, target) legs; see PatternFixtures.path.
        FOUND.put(DOUBLE_TOP, path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 14, 98));
        MISSED.put(DOUBLE_TOP, path(95, 6, 90, 20, 110, 8, 104, 8, 116, 14, 98));
        FOUND.put(DOUBLE_BOTTOM, path(105, 6, 110, 20, 90, 8, 96, 8, 89.5, 14, 102));
        MISSED.put(DOUBLE_BOTTOM, path(105, 6, 110, 20, 90, 8, 96, 8, 84, 14, 102));
        FOUND.put(TRIPLE_TOP, path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 8, 104.3, 8, 110.2, 14, 98));
        MISSED.put(TRIPLE_TOP, path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 8, 104.3, 8, 116, 14, 98));
        FOUND.put(TRIPLE_BOTTOM, path(105, 6, 110, 20, 90, 8, 96, 8, 89.5, 8, 95.7, 8, 89.8, 14, 102));
        MISSED.put(TRIPLE_BOTTOM, path(105, 6, 110, 20, 90, 8, 96, 8, 89.5, 8, 95.7, 8, 84, 14, 102));
        FOUND.put(HEAD_AND_SHOULDERS, path(95, 6, 90, 16, 106, 6, 101, 10, 114, 10, 101.5, 6, 106.5, 14, 94));
        // The middle top is no higher than the others: three tops, no head.
        MISSED.put(HEAD_AND_SHOULDERS, path(95, 6, 90, 16, 106, 6, 101, 10, 106.8, 10, 101.5, 6, 106.5, 14, 94));
        FOUND.put(INVERTED_HEAD_AND_SHOULDERS, path(105, 6, 110, 16, 94, 6, 99, 10, 86, 10, 98.5, 6, 93.5, 14, 106));
        MISSED.put(INVERTED_HEAD_AND_SHOULDERS, path(105, 6, 110, 16, 94, 6, 99, 10, 93.2, 10, 98.5, 6, 93.5, 14, 106));
        FOUND.put(RECTANGLE, path(90, 12, 100, 8, 110, 8, 100.2, 8, 110.3, 8, 100, 8, 109, 10, 118));
        // The lows climb: no level floor.
        MISSED.put(RECTANGLE, path(90, 12, 100, 8, 110, 8, 104, 8, 110.3, 8, 107, 8, 109, 10, 118));
        FOUND.put(TRIANGLE, path(90, 10, 100, 8, 112, 8, 101, 8, 109, 8, 103, 6, 107, 8, 116));
        // The borders run apart instead of together.
        MISSED.put(TRIANGLE, path(90, 10, 103, 8, 107, 8, 102, 8, 110, 8, 99, 8, 113, 8, 96));
        FOUND.put(RISING_WEDGE, path(95, 6, 90, 10, 104, 6, 96, 10, 108, 6, 102, 8, 110, 12, 92));
        // Both borders rise in parallel: a channel, no wedge.
        MISSED.put(RISING_WEDGE, path(95, 6, 90, 10, 104, 6, 96, 10, 110, 6, 102, 10, 116, 6, 108));
        FOUND.put(FALLING_WEDGE, path(105, 6, 110, 10, 96, 6, 104, 10, 92, 6, 98, 8, 90, 12, 108));
        MISSED.put(FALLING_WEDGE, path(105, 6, 110, 10, 96, 6, 104, 10, 90, 6, 98, 10, 84, 6, 92));
        FOUND.put(BULLISH_FLAG, path(100, 10, 99, 8, 115, 5, 112, 5, 113.5, 5, 110.5, 10, 122));
        // The pause gives back more than half of the pole.
        MISSED.put(BULLISH_FLAG, path(100, 10, 99, 8, 115, 5, 106, 5, 108, 5, 104, 10, 122));
        FOUND.put(BEARISH_FLAG, path(100, 10, 101, 8, 85, 5, 88, 5, 86.5, 5, 89.5, 10, 78));
        MISSED.put(BEARISH_FLAG, path(100, 10, 101, 8, 85, 5, 94, 5, 92, 5, 96, 10, 78));
        FOUND.put(BULLISH_PENNANT, path(100, 10, 99, 8, 115, 5, 111, 5, 114, 5, 112.5, 10, 122));
        // No pole: the same pause after a slow climb.
        MISSED.put(BULLISH_PENNANT, path(100, 10, 99, 40, 115, 5, 111, 5, 114, 5, 112.5, 10, 122));
        FOUND.put(BEARISH_PENNANT, path(100, 10, 101, 8, 85, 5, 89, 5, 86, 5, 87.5, 10, 78));
        MISSED.put(BEARISH_PENNANT, path(100, 10, 101, 40, 85, 5, 89, 5, 86, 5, 87.5, 10, 78));
        FOUND.put(CUP_AND_HANDLE, path(95, 8, 110, 8, 100, 6, 96, 10, 95.5, 6, 100, 8, 110, 5, 106, 8, 116));
        // A V between the rims, not a rounded trough.
        MISSED.put(CUP_AND_HANDLE, path(95, 8, 110, 19, 95.5, 19, 110, 5, 106, 8, 116));
        FOUND.put(INVERTED_CUP_AND_HANDLE, path(105, 8, 90, 8, 100, 6, 104, 10, 104.5, 6, 100, 8, 90, 5, 94, 8, 84));
        MISSED.put(INVERTED_CUP_AND_HANDLE, path(105, 8, 90, 19, 104.5, 19, 90, 5, 94, 8, 84));
        FOUND.put(ELLIOTT_WAVE, path(100, 5, 99, 8, 106, 5, 103, 10, 114, 5, 110, 8, 118, 6, 114));
        // Wave 4 falls into the range of wave 1.
        MISSED.put(ELLIOTT_WAVE, path(100, 5, 99, 8, 106, 5, 103, 10, 114, 5, 105, 8, 118, 6, 114));
    }

    private final ChartFormations formations = new ChartFormations();

    private List<PatternMatch> all(PatternSeries series) {
        return formations.detect(series, formations.kinds(), PatternSettings.defaults());
    }

    private Optional<PatternMatch> find(PatternSeries series, PatternKind kind) {
        return all(series).stream().filter(match -> match.kind() == kind).findFirst();
    }

    @Test void theCatalogueHasSeventeenFormationsAndEachHasBothExamples() {
        List<PatternKind> catalogue = PatternKind.of(PatternCategory.CHART);
        assertEquals(17, catalogue.size());
        assertEquals(EnumSet.copyOf(catalogue), formations.kinds());
        assertEquals(EnumSet.copyOf(catalogue), FOUND.keySet());
        assertEquals(EnumSet.copyOf(catalogue), MISSED.keySet());
    }

    @Test void everyFormationHasAShapeScoreAndTheCleanerShapeScoresHigher() {
        FOUND.forEach((kind, series) -> {
            int score = PatternQuality.score(find(series, kind).orElseThrow()).orElse(-1);
            assertTrue(score >= 0 && score <= 100, kind + " scores " + score);
        });
        // Two tops at exactly the same level with legs of the same length, against tops that differ and a short second leg.
        int clean = PatternQuality.score(find(path(95, 6, 90, 20, 110, 8, 104, 8, 110, 14, 98), DOUBLE_TOP).orElseThrow()).orElseThrow();
        int rough = PatternQuality.score(find(path(95, 6, 90, 20, 110, 12, 104, 5, 110.9, 14, 98), DOUBLE_TOP).orElseThrow()).orElseThrow();
        assertTrue(clean > rough + 20, clean + " against " + rough);
        assertTrue(clean >= 90, "a textbook double top: " + clean);
        // A candlestick pattern and the trend have no such value.
        PatternMatch candle = PatternMatch.candles(HAMMER, 3, 3);
        assertTrue(PatternQuality.score(candle).isEmpty());
    }

    @Test void everyFormationIsFoundInItsExample() {
        FOUND.forEach((kind, series) -> assertTrue(find(series, kind).isPresent(), kind + " not found, found " + all(series)));
    }

    @Test void theNearMissIsNotTheFormation() {
        MISSED.forEach((kind, series) -> assertTrue(find(series, kind).isEmpty(), kind + " found in its near miss: " + find(series, kind)));
    }

    @Test void referencePointsAreRealHighsAndLowsAndInTimeOrder() {
        FOUND.forEach((kind, series) -> {
            PatternMatch match = find(series, kind).orElseThrow();
            assertFalse(match.points().isEmpty(), kind.toString());
            int before = -1;
            for (PatternMatch.Point point : match.points()) {
                assertTrue(point.index() >= before, kind + " points out of order");
                before = point.index();
                assertTrue(point.price() == series.high(point.index()) || point.price() == series.low(point.index()),
                        kind + " point at " + point.index() + " is no high or low of its candle");
                assertTrue(point.index() >= match.startIndex() && point.index() <= match.endIndex());
            }
            assertFalse(match.lines().isEmpty(), kind.toString());
        });
    }

    @Test void aFormationIsNotKnownBeforeTheCloseThatCompletesItAndUsesNoLaterCandle() {
        FOUND.forEach((kind, series) -> {
            PatternMatch match = find(series, kind).orElseThrow();
            assertTrue(match.knownIndex() >= match.endIndex(), kind.toString());
            // One candle short of the confirming close: not there.
            assertTrue(find(series.prefix(match.knownIndex()), kind).isEmpty(), kind + " known too early");
            // With exactly the candles up to that close: there, same shape, and still open.
            PatternMatch early = find(series.prefix(match.knownIndex() + 1), kind).orElseThrow();
            assertEquals(match.startIndex(), early.startIndex(), kind.toString());
            assertEquals(match.endIndex(), early.endIndex(), kind.toString());
            assertEquals(match.points(), early.points(), kind.toString());
            if (match.resolvedIndex() > match.knownIndex()) assertEquals(Status.FORMING, early.status(), kind.toString());
        });
    }

    @Test void aDoubleTopIsOpenUntilACloseBelowTheLowBetweenTheTops() {
        PatternSeries series = FOUND.get(DOUBLE_TOP);
        PatternMatch match = find(series, DOUBLE_TOP).orElseThrow();
        assertEquals(Status.CONFIRMED, match.status());
        assertEquals(PatternDirection.BEARISH, match.direction());
        double neckline = match.points().get(1).price();
        assertTrue(series.close(match.resolvedIndex()) < neckline);
        assertTrue(series.close(match.resolvedIndex() - 1) >= neckline);
        assertEquals(Optional.empty(), match.statusAt(match.knownIndex() - 1));
        assertEquals(Optional.of(Status.FORMING), match.statusAt(match.resolvedIndex() - 1));
        assertEquals(Optional.of(Status.CONFIRMED), match.statusAt(match.resolvedIndex()));
    }

    @Test void aDoubleTopFailsWhenPriceClosesAboveTheTops() {
        PatternMatch match = find(path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 5, 107, 10, 118), DOUBLE_TOP).orElseThrow();
        assertEquals(Status.FAILED, match.status());
        assertFalse(match.alive());
    }

    @Test void aDoubleTopExpiresWhenNothingHappensInTheFollowUpWindow() {
        PatternMatch match = find(path(95, 6, 90, 20, 110, 8, 104, 8, 110.5, 4, 107, 60, 107.5), DOUBLE_TOP).orElseThrow();
        assertEquals(Status.EXPIRED, match.status());
        assertEquals(match.knownIndex() + PatternSettings.defaults().followBars() + 1, match.resolvedIndex());
    }

    @Test void aThirdTopTurnsTheOpenDoubleTopIntoATripleTop() {
        PatternSeries series = FOUND.get(TRIPLE_TOP);
        PatternMatch triple = find(series, TRIPLE_TOP).orElseThrow();
        PatternMatch dbl = find(series, DOUBLE_TOP).orElseThrow();
        assertEquals(Status.CONFIRMED, triple.status());
        assertEquals(Status.EXPIRED, dbl.status());
        assertEquals(triple.knownIndex(), dbl.resolvedIndex());
        assertEquals(1, all(series).stream().filter(match -> match.kind() == DOUBLE_TOP).count());
    }

    @Test void aRectangleAndATriangleTakeTheirDirectionFromTheBreakout() {
        assertEquals(PatternDirection.BULLISH, find(FOUND.get(RECTANGLE), RECTANGLE).orElseThrow().direction());
        PatternMatch down = find(path(90, 12, 100, 8, 110, 8, 100.2, 8, 110.3, 8, 100, 8, 109, 10, 92), RECTANGLE).orElseThrow();
        assertEquals(PatternDirection.BEARISH, down.direction());
        PatternSeries open = FOUND.get(TRIANGLE);
        PatternMatch triangle = find(open, TRIANGLE).orElseThrow();
        assertEquals("symmetrisch", triangle.note());
        assertEquals(PatternDirection.NEUTRAL, find(open.prefix(triangle.knownIndex() + 1), TRIANGLE).orElseThrow().direction());
    }

    @Test void anElliottCountHasNoConfirmationAndIsDiscardedBelowWaveFour() {
        PatternMatch running = find(FOUND.get(ELLIOTT_WAVE), ELLIOTT_WAVE).orElseThrow();
        assertEquals(Status.FORMING, running.status());
        assertEquals(PatternDirection.BULLISH, running.direction());
        assertEquals(List.of("0", "1", "2", "3", "4", "5"), running.points().stream().map(PatternMatch.Point::label).toList());
        PatternMatch broken = find(path(100, 5, 99, 8, 106, 5, 103, 10, 114, 5, 110, 8, 118, 10, 108), ELLIOTT_WAVE).orElseThrow();
        assertEquals(Status.FAILED, broken.status());
    }

    @Test void onlyWantedKindsAreReported() {
        PatternSeries series = FOUND.get(TRIPLE_TOP);
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        formations.detect(series, EnumSet.of(RECTANGLE), PatternSettings.defaults()).forEach(match -> kinds.add(match.kind()));
        assertEquals(EnumSet.of(RECTANGLE), kinds);
    }

    @Test void aKindThatIsNotWantedHidesNoOther() {
        // After the steep move this pause is a flag; asked for rectangles only, it is the rectangle it also is.
        PatternSeries pause = path(100, 10, 99, 8, 115, 5, 112, 5, 115, 5, 112, 10, 122);
        assertTrue(formations.detect(pause, EnumSet.of(RECTANGLE), PatternSettings.defaults()).stream()
                .anyMatch(match -> match.kind() == RECTANGLE));
        // Asked for double tops only, the first two of three tops are a double top.
        assertTrue(formations.detect(FOUND.get(TRIPLE_TOP), EnumSet.of(DOUBLE_TOP), PatternSettings.defaults()).stream()
                .anyMatch(match -> match.kind() == DOUBLE_TOP && match.status() != Status.EXPIRED));
    }

    @Test void aFlatSeriesAndASteadyClimbShowNoFormation() {
        assertTrue(all(path(100, 80, 100)).isEmpty());
        assertTrue(all(path(100, 80, 140)).isEmpty());
        assertTrue(all(path(100, 3, 101)).isEmpty());
    }

    /** What was known at any earlier candle is exactly what a run on the candles up to it finds. */
    @Test void nothingDependsOnLaterCandles() {
        Random random = new Random(32);
        int size = 700;
        double[] open = new double[size], high = new double[size], low = new double[size], close = new double[size];
        double price = 100;
        for (int i = 0; i < size; i++) {
            open[i] = price;
            price = Math.max(5, price + random.nextGaussian() * 0.8 + Math.sin(i / 23.0) * 0.25);
            close[i] = Math.round(price * 100) / 100.0;
            price = close[i];
            high[i] = Math.max(open[i], close[i]) + Math.round(random.nextDouble() * 60) / 100.0;
            low[i] = Math.min(open[i], close[i]) - Math.round(random.nextDouble() * 60) / 100.0;
        }
        PatternSeries series = PatternSeries.of(open, high, low, close);
        PatternRegistry registry = PatternRegistry.standard();
        Set<PatternKind> kinds = EnumSet.allOf(PatternKind.class);
        List<PatternMatch> full = registry.detect(series, kinds);
        assertTrue(full.stream().anyMatch(match -> match.kind().category() == PatternCategory.CHART), "random walk without any formation");
        for (int cut : new int[] {120, 250, 333, 480, 611}) {
            List<String> then = registry.detect(series.prefix(cut), kinds).stream().map(match -> key(match, cut - 1)).sorted().toList();
            List<String> now = full.stream().filter(match -> match.knownIndex() < cut).map(match -> key(match, cut - 1)).sorted().toList();
            assertEquals(then, now, "cut at " + cut);
        }
    }

    private static String key(PatternMatch match, int asOf) {
        // The running trend channel is refitted with every candle; its identity is kind, start and the close that showed it.
        boolean trend = match.kind() == AUTO_TREND;
        return match.kind() + " " + match.startIndex() + " known " + match.knownIndex()
                + (trend ? "" : " end " + match.endIndex() + " " + match.statusAt(asOf).orElseThrow() + " " + match.points());
    }
}
