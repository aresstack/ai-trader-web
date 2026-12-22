package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class IntradayHistoryTest {
    private final Listing listing = new Listing(new ListingId("fra"), "520000", "FRA", "Frankfurt", "EUR", BigDecimal.ONE);
    private final Instant start = Instant.parse("2026-12-22T14:25:00Z");
    private Consumer<TickHistorySnapshot> feed;
    private HistoricalDataSnapshot result;
    private boolean closed;

    private Subscription open(AggregationPeriod period) {
        HistoricalDataPort source = new HistoricalDataPort() {
            public HistoricalDataSnapshot load(Listing value, HistoryRequest request) {
                var price = new BigDecimal("76.72");
                var first = new Candle(start.minusSeconds(26400), price, price, price, price, 0);
                return new HistoricalDataSnapshot(value, period, List.of(first), null, null);
            }

            public Subscription subscribe(Listing value, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> receive, Consumer<Throwable> error) {
                receive.accept(load(value, request));
                return () -> {};
            }
        };
        var chart = new IntradayHistory(source, (value, request, receive, error) -> {
            feed = receive;
            return () -> closed = true;
        });
        return chart.subscribe(listing, new HistoryRequest(LocalDate.of(2026, 12, 22), period),
                snapshot -> result = snapshot, error -> fail(error));
    }

    private TradeTick trade(long seconds, String price) {
        return new TradeTick(start.plusSeconds(seconds), new BigDecimal(price), BigDecimal.TEN);
    }

    private void send(int limit, TradeTick... ticks) {
        feed.accept(new TickHistorySnapshot(listing, new TickHistoryRequest(start, limit),
                List.of(ticks), 0, start.plusSeconds(90)));
    }

    @Test void refreshesSameMinuteWithoutDoubleCountingAndStartsNextMinute() {
        var stream = open(AggregationPeriod.ONE_MINUTE);
        var first = trade(1, "76.72");
        var second = trade(4, "76.75");
        send(100, first);
        assertEquals(2, result.candles().size());
        send(100, second, first);
        send(100, second, first);
        assertEquals(2, result.candles().size());
        assertEquals(second.price(), result.candles().getLast().close());
        assertEquals(new BigDecimal("20"), result.candles().getLast().volume());
        send(100, first, second, trade(60, "76.70"));
        assertEquals(3, result.candles().size());
        stream.close();
        assertTrue(closed);
    }

    @Test void leavesEmptySecondsEmpty() {
        open(AggregationPeriod.ONE_SECOND);
        send(100, trade(1, "76.72"), trade(58, "76.75"));
        assertEquals(3, result.candles().size());
        assertEquals(start.plusSeconds(58), result.candles().getLast().time());
    }

    @Test void skipsPartialMinuteOfLimitedWindow() {
        open(AggregationPeriod.ONE_MINUTE);
        send(2, trade(1, "76.72"), trade(60, "76.75"));
        assertEquals(2, result.candles().size());
        assertEquals(start.plusSeconds(60), result.candles().getLast().time());
    }

    @Test void leavesLongerPeriodsAlone() {
        open(AggregationPeriod.FIVE_MINUTES);
        assertNull(feed);
    }
}
