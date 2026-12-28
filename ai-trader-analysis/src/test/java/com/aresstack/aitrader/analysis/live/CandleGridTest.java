package com.aresstack.aitrader.analysis.live;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CandleGridTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static Candle candle(String time, String close, long volume) {
        BigDecimal price = new BigDecimal(close);
        return new Candle(Instant.parse(time), price.subtract(BigDecimal.ONE), price.add(BigDecimal.ONE), price.subtract(BigDecimal.TWO), price, volume);
    }

    @Test void fillsTheMinutesWithoutATradeFlatOnThePreviousClose() {
        List<Candle> sparse = List.of(candle("2026-12-22T15:40:00Z", "162.50", 300), candle("2026-12-22T15:44:00Z", "162.70", 120));
        List<Candle> dense = CandleGrid.fill(sparse, AggregationPeriod.ONE_MINUTE, BERLIN);
        assertEquals(5, dense.size(), "15:40, three fillers, 15:44");
        Candle filler = dense.get(1);
        assertEquals(Instant.parse("2026-12-22T15:41:00Z"), filler.time());
        assertEquals(new BigDecimal("162.50"), filler.open());
        assertEquals(filler.open(), filler.high());
        assertEquals(filler.open(), filler.low());
        assertEquals(filler.open(), filler.close());
        assertEquals(BigDecimal.ZERO, filler.volume());
        assertTrue(CandleGrid.isFiller(filler));
        assertFalse(CandleGrid.isFiller(sparse.get(0)));
        assertSame(sparse.get(1), dense.get(4), "real candles are untouched");
    }

    @Test void neverFillsAcrossTheNightNorDailyCandlesNorAdjacentCandles() {
        List<Candle> overnight = List.of(candle("2026-12-22T16:34:00Z", "162.50", 10), candle("2026-12-23T08:00:00Z", "163.00", 10));
        assertSame(overnight, CandleGrid.fill(overnight, AggregationPeriod.ONE_MINUTE, BERLIN), "a new day starts fresh");
        List<Candle> daily = List.of(candle("2026-12-18T23:00:00Z", "160", 10), candle("2026-12-21T23:00:00Z", "161", 10));
        assertSame(daily, CandleGrid.fill(daily, AggregationPeriod.ONE_DAY, BERLIN));
        List<Candle> adjacent = List.of(candle("2026-12-22T15:40:00Z", "1", 1), candle("2026-12-22T15:41:00Z", "2", 1));
        assertSame(adjacent, CandleGrid.fill(adjacent, AggregationPeriod.ONE_MINUTE, BERLIN));
        assertEquals(1, CandleGrid.fill(adjacent.subList(0, 1), AggregationPeriod.ONE_MINUTE, BERLIN).size(), "a single candle has no gap");
    }

    @Test void fiveMinuteCandlesFillInFiveMinuteSteps() {
        List<Candle> sparse = List.of(candle("2026-12-22T08:00:00Z", "10", 1), candle("2026-12-22T08:15:00Z", "11", 1));
        List<Candle> dense = CandleGrid.fill(sparse, AggregationPeriod.FIVE_MINUTES, BERLIN);
        assertEquals(4, dense.size());
        assertEquals(Instant.parse("2026-12-22T08:10:00Z"), dense.get(2).time());
    }

    @Test void aTradeInsideAFillerReplacesItWithARealCandle() {
        List<Candle> dense = CandleGrid.fill(List.of(candle("2026-12-22T15:40:00Z", "162.50", 300), candle("2026-12-22T15:44:00Z", "162.70", 120)),
                AggregationPeriod.ONE_MINUTE, BERLIN).subList(0, 3);
        var trade = new com.aresstack.aitrader.domain.MarketDataSnapshot.Quote(new BigDecimal("162.60"), BigDecimal.TEN, Instant.parse("2026-12-22T15:42:30Z"));
        List<Candle> updated = LiveCandles.apply(dense, AggregationPeriod.ONE_MINUTE, BERLIN, trade, true);
        Candle last = updated.get(updated.size() - 1);
        assertEquals(Instant.parse("2026-12-22T15:42:00Z"), last.time());
        assertEquals(new BigDecimal("162.60"), last.open(), "the first trade opens the candle, not the filler's close");
        assertEquals(BigDecimal.TEN, last.volume());
    }
}
