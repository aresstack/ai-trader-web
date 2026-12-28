package com.aresstack.aitrader.analysis.live;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LiveCandlesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant MINUTE = Instant.parse("2026-12-22T14:30:00Z");
    private static final Candle OPEN = candle(MINUTE, "76.70", "76.70", "76.70", "76.70", 100);

    private static Candle candle(Instant time, String open, String high, String low, String close, long volume) {
        return new Candle(time, new BigDecimal(open), new BigDecimal(high), new BigDecimal(low), new BigDecimal(close), volume);
    }

    private static Quote trade(String price, String seconds, long size) {
        return new Quote(new BigDecimal(price), BigDecimal.valueOf(size), Instant.parse("2026-12-22T14:" + seconds + "Z"));
    }

    @Test void tradesInsideTheIntervalMoveHighLowAndCloseButNotTheVolume() {
        List<Candle> candles = List.of(OPEN);
        candles = LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.74", "30:05", 50));
        candles = LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.68", "30:12", 20));
        candles = LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.78", "30:34", 10));
        candles = LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.72", "30:59", 5));
        assertEquals(1, candles.size(), "the same minute");
        assertEquals(candle(MINUTE, "76.70", "76.78", "76.68", "76.72", 100), candles.get(0), "volume stays the server's");
    }

    @Test void aTradeAfterTheIntervalOpensTheNextCandleAlignedToTheMinute() {
        List<Candle> candles = LiveCandles.apply(List.of(OPEN), AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.80", "31:07", 40));
        assertEquals(2, candles.size());
        assertEquals(candle(Instant.parse("2026-12-22T14:31:00Z"), "76.80", "76.80", "76.80", "76.80", 40), candles.get(1));
        assertEquals(OPEN, candles.get(0), "the finished candle is untouched");
    }

    @Test void olderTimelessOrIdenticalTradesChangeNothing() {
        List<Candle> candles = List.of(OPEN);
        assertSame(candles, LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("70", "29:59", 1)), "older than the open candle");
        assertSame(candles, LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, new Quote(new BigDecimal("80"), null, null)), "no time");
        assertSame(candles, LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, trade("76.70", "30:20", 1)), "same prices");
        assertSame(candles, LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, null));
        assertSame(candles, LiveCandles.apply(candles, null, BERLIN, trade("76.70", "30:20", 1)));
    }

    @Test void anEmptyListStartsWithTheTradeAndDailyCandlesAlignToTheLocalDay() {
        Quote trade = trade("76.70", "30:05", 7);
        List<Candle> minute = LiveCandles.apply(List.of(), AggregationPeriod.ONE_MINUTE, BERLIN, trade);
        assertEquals(MINUTE, minute.get(0).time());
        assertEquals(BigDecimal.valueOf(7), minute.get(0).volume());
        List<Candle> daily = LiveCandles.apply(List.of(), AggregationPeriod.ONE_DAY, BERLIN, trade);
        assertEquals(Instant.parse("2026-12-21T23:00:00Z"), daily.get(0).time(), "midnight in Berlin");
        assertEquals(Instant.parse("2026-12-22T14:30:00Z"), LiveCandles.intervalStart(Instant.parse("2026-12-22T14:34:59Z"), AggregationPeriod.FIVE_MINUTES, BERLIN));
    }

    @Test void aRealCandleWithoutVolumeKeepsItsOpen() {
        Quote first = new Quote(new BigDecimal("100"), null, Instant.parse("2026-12-22T14:30:05Z"));
        Quote second = new Quote(new BigDecimal("102"), null, Instant.parse("2026-12-22T14:30:20Z"));
        List<Candle> candles = LiveCandles.apply(List.of(), AggregationPeriod.ONE_MINUTE, BERLIN, first);
        candles = LiveCandles.apply(candles, AggregationPeriod.ONE_MINUTE, BERLIN, second);
        assertEquals(candle(MINUTE, "100", "102", "100", "102", 0), candles.get(0), "quotes without a size");
        List<Candle> index = LiveCandles.apply(List.of(candle(MINUTE, "100", "100", "100", "100", 0)), AggregationPeriod.ONE_MINUTE, BERLIN, second);
        assertEquals(candle(MINUTE, "100", "102", "100", "102", 0), index.get(0), "a flat server candle without volume, as for an index");
    }

    @Test void reportsWhetherATradeLiesBeyondTheLastInterval() {
        assertFalse(LiveCandles.afterLastInterval(List.of(OPEN), AggregationPeriod.ONE_MINUTE, trade("1", "30:59", 1)));
        assertTrue(LiveCandles.afterLastInterval(List.of(OPEN), AggregationPeriod.ONE_MINUTE, trade("1", "31:00", 1)));
        assertFalse(LiveCandles.afterLastInterval(List.of(OPEN), AggregationPeriod.ONE_MINUTE, null));
        assertTrue(LiveCandles.afterLastInterval(List.of(), AggregationPeriod.ONE_MINUTE, trade("1", "31:00", 1)));
    }
}
