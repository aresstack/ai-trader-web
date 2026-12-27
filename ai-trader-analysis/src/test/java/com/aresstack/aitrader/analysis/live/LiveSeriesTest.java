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

class LiveSeriesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final AggregationPeriod MINUTE = AggregationPeriod.ONE_MINUTE;
    private static final Instant START = Instant.parse("2026-12-22T14:30:00Z");
    private final LiveSeries series = new LiveSeries();

    private static Candle candle(String open, String high, String low, String close, long volume) {
        return new Candle(START, new BigDecimal(open), new BigDecimal(high), new BigDecimal(low), new BigDecimal(close), volume);
    }

    private static Quote trade(String price, String time) {
        return new Quote(new BigDecimal(price), BigDecimal.TEN, Instant.parse("2026-12-22T14:" + time + "Z"));
    }

    private BigDecimal close() {
        return series.candles().getLast().close();
    }

    @Test void aRememberedTradeDoesNotOverwriteACloseTheServerSetAfterwards() {
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        series.trade(trade("10", "30:10"), MINUTE, BERLIN);
        assertEquals(new BigDecimal("10"), close(), "the arriving trade moves the open candle");
        // The server meanwhile knows a later trade at 12; the market-data stream has not delivered it.
        Candle newer = candle("10", "12", "10", "12", 200);
        series.server(List.of(newer), MINUTE, BERLIN);
        assertEquals(List.of(newer), series.candles(), "the server's close stands");
        series.server(List.of(newer), MINUTE, BERLIN);
        assertEquals(List.of(newer), series.candles(), "also when the same list arrives again");
        series.trade(trade("10", "30:10"), MINUTE, BERLIN);
        assertEquals(List.of(newer), series.candles(), "a repeated quote with the old trade is no new trade");
    }

    @Test void aTradeThatArrivedAfterTheServersLastChangeStaysOnTop() {
        Candle open = candle("10", "12", "10", "11", 100);
        series.server(List.of(open), MINUTE, BERLIN);
        series.trade(trade("11.50", "30:40"), MINUTE, BERLIN);
        series.server(List.of(open), MINUTE, BERLIN);
        assertEquals(new BigDecimal("11.50"), close(), "the server has learned nothing since");
        assertEquals(100, series.candles().getLast().volume().intValue(), "volume stays the server's");
    }

    @Test void aTradeTheListCannotContainIsLaidOverIt() {
        series.trade(trade("12.50", "30:40"), MINUTE, BERLIN);
        assertTrue(series.candles().isEmpty(), "no candle without history");
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        assertEquals(candle("10", "12.50", "10", "12.50", 100), series.candles().getLast(), "outside the server's range");

        series.reset();
        series.trade(trade("11.20", "31:05"), MINUTE, BERLIN);
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        assertEquals(2, series.candles().size(), "beyond the last interval it opens the next candle");
        assertEquals(new BigDecimal("11.20"), close());
    }

    @Test void aTradeInsideTheServersRangeBeforeTheFirstListLeavesItsClose() {
        series.trade(trade("11.50", "30:40"), MINUTE, BERLIN);
        Candle open = candle("10", "12", "10", "11", 100);
        assertEquals(List.of(open), series.server(List.of(open), MINUTE, BERLIN));
    }

    @Test void anOlderTradeNeverReplacesANewerOne() {
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        series.trade(trade("11.80", "30:40"), MINUTE, BERLIN);
        List<Candle> before = series.candles();
        assertSame(before, series.trade(trade("10.50", "30:20"), MINUTE, BERLIN));
        assertSame(before, series.trade(new Quote(new BigDecimal("9"), null, null), MINUTE, BERLIN), "no time");
        assertSame(before, series.trade(null, MINUTE, BERLIN));
    }

    @Test void gapsWithinTheDayAreFilledAndTheOpenCandleKeepsItsOpen() {
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        series.trade(new Quote(new BigDecimal("11.20"), null, Instant.parse("2026-12-22T14:33:05Z")), MINUTE, BERLIN);
        assertEquals(4, series.candles().size(), "14:30, two fillers, 14:33");
        assertTrue(CandleGrid.isFiller(series.candles().get(1)));
        List<Candle> filled = series.candles();
        series.trade(new Quote(new BigDecimal("11.40"), null, Instant.parse("2026-12-22T14:33:30Z")), MINUTE, BERLIN);
        Candle last = series.candles().getLast();
        assertEquals(new BigDecimal("11.20"), last.open(), "a candle opened by a quote without a size is no filler");
        assertEquals(new BigDecimal("11.40"), last.close());
        assertEquals(filled.subList(0, 3), series.candles().subList(0, 3));
    }

    @Test void resetForgetsListAndTrade() {
        series.server(List.of(candle("10", "12", "10", "11", 100)), MINUTE, BERLIN);
        series.trade(trade("11.80", "30:40"), MINUTE, BERLIN);
        series.reset();
        assertTrue(series.candles().isEmpty());
        assertTrue(series.trade(trade("11.90", "30:50"), MINUTE, BERLIN).isEmpty());
    }
}
