package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.timesales.TradeFlow.Span;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The sum above the list: over which time, who was in a hurry, more than usual or not, and how it is said. */
class TradeFlowTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Listing LISTING = new Listing(new ListingId("DEMO.X"), "DEMO", "X", "Demo", "EUR", null);
    /** Friday noon in Berlin. */
    private static final Instant NOW = Instant.parse("2026-12-18T11:00:00Z");

    private final List<TradeTick> ticks = new ArrayList<>();

    /** Trades up to {@code until}, one every {@code step}, alternating between ask and bid. */
    private void trades(Instant until, Duration step, int count, int pieces) {
        for (int i = count - 1; i >= 0; i--) ticks.add(new TradeTick(until.minus(step.multipliedBy(i)), new BigDecimal(i % 2 == 0 ? "20.02" : "20.00"), BigDecimal.valueOf(pieces)));
    }

    private Optional<TradeFlow> flow(TimeAndSalesWindow window, boolean open, Span before) {
        TickHistorySnapshot snapshot = new TickHistorySnapshot(LISTING, new TickHistoryRequest(NOW.minus(Duration.ofHours(12)), 2000), ticks, 0, NOW);
        return TradeFlow.of(TimeAndSalesProjection.project(snapshot, new QuoteTrail()), window, NOW, open, BERLIN, before);
    }

    private TradeFlow today(Span before) {
        return flow(TimeAndSalesWindow.TODAY, true, before).orElseThrow();
    }

    private static String told(TradeFlow flow) {
        return TradeText.told(flow, TimeAndSalesWindow.TODAY, "EUR", NOW, BERLIN);
    }

    @Test void thePeriodIsAsShortAsTheTradesAllow() {
        trades(NOW, Duration.ofSeconds(20), 100, 50);
        TradeFlow busy = today(null);
        assertEquals(Span.FIVE_MINUTES, busy.span());
        assertEquals(16, busy.trades());
        assertEquals(0, new BigDecimal("800").compareTo(busy.pieces()));
        assertEquals(0.5, busy.buyers().orElseThrow(), 1e-9);
        assertEquals("Letzte 5 Minuten: 16 Umsätze mit 800 Stück für 16.008 €, 50 % davon Käufe.", told(busy));
        ticks.clear();
        trades(NOW, Duration.ofMinutes(5), 30, 50);
        assertEquals(Span.HOUR, today(null).span());
        ticks.clear();
        trades(NOW, Duration.ofMinutes(40), 5, 50);
        assertEquals(Span.DAY, today(null).span());
        assertEquals("Heute: 5 Umsätze mit 250 Stück für 5.003 €, 50 % davon Käufe.", told(today(null)));
    }

    @Test void thePeriodDoesNotJumpToAndFro() {
        trades(NOW, Duration.ofSeconds(50), 60, 50);
        assertEquals(7, ticks.stream().filter(tick -> !tick.time().isBefore(NOW.minusSeconds(300))).count());
        assertEquals(Span.QUARTER, today(null).span(), "seven trades are too few to begin with");
        assertEquals(Span.QUARTER, today(Span.QUARTER).span());
        assertEquals(Span.FIVE_MINUTES, today(Span.FIVE_MINUTES).span(), "but enough to go on");
    }

    @Test void muchMoreThanBeforeIsWorthAWord() {
        trades(NOW.minus(Duration.ofMinutes(5)), Duration.ofMinutes(1), 120, 50);
        trades(NOW, Duration.ofSeconds(30), 9, 90);
        TradeFlow flow = today(null);
        assertEquals(3.4, flow.pace(), 0.1);
        assertEquals("dreimal so viel wie sonst heute", TradeText.pace(flow).orElseThrow());
        assertTrue(told(flow).endsWith("Käufe, dreimal so viel wie sonst heute."), told(flow));
        ticks.clear();
        trades(NOW, Duration.ofSeconds(20), 400, 50);
        assertTrue(TradeText.pace(today(null)).isEmpty(), "as always");
        ticks.clear();
        trades(NOW.minus(Duration.ofMinutes(5)), Duration.ofMinutes(1), 30, 50);
        trades(NOW, Duration.ofSeconds(20), 12, 500);
        assertTrue(TradeText.pace(today(null)).isEmpty(), "half an hour is no measure");
    }

    @Test void aDayThatIsOverIsToldAsAWhole() {
        trades(NOW.minus(Duration.ofDays(1)), Duration.ofMinutes(1), 60, 10);
        trades(NOW.minus(Duration.ofMinutes(30)), Duration.ofMinutes(1), 40, 100);
        TradeFlow closed = flow(TimeAndSalesWindow.SINCE_YESTERDAY, false, Span.FIVE_MINUTES).orElseThrow();
        assertEquals(Span.DAY, closed.span());
        assertEquals(40, closed.trades(), "of the last day alone");
        assertEquals("Heute", TradeText.span(closed, TimeAndSalesWindow.SINCE_YESTERDAY, NOW, BERLIN));
        Instant saturday = NOW.plus(Duration.ofDays(1)), monday = NOW.plus(Duration.ofDays(3));
        assertEquals("Gestern", TradeText.span(closed, TimeAndSalesWindow.TODAY, saturday, BERLIN));
        assertEquals("Freitag, 18.12.", TradeText.span(closed, TimeAndSalesWindow.TODAY, monday, BERLIN));
        assertEquals("18.12. 11:30:00", TradeText.time(closed.last(), monday, BERLIN));
    }

    @Test void aShortWindowIsNeverSummedUpBeyondItself() {
        trades(NOW, Duration.ofMinutes(2), 5, 10);
        assertEquals("Letzte 10 Minuten", TradeText.span(flow(TimeAndSalesWindow.TEN_MINUTES, true, null).orElseThrow(), TimeAndSalesWindow.TEN_MINUTES, NOW, BERLIN));
        assertTrue(flow(TimeAndSalesWindow.TEN_MINUTES, true, null).orElseThrow().trades() == 5);
        ticks.clear();
        assertTrue(flow(TimeAndSalesWindow.TODAY, true, null).isEmpty());
        ticks.add(new TradeTick(NOW, BigDecimal.TEN, null));
        assertTrue(flow(TimeAndSalesWindow.TODAY, true, null).isEmpty(), "prices without pieces have no sum");
    }

    @Test void aListThatIsCutOffTellsOnlyWhatItHolds() {
        // The list begins 200 seconds ago: what was traded in the last five minutes is not known.
        trades(NOW, Duration.ofSeconds(2), 101, 50);
        TradeFlow part = part(NOW.minusSeconds(240));
        assertEquals(Span.DAY, part.span());
        assertFalse(part.whole());
        assertEquals("Seit 11:56: 101 Umsätze mit 5.050 Stück für 101.051 €, 50 % davon Käufe.", told(part));
        // Twenty minutes hold them.
        ticks.clear();
        trades(NOW, Duration.ofSeconds(10), 121, 50);
        TradeFlow enough = part(NOW.minusSeconds(1300));
        assertEquals(Span.FIVE_MINUTES, enough.span());
        assertTrue(enough.whole());
        // Of the last day nothing is missing when the list reaches back to the one before.
        trades(NOW.minus(Duration.ofDays(1)), Duration.ofMinutes(1), 30, 10);
        assertTrue(TradeFlow.of(list(NOW.minus(Duration.ofDays(1)).minusSeconds(4000), TimeAndSalesWindow.SINCE_YESTERDAY), TimeAndSalesWindow.SINCE_YESTERDAY, NOW, false, BERLIN, null)
                .orElseThrow().whole());
    }

    /** The trades of today, of which only those from a later time on were asked for. */
    private TradeFlow part(Instant start) {
        return TradeFlow.of(list(start, TimeAndSalesWindow.TODAY), TimeAndSalesWindow.TODAY, NOW, true, BERLIN, null).orElseThrow();
    }

    private TimeAndSalesView list(Instant start, TimeAndSalesWindow window) {
        TimeAndSalesView view = TimeAndSalesProjection.project(new TickHistorySnapshot(LISTING, new TickHistoryRequest(start, 2000), ticks, 0, NOW), new QuoteTrail(), window,
                start.minus(Duration.ofHours(3)));
        assertTrue(view.cutOff());
        return view;
    }

    @Test void oneTradeInWords() {
        trades(NOW, Duration.ofSeconds(30), 40, 1200);
        TimeAndSalesView view = TimeAndSalesProjection.project(new TickHistorySnapshot(LISTING, new TickHistoryRequest(NOW, 2000), ticks, 0, NOW), new QuoteTrail());
        assertEquals("1.200 Stück zu 20,02 €, zusammen 24.024,00 €", TradeText.trade(view.rows().getFirst(), "EUR"));
        assertEquals("Groß heißt hier: ab 6.000 Stück. Üblich sind 1.200.", TradeText.large(view).orElseThrow());
        assertEquals("Kauf", TradeText.side(TradeSide.BUYER));
        assertEquals("–", TradeText.side(TradeSide.UNKNOWN));
        assertEquals("1 Umsatz", TradeText.trades(1));
        assertEquals("2.000 Umsätze", TradeText.trades(2000));
    }
}
