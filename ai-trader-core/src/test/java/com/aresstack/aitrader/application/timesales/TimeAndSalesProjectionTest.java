package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Direction;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TimeAndSalesProjectionTest {
    private static final Listing LISTING = new Listing(new ListingId("SYNTH.X"), "SYNTH", "X", "Synth", "EUR", null);
    private static final Instant T0 = Instant.parse("2026-12-18T09:00:00Z");

    @Test void emptyWindowHasNoRowsAndNoVwap() {
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(List.of(), 0, 2000), null);
        assertTrue(view.rows().isEmpty());
        assertEquals(0, view.received());
        assertTrue(view.vwap().isEmpty());
        assertTrue(view.lastTrade().isEmpty());
        assertFalse(view.limitReached());
    }

    @Test void singleTradeHasNoDirection() {
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(List.of(tick(0, "100", "10")), 0, 2000), null);
        assertEquals(Direction.FIRST, view.rows().get(0).direction());
        assertNull(view.rows().get(0).change());
    }

    @Test void newestFirstWithDirectionFromDeliveryOrderAndVwap() {
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(List.of(
                tick(0, "100", "10"), tick(1, "102", "30"), tick(2, "101", "5"), tick(3, "101", "5")), 0, 2000), null);
        assertEquals(List.of(Direction.UNCHANGED, Direction.DOWN, Direction.UP, Direction.FIRST),
                view.rows().stream().map(TimeAndSalesView.Row::direction).toList());
        assertEquals(0, new BigDecimal("-1").compareTo(view.rows().get(1).change()));
        // VWAP after the first two trades: (100*10 + 102*30) / 40 = 101.50
        assertEquals(0, new BigDecimal("101.5").compareTo(view.rows().get(2).vwap()));
        assertEquals(0, new BigDecimal("50").compareTo(view.volume()));
        assertEquals(T0.plusSeconds(3), view.lastTrade().orElseThrow());
    }

    @Test void identicalTradesInTheSameMillisecondAreKept() {
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(List.of(
                tick(0, "100", "10"), tick(0, "100", "10")), 0, 2000), null);
        assertEquals(2, view.rows().size(), "no deduplication by time, price and size");
        assertEquals(0, new BigDecimal("20").compareTo(view.volume()));
    }

    @Test void minimumSizeHidesRowsButKeepsVolumeVwapAndDirection() {
        List<TradeTick> ticks = List.of(tick(0, "100", "10"), tick(1, "102", "30"), tick(2, "103", "5"));
        TimeAndSalesView all = TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), BigDecimal.ZERO);
        TimeAndSalesView large = TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), new BigDecimal("20"));
        assertEquals(1, large.rows().size());
        assertEquals(2, large.filtered());
        assertEquals(Direction.UP, large.rows().get(0).direction(), "change still relative to the hidden trade before");
        assertEquals(all.volume(), large.volume());
        assertEquals(all.vwap(), large.vwap());
    }

    @Test void tradesWithoutSizeAreShownButNotCountedAndHiddenByAFilter() {
        List<TradeTick> ticks = List.of(tick(0, "100", null), tick(1, "101", "10"));
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), null);
        assertEquals(2, view.rows().size());
        assertEquals(1, view.withoutSize());
        assertEquals(0, new BigDecimal("101").compareTo(view.vwap().orElseThrow()));
        assertNull(view.rows().get(1).vwap(), "no VWAP before any sized trade");
        assertEquals(1, TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), BigDecimal.ONE).rows().size());
    }

    @Test void lateDeliveryIsMarkedNotResorted() {
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(List.of(
                tick(5, "100", "1"), tick(2, "99", "1")), 0, 2000), null);
        assertEquals(T0.plusSeconds(2), view.rows().get(0).time(), "delivery order reversed, not sorted by time");
        assertTrue(view.rows().get(0).outOfOrder());
        assertFalse(view.rows().get(1).outOfOrder());
        assertEquals(T0.plusSeconds(5), view.lastTrade().orElseThrow());
    }

    @Test void fullAnswerAndIncompleteEntriesAreReported() {
        List<TradeTick> ticks = new ArrayList<>();
        for (int i = 0; i < 1999; i++) ticks.add(tick(i, "100", "1"));
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(ticks, 1, 2000), null);
        assertTrue(view.limitReached());
        assertEquals(1, view.incomplete());
        assertEquals(1999, view.rows().size());
        assertFalse(TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), null).limitReached());
    }

    private static TickHistorySnapshot snapshot(List<TradeTick> ticks, int incomplete, int limit) {
        return new TickHistorySnapshot(LISTING, new TickHistoryRequest(T0.minusSeconds(600), limit), ticks, incomplete, T0);
    }

    private static TradeTick tick(int second, String price, String size) {
        return new TradeTick(T0.plusSeconds(second), new BigDecimal(price), size == null ? null : new BigDecimal(size));
    }
}
