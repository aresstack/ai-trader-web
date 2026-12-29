package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketTonalityTest {
    /** Candles along a zigzag: a start and then pairs of (number of candles, price reached). */
    private static List<Candle> path(double start, double... legs) {
        List<Candle> candles = new ArrayList<>();
        double price = start;
        Instant time = Instant.parse("2026-12-29T08:00:00Z");
        for (int leg = 0; leg < legs.length; leg += 2) {
            int count = (int) legs[leg];
            double step = (legs[leg + 1] - price) / count;
            for (int i = 0; i < count; i++) {
                double open = price;
                price += step;
                candles.add(new Candle(time, BigDecimal.valueOf(open), BigDecimal.valueOf(Math.max(open, price) + 0.2),
                        BigDecimal.valueOf(Math.min(open, price) - 0.2), BigDecimal.valueOf(price), 0L));
                time = time.plusSeconds(60);
            }
        }
        return candles;
    }

    private static final List<Candle> UP = path(100, 8, 106, 6, 103, 8, 110, 6, 107, 8, 115, 6, 112, 8, 120);
    private static final List<Candle> DOWN = path(120, 8, 114, 6, 117, 8, 110, 6, 113, 8, 105, 6, 108, 8, 100);

    @Test void theRunningTrendPicksTheScale() {
        assertEquals(Tonality.MAJOR, MarketTonality.of(UP, UP.size()));
        assertEquals(Tonality.MINOR, MarketTonality.of(DOWN, DOWN.size()));
        assertEquals(Tonality.NEUTRAL, MarketTonality.of(path(100, 5, 101, 5, 100, 5, 101, 5, 100, 5, 101, 5, 100), 30));
        assertEquals(Tonality.NEUTRAL, MarketTonality.of(List.of(), 0));
    }

    @Test void aTrendIsHeardOnlyOnceEnoughCandlesHaveClosed() {
        assertEquals(Tonality.NEUTRAL, MarketTonality.of(UP, 10), "one leg up is no trend yet");
        assertEquals(MarketTonality.of(PatternSeries.of(UP, 30)), MarketTonality.of(UP.subList(0, 30), 30),
                "candles after the closed ones are never read");
    }

    @Test void theUsualRangeIsTheMeanOfTheLastClosedCandles() {
        List<Candle> candles = path(100, 4, 104, 4, 100);
        // Every candle moves one point and has 0.2 above and below.
        assertEquals(1.4, MarketTonality.usualRange(candles, candles.size()), 1e-9);
        assertEquals(0, MarketTonality.usualRange(List.of(), 0), 1e-9);
    }
}
