package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.timesales.TimeAndSalesView.Direction;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TimeAndSalesProjectionTest {
    private static final Listing LISTING = new Listing(new ListingId("SYNTH.X"), "SYNTH", "X", "Synth", "EUR", null);
    private static final Instant T0 = Instant.parse("2026-12-18T09:00:00Z");

    private final QuoteTrail quotes = new QuoteTrail();

    @Test void emptyWindowHasNoRowsAndNoVwap() {
        TimeAndSalesView view = view(List.of());
        assertTrue(view.rows().isEmpty());
        assertTrue(view.vwap().isEmpty());
        assertTrue(view.lastTrade().isEmpty());
        assertFalse(view.cutOff());
    }

    @Test void singleTradeHasNoDirectionAndNoSide() {
        TimeAndSalesView.Row row = view(List.of(tick(0, "100", "10"))).rows().getFirst();
        assertEquals(Direction.FIRST, row.direction());
        assertNull(row.change());
        assertEquals(TradeSide.UNKNOWN, row.side());
    }

    @Test void newestFirstWithDirectionAndVwap() {
        TimeAndSalesView view = view(List.of(tick(0, "100", "10"), tick(1, "102", "30"), tick(2, "101", "5"), tick(3, "101", "5")));
        assertEquals(List.of(Direction.UNCHANGED, Direction.DOWN, Direction.UP, Direction.FIRST), view.rows().stream().map(TimeAndSalesView.Row::direction).toList());
        assertEquals(0, new BigDecimal("-1").compareTo(view.rows().get(1).change()));
        // VWAP after the first two trades: (100*10 + 102*30) / 40 = 101.50
        assertEquals(0, new BigDecimal("101.5").compareTo(view.rows().get(2).vwap()));
        assertEquals(0, new BigDecimal("50").compareTo(view.volume()));
        assertEquals(T0.plusSeconds(3), view.lastTrade().orElseThrow());
    }

    @Test void identicalTradesInTheSameMillisecondAreKept() {
        TimeAndSalesView view = view(List.of(tick(0, "100", "10"), tick(0, "100", "10")));
        assertEquals(2, view.rows().size(), "no deduplication by time, price and size");
        assertEquals(0, new BigDecimal("20").compareTo(view.volume()));
    }

    @Test void theListIsChronologicalEvenWhenOneTradeArrivesLate() {
        TimeAndSalesView view = view(List.of(tick(0, "100", "1"), tick(5, "101", "2"), tick(2, "99", "3"), tick(5, "102", "4")));
        assertEquals(List.of("4", "2", "3", "1"), view.rows().stream().map(row -> row.size().toPlainString()).toList(), "of one moment, as delivered");
        assertEquals(Direction.DOWN, view.rows().get(2).direction());
    }

    @Test void anEntryWithoutPiecesIsAPriceAndNoTrade() {
        TimeAndSalesView view = view(List.of(tick(0, "100", null), tick(1, "101", "10"), tick(2, "99", "0"), tick(3, "102", "5")));
        assertEquals(List.of("5", "10"), view.rows().stream().map(row -> row.size().toPlainString()).toList());
        assertEquals(Direction.UP, view.rows().getFirst().direction(), "compared with the trade before, not with the price between them");
        // A venue that never says how many: then the prices are all there is.
        TimeAndSalesView prices = view(List.of(tick(0, "100", null), tick(1, "101", null)));
        assertEquals(2, prices.rows().size());
        assertTrue(prices.vwap().isEmpty() && prices.usual().isEmpty());
        assertEquals(BigDecimal.ZERO, prices.rows().getFirst().value());
    }

    @Test void theMoveOfThePriceTellsTheSideWhereNothingElseDoes() {
        TimeAndSalesView view = view(List.of(tick(0, "100", "1"), tick(1, "101", "1"), tick(2, "101", "1"), tick(3, "100", "1"), tick(4, "100", "1")));
        assertEquals(List.of(TradeSide.SELLER, TradeSide.SELLER, TradeSide.BUYER, TradeSide.BUYER, TradeSide.UNKNOWN),
                view.rows().stream().map(TimeAndSalesView.Row::side).toList());
    }

    @Test void bidAndAskSeenBeforeTheTradeTellMore() {
        quote(1, "99", "101");
        quote(3, "101", "103");
        TimeAndSalesView view = view(List.of(tick(0, "100", "1"), tick(2, "101", "1"), tick(4, "101", "1"), tick(5, "102", "1"), tick(6, "104", "1")));
        // The same price twice: first it was the ask, then the bid. In the very middle the price move decides.
        assertEquals(List.of(TradeSide.BUYER, TradeSide.BUYER, TradeSide.SELLER, TradeSide.BUYER, TradeSide.UNKNOWN),
                view.rows().stream().map(TimeAndSalesView.Row::side).toList());
    }

    @Test void afterAnInterruptionTheLastQuoteTellsNothingMore() {
        quote(1, "99", "101");
        quote(3, "101", "103");
        quotes.interrupted();
        quotes.interrupted();
        assertEquals(TradeSide.BUYER, quotes.side(tick(2, "101", "1")), "what was seen before the line broke still counts for the trades of that time");
        assertEquals(TradeSide.UNKNOWN, quotes.side(tick(4, "101", "1")));
        quote(6, "101", "103");
        assertEquals(TradeSide.SELLER, quotes.side(tick(7, "101", "1")), "the same prices as before the interruption count again");
    }

    @Test void theLastMinutesStayTheLastMinutes() {
        List<TradeTick> ticks = List.of(tick(0, "100", "10"), tick(60, "101", "20"), tick(120, "102", "30"));
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(ticks, 0, 3), quotes, TimeAndSalesWindow.TEN_MINUTES, T0.plusSeconds(60));
        assertEquals(2, view.rows().size());
        assertEquals(0, new BigDecimal("50").compareTo(view.volume()));
        assertEquals(T0.plusSeconds(60), view.since());
        assertFalse(view.cutOff(), "nothing is missing in the time that is shown");
        assertTrue(TimeAndSalesProjection.project(snapshot(ticks, 0, 3), quotes, TimeAndSalesWindow.TEN_MINUTES, T0).cutOff());
    }

    @Test void aListOfWhichOnlyTheNewestPartWasAskedForIsCutOff() {
        List<TradeTick> ticks = List.of(tick(0, "100", "10"), tick(60, "101", "20"));
        TickHistorySnapshot part = snapshot(ticks, 0, 2000);
        Instant opening = part.request().start().minusSeconds(3600);
        for (TimeAndSalesWindow window : TimeAndSalesWindow.values()) {
            assertTrue(TimeAndSalesProjection.project(part, quotes, window, opening).cutOff(), window + " began an hour before");
            assertFalse(TimeAndSalesProjection.project(part, quotes, window, part.request().start()).cutOff());
        }
        // Nobody has traded today: the trades of the days before are all there.
        TimeAndSalesView before = TimeAndSalesProjection.project(part, quotes, TimeAndSalesWindow.TODAY, T0.plusSeconds(3600));
        assertEquals(2, before.rows().size());
        assertFalse(before.cutOff());
    }

    @Test void aQuoteOfTheSameMomentMayBeTheAnswerToTheTrade() {
        quote(0, "99", "101");
        quote(2, "101", "103");
        assertEquals(TradeSide.BUYER, quotes.side(tick(2, "101", "1")));
        // Orders without a limit and crossed prices say nothing.
        quote(3, "0", "101");
        quote(4, "105", "104");
        assertEquals(TradeSide.SELLER, quotes.side(tick(5, "101", "1")));
        assertEquals(TradeSide.UNKNOWN, quotes.side(tick(0, "101", "1")), "nothing was seen before it");
    }

    @Test void largeIsWhatStandsOutAmongTheTradesOfTheList() {
        List<TradeTick> ticks = new ArrayList<>();
        for (int i = 0; i < 97; i++) ticks.add(tick(i, "50", String.valueOf(80 + i % 41)));
        ticks.add(tick(100, "50", "600"));
        ticks.add(tick(101, "50", "2000"));
        ticks.add(tick(102, "50", "300"));
        TimeAndSalesView view = view(ticks);
        assertEquals(100, view.usual().orElseThrow().doubleValue(), 3);
        assertEquals(List.of("2000", "600"), view.rows(TradeFilter.LARGE).stream().map(row -> row.size().toPlainString()).toList());
        assertEquals(1, view.weight(view.rows().get(1)));
        assertEquals(0.2, view.weight(view.rows().getLast()), 0.05);
        assertEquals(3, view.rows(TradeFilter.from(BigDecimal.valueOf(300))).size());
        assertEquals(100, view.rows(TradeFilter.ALL).size());
        // The same pieces for pennies move nobody.
        assertEquals(0, view(ticks.stream().map(tick -> new TradeTick(tick.time(), new BigDecimal("0.02"), tick.size())).toList()).rows(TradeFilter.LARGE).size());
    }

    @Test void withAHandfulOfTradesNothingIsLarge() {
        TimeAndSalesView view = view(List.of(tick(0, "2.10", "100"), tick(1, "2.12", "5000"), tick(2, "2.10", "250")));
        assertTrue(view.largeFrom().isEmpty());
        assertTrue(view.rows(TradeFilter.LARGE).isEmpty());
        assertEquals(1, view.weight(view.rows().get(1)));
        assertEquals(0.02, view.weight(view.rows().getLast()), 1e-9);
    }

    @Test void fullAnswerAndIncompleteEntriesAreReported() {
        List<TradeTick> ticks = new ArrayList<>();
        for (int i = 0; i < 1999; i++) ticks.add(tick(i, "100", "1"));
        TimeAndSalesView view = TimeAndSalesProjection.project(snapshot(ticks, 1, 2000), quotes);
        assertTrue(view.cutOff());
        assertEquals(1, view.incomplete());
        assertEquals(1999, view.rows().size());
        assertFalse(TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), quotes).cutOff());
    }

    private TimeAndSalesView view(List<TradeTick> ticks) {
        return TimeAndSalesProjection.project(snapshot(ticks, 0, 2000), quotes);
    }

    private void quote(int second, String bid, String ask) {
        Instant time = T0.plusSeconds(second);
        quotes.add(new MarketDataSnapshot(LISTING, "", Optional.empty(), Optional.of(new Quote(new BigDecimal(bid), BigDecimal.TEN, time)),
                Optional.of(new Quote(new BigDecimal(ask), BigDecimal.TEN, time)), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), time));
    }

    private static TickHistorySnapshot snapshot(List<TradeTick> ticks, int incomplete, int limit) {
        return new TickHistorySnapshot(LISTING, new TickHistoryRequest(T0.minusSeconds(600), limit), ticks, incomplete, T0);
    }

    private static TradeTick tick(int second, String price, String size) {
        return new TradeTick(T0.plusSeconds(second), new BigDecimal(price), size == null ? null : new BigDecimal(size));
    }
}
