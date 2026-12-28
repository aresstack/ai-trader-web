package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class IntradayHistoryTest {
    private final Listing listing = new Listing(new ListingId("fra"), "520000", "FRA", "Frankfurt", "EUR", BigDecimal.ONE);
    private final Instant start = Instant.parse("2026-12-22T14:25:00Z");
    private Consumer<TickHistorySnapshot> feed;
    private Consumer<TickHistorySnapshot> newestFeed;
    /** Trade windows asked for beyond the usual one, by their limit. */
    private final Map<Integer, Consumer<TickHistorySnapshot>> wider = new LinkedHashMap<>();
    private final List<Integer> asked = new ArrayList<>();
    private boolean providerServesWiderWindows;
    private Consumer<HistoricalDataSnapshot> bars;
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
                bars = receive;
                receive.accept(load(value, request));
                return () -> {};
            }
        };
        var chart = new IntradayHistory(source, (value, request, receive, error) -> {
            asked.add(request.limit());
            if (request.limit() == IntradayHistory.NEWEST_LIMIT) {
                newestFeed = receive;
                return () -> {};
            }
            if (request.limit() == TickHistoryRequest.DEFAULT_LIMIT) {
                feed = receive;
                return () -> closed = true;
            }
            if (!providerServesWiderWindows) throw new IllegalStateException("limit not served");
            wider.put(request.limit(), receive);
            return () -> wider.remove(request.limit());
        }, Runnable::run);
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

    @Test void keepsFinishedMinutesWhenTheLimitedWindowMovesOn() {
        open(AggregationPeriod.ONE_MINUTE);
        var a = trade(1, "76.70");
        var b = trade(61, "76.72");
        var c = trade(121, "76.74");
        var d = trade(181, "76.76");
        send(3, a, b, c);
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(120)), times(), "the oldest minute may be cut off");
        send(3, b, c, d);
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(120), start.plusSeconds(180)), times(),
                "the minute seen completely before stays");
        assertEquals(b.price(), result.candles().get(1).close());
    }

    @Test void doesNotKeepAMinuteThatWasNeverSeenCompletely() {
        open(AggregationPeriod.ONE_MINUTE);
        var b1 = trade(61, "76.72");
        var b2 = trade(70, "76.73");
        // The running minute is the newest bucket of the first answer and the cut-off one of the second.
        send(3, trade(1, "76.70"), trade(2, "76.71"), b1);
        send(3, b2, trade(75, "76.74"), trade(121, "76.75"));
        assertEquals(List.of(start.plusSeconds(120)), times());
    }

    @Test void dropsKeptMinutesWhenAnAnswerIsUnusable() {
        open(AggregationPeriod.ONE_MINUTE);
        send(3, trade(1, "76.70"), trade(61, "76.72"), trade(121, "76.74"));
        feed.accept(new TickHistorySnapshot(listing, new TickHistoryRequest(start, 3),
                List.of(trade(61, "76.72"), trade(121, "76.74")), 1, start.plusSeconds(200)));
        assertEquals(1, result.candles().size(), "only the broker's candle");
        send(3, trade(121, "76.74"), trade(181, "76.76"), trade(182, "76.77"));
        assertEquals(List.of(start.plusSeconds(180)), times(), "nothing from before the unusable answer returns");
    }

    private List<Instant> times() {
        return result.candles().stream().skip(1).map(Candle::time).toList();
    }

    private Candle bar(long seconds, String price) {
        var value = new BigDecimal(price);
        return new Candle(start.plusSeconds(seconds), value, value, value, value, 5);
    }

    private void answer(Consumer<TickHistorySnapshot> stream, int limit, TradeTick... ticks) {
        stream.accept(new TickHistorySnapshot(listing, new TickHistoryRequest(start, limit),
                List.of(ticks), 0, start.plusSeconds(900)));
    }

    @Test void movesTheRunningCandleWithTheNewestTradesBetweenTwoAnswersOfTheWindow() {
        open(AggregationPeriod.ONE_MINUTE);
        send(100, trade(1, "76.70"), trade(61, "76.72"));
        answer(newestFeed, 100, trade(1, "76.70"), trade(61, "76.72"), trade(65, "76.80"), trade(70, "76.60"));
        Candle running = result.candles().getLast();
        assertEquals(start.plusSeconds(60), running.time());
        assertEquals(new BigDecimal("76.72"), running.open());
        assertEquals(new BigDecimal("76.80"), running.high());
        assertEquals(new BigDecimal("76.60"), running.low());
        assertEquals(new BigDecimal("76.60"), running.close());
        assertEquals(new BigDecimal("30"), running.volume());

        answer(newestFeed, 100, trade(65, "76.80"), trade(70, "76.60"), trade(125, "76.90"));
        assertEquals(start.plusSeconds(120), result.candles().getLast().time(), "a trade after the minute opens the next candle");
        assertEquals(new BigDecimal("30"), result.candles().get(result.candles().size() - 2).volume(), "nothing is counted twice");

        send(100, trade(1, "76.70"), trade(61, "76.72"), trade(65, "76.80"), trade(70, "76.60"), trade(125, "76.90"), trade(130, "76.95"));
        assertEquals(new BigDecimal("76.95"), result.candles().getLast().close());
        assertEquals(new BigDecimal("20"), result.candles().getLast().volume(), "the window's own answer replaces what was added in between");
        assertEquals(new BigDecimal("30"), result.candles().get(result.candles().size() - 2).volume());
    }

    @Test void ignoresTheNewestTradesUntilTheWindowHasAnswered() {
        open(AggregationPeriod.ONE_MINUTE);
        answer(newestFeed, 100, trade(61, "76.72"));
        assertEquals(1, result.candles().size(), "an opening price is only known from the window");
    }

    @Test void passesOverNewestTradesThatDoNotReachBackToTheLastKnownOne() {
        open(AggregationPeriod.ONE_MINUTE);
        send(100, trade(1, "76.70"), trade(61, "76.72"));
        // Cut off by its limit and starting after the last known trade: trades in between are missing.
        answer(newestFeed, 2, trade(70, "76.80"), trade(75, "76.90"));
        assertEquals(new BigDecimal("76.72"), result.candles().getLast().close());
        assertEquals(new BigDecimal("10"), result.candles().getLast().volume());
        // The same two trades in an answer that reaches back to the known one do count.
        answer(newestFeed, 3, trade(61, "76.72"), trade(70, "76.80"), trade(75, "76.90"));
        assertEquals(new BigDecimal("76.90"), result.candles().getLast().close());
        assertEquals(new BigDecimal("30"), result.candles().getLast().volume());
    }

    @Test void showsNoMinuteWhoseNewestTradesIncludeOneOfUnknownSize() {
        open(AggregationPeriod.ONE_MINUTE);
        send(100, trade(1, "76.70"), trade(61, "76.72"));
        var unknown = new TradeTick(start.plusSeconds(121), new BigDecimal("76.90"), null);
        answer(newestFeed, 100, trade(61, "76.72"), unknown, trade(125, "76.95"), trade(181, "77.00"));
        assertEquals(List.of(start, start.plusSeconds(60), start.plusSeconds(180)), times(), "the minute of the unknown size is left out");
    }

    @Test void decidesNothingFromTheWindowBeforeWhileAWiderOneIsOnItsWay() {
        providerServesWiderWindows = true;
        open(AggregationPeriod.ONE_MINUTE);
        var candles = new HistoricalDataSnapshot(listing, AggregationPeriod.ONE_MINUTE, List.of(bar(0, "76.50"), bar(60, "76.55")), null, null);
        bars.accept(candles);
        send(3, trade(250, "76.74"), trade(310, "76.76"), trade(370, "76.78"));
        int first = 4 * TickHistoryRequest.DEFAULT_LIMIT;
        // The provider's candles arrive again, twice, before the wider window has answered.
        bars.accept(candles);
        bars.accept(candles);
        assertEquals(List.of(first), List.copyOf(wider.keySet()), "still waiting for the window that was asked for");
        assertEquals(first, asked.getLast());
    }

    @Test void widensAFullWindowThatDoesNotReachBackToTheLastCandleOfTheProvider() {
        providerServesWiderWindows = true;
        open(AggregationPeriod.ONE_MINUTE);
        // The provider's candles end at minute 1; the usual window is full and starts in minute 4.
        bars.accept(new HistoricalDataSnapshot(listing, AggregationPeriod.ONE_MINUTE, List.of(bar(0, "76.50"), bar(60, "76.55")), null, null));
        var d = trade(250, "76.74");
        var e = trade(310, "76.76");
        var f = trade(370, "76.78");
        send(3, d, e, f);
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(300), start.plusSeconds(360)), times(), "a hole of three minutes");
        assertEquals(List.of(4 * TickHistoryRequest.DEFAULT_LIMIT), List.copyOf(wider.keySet()), "asked for a wider window");
        assertTrue(closed, "the usual window is let go of meanwhile");

        // The wider window reaches back into minute 1, which the provider's candle covers.
        answer(wider.get(4 * TickHistoryRequest.DEFAULT_LIMIT), 4 * TickHistoryRequest.DEFAULT_LIMIT,
                trade(100, "76.60"), trade(130, "76.62"), trade(190, "76.66"), d, e, f);
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(120), start.plusSeconds(180), start.plusSeconds(240),
                start.plusSeconds(300), start.plusSeconds(360)), times(), "connected without a hole");
        assertEquals(new BigDecimal("76.55"), result.candles().get(1).close(), "the provider's candle is not replaced by a cut-off minute");
        assertTrue(wider.isEmpty(), "the wide window is let go of");
        assertEquals(TickHistoryRequest.DEFAULT_LIMIT, asked.getLast(), "the usual window follows again");

        // The usual window moves on; what the wide one showed stays, and it is not asked for again.
        var g = trade(430, "76.80");
        send(3, e, f, g);
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(120), start.plusSeconds(180), start.plusSeconds(240),
                start.plusSeconds(300), start.plusSeconds(360), start.plusSeconds(420)), times());
        assertTrue(wider.isEmpty());
    }

    @Test void keepsWideningUntilTheProviderGivesNoMore() {
        providerServesWiderWindows = true;
        open(AggregationPeriod.ONE_MINUTE);
        var d = trade(250, "76.74");
        var e = trade(310, "76.76");
        var f = trade(370, "76.78");
        send(3, d, e, f);
        int first = 4 * TickHistoryRequest.DEFAULT_LIMIT;
        // More trades than before, but still far from the provider's last candle (hours earlier).
        answer(wider.get(first), first, trade(190, "76.66"), d, e, f);
        assertEquals(List.of(IntradayHistory.WIDEST_LIMIT), List.copyOf(wider.keySet()));
        // The widest question brings no more: the provider's own limit is reached.
        answer(wider.get(IntradayHistory.WIDEST_LIMIT), IntradayHistory.WIDEST_LIMIT, trade(190, "76.66"), d, e, f);
        assertTrue(wider.isEmpty());
        assertEquals(TickHistoryRequest.DEFAULT_LIMIT, asked.getLast());
        assertEquals(List.of(start.plusSeconds(240), start.plusSeconds(300), start.plusSeconds(360)), times(),
                "the minutes the wider window showed completely stay");
        send(3, d, e, f);
        assertTrue(wider.isEmpty(), "not asked for again");
    }

    @Test void fallsBackToTheUsualWindowWhenTheProviderRefusesAWiderOne() {
        open(AggregationPeriod.ONE_MINUTE);
        send(3, trade(1, "76.70"), trade(61, "76.72"), trade(121, "76.74"));
        assertEquals(List.of(TickHistoryRequest.DEFAULT_LIMIT, IntradayHistory.NEWEST_LIMIT,
                4 * TickHistoryRequest.DEFAULT_LIMIT, TickHistoryRequest.DEFAULT_LIMIT), asked);
        send(3, trade(61, "76.72"), trade(121, "76.74"), trade(181, "76.76"));
        assertEquals(List.of(start.plusSeconds(60), start.plusSeconds(120), start.plusSeconds(180)), times());
        assertEquals(4, asked.size(), "and it stays with that");
    }

    @Test void leavesLongerPeriodsAlone() {
        open(AggregationPeriod.FIVE_MINUTES);
        assertNull(feed);
    }
}
