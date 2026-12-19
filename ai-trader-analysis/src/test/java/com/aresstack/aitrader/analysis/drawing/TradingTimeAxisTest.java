package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TradingTimeAxisTest {
    private final TradingTimeAxis axis = TradingTimeAxis.of(DrawingFixtures.fiveMinuteSessions(), AggregationPeriod.FIVE_MINUTES);

    @Test void candleTimesMapToWholeIndices() {
        assertEquals(0, axis.index(DrawingFixtures.DAY_ONE), 1e-9);
        assertEquals(12, axis.index(DrawingFixtures.DAY_TWO), 1e-9);
        assertEquals(2.5, axis.index(DrawingFixtures.DAY_ONE.plusSeconds(750)), 1e-9);
    }

    @Test void theNightHasNoWidth() {
        // 08:55 + 5 minutes closes the last candle of day one; the night up to day two collapses to index 12.
        assertEquals(12, axis.index(Instant.parse("2026-03-02T09:00:00Z")), 1e-9);
        assertEquals(12, axis.index(Instant.parse("2026-03-02T22:00:00Z")), 1e-9);
    }

    @Test void extrapolatesBeforeTheFirstAndAfterTheLastCandle() {
        assertEquals(-2, axis.index(DrawingFixtures.DAY_ONE.minusSeconds(600)), 1e-9);
        assertEquals(26, axis.index(DrawingFixtures.DAY_TWO.plusSeconds(300L * 14)), 1e-9);
        assertEquals(DrawingFixtures.DAY_TWO.plusSeconds(300L * 14), axis.time(26));
        assertEquals(DrawingFixtures.DAY_ONE.minusSeconds(600), axis.time(-2));
    }

    @Test void timeIsTheInverseOfIndex() {
        for (double index = -3; index < 30; index += 0.25) {
            assertEquals(index, axis.index(axis.time(index)), 1e-6, "index " + index);
        }
    }

    @Test void theSameInstantKeepsItsDayInAnotherInterval() {
        TradingTimeAxis daily = TradingTimeAxis.of(DrawingFixtures.dailyCandles(), AggregationPeriod.ONE_DAY);
        Instant tenPast = DrawingFixtures.DAY_TWO.plusSeconds(600);
        double index = daily.index(tenPast);
        assertTrue(index >= 1 && index < 2, "day two in the daily chart: " + index);
    }

    @Test void rejectsUnorderedCandles() {
        assertThrows(IllegalArgumentException.class, () -> new TradingTimeAxis(
                java.util.List.of(DrawingFixtures.DAY_TWO, DrawingFixtures.DAY_ONE), java.time.Duration.ofMinutes(5)));
    }
}
