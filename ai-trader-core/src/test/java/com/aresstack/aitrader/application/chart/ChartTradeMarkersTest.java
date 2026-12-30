package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic orders, fills and positions only; no real account data. */
class ChartTradeMarkersTest {
    private static final Instant START = Instant.parse("2026-12-14T08:00:00Z");
    private static final Listing XETRA = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);
    private static final List<Candle> CANDLES = candles(12);
    private final ChartTradeMarkers markers = new ChartTradeMarkers();

    @Test void emptyActivityAndEmptyDepotDrawNothing() {
        assertTrue(build(TradeActivity.EMPTY, TradeLayers.ALL).isEmpty());
        assertTrue(build(new TradeActivity(null, null, List.of()), TradeLayers.ALL).isEmpty());
        assertTrue(markers.markers(XETRA, activity(), TradeLayers.ALL, List.of(), AggregationPeriod.FIVE_MINUTES).isEmpty());
        assertTrue(markers.markers(null, activity(), TradeLayers.ALL, CANDLES, AggregationPeriod.FIVE_MINUTES).isEmpty());
    }

    @Test void openOrdersBecomeLinesAndOnlyOpenStatesCount() {
        List<TradeMarker> result = build(new TradeActivity(List.of(
                order("1", Type.LIMIT, Side.BUY, "99.50", null, OrderLifecycleStatus.ACTIVE),
                order("2", Type.STOP, Side.SELL, null, "97", OrderLifecycleStatus.UNTRIGGERED),
                order("3", Type.STOP_LIMIT, Side.BUY, "103", "102.5", OrderLifecycleStatus.ACCEPTED),
                order("4", Type.LIMIT, Side.BUY, "98", null, OrderLifecycleStatus.FILLED),
                order("5", Type.LIMIT, Side.BUY, "98", null, OrderLifecycleStatus.CANCELED),
                order("6", Type.MARKET, Side.BUY, null, null, OrderLifecycleStatus.ACTIVE)), null, null),
                TradeLayers.ALL);
        assertEquals(4, result.size());
        assertMarker(result.get(0), TradeMarker.Kind.LIMIT_ORDER, Side.BUY, "99.50");
        assertMarker(result.get(1), TradeMarker.Kind.STOP_ORDER, Side.SELL, "97");
        assertMarker(result.get(2), TradeMarker.Kind.STOP_ORDER, Side.BUY, "102.5");
        assertMarker(result.get(3), TradeMarker.Kind.LIMIT_ORDER, Side.BUY, "103");
        assertTrue(result.stream().allMatch(marker -> marker.candleIndex() == -1));
    }

    @Test void ordersAtTheSamePriceAndSideMergeLikeTheOriginal() {
        List<TradeMarker> result = build(new TradeActivity(List.of(
                order("1", Type.LIMIT, Side.BUY, "99.5", null, OrderLifecycleStatus.ACTIVE),
                order("2", Type.LIMIT, Side.BUY, "99.50", null, OrderLifecycleStatus.ACTIVE),
                order("3", Type.LIMIT, Side.SELL, "99.5", null, OrderLifecycleStatus.ACTIVE)), null, null),
                TradeLayers.ALL);
        assertEquals(2, result.size());
        assertEquals(0, new BigDecimal("20").compareTo(result.get(0).quantity()));
        assertEquals(2, result.get(0).sources(TradeActivity.Order.class).size());
    }

    @Test void positionsAverageTheirEntryAndNeedTheListingCurrency() {
        List<TradeMarker> result = build(new TradeActivity(null, null, List.of(
                new TradeActivity.Position("SYN", new BigDecimal("10"), new BigDecimal("100"), "EUR"),
                new TradeActivity.Position("SYN", new BigDecimal("30"), new BigDecimal("96"), "EUR"),
                new TradeActivity.Position("SYN", new BigDecimal("5"), new BigDecimal("90"), "USD"),
                new TradeActivity.Position("SYN", new BigDecimal("5"), null, "EUR"),
                new TradeActivity.Position("OTHER", new BigDecimal("5"), new BigDecimal("99"), "EUR"))),
                TradeLayers.ALL);
        assertEquals(1, result.size());
        assertMarker(result.get(0), TradeMarker.Kind.POSITION_ENTRY, Side.BUY, "97");
        assertEquals(0, new BigDecimal("40").compareTo(result.get(0).quantity()));
        Listing withoutCurrency = new Listing(new ListingId("SYN.X"), "SYN", "XETR", "Xetra", "", BigDecimal.ONE);
        assertTrue(markers.markers(withoutCurrency, activity(), new TradeLayers(false, true, false), CANDLES,
                AggregationPeriod.FIVE_MINUTES).isEmpty());
    }

    @Test void aCostInAnotherCurrencyIsDrawnAtTodaysRate() {
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
                List.of(LocalDate.of(2026, 12, 14)), Map.of("USD", new double[]{1.25}))), Clock.fixed(START, ZoneId.of("Europe/Berlin")), Runnable::run);
        Listing nyse = new Listing(new ListingId("SYN.XNYS"), "SYN", "XNYS", "NYSE", "USD", BigDecimal.ONE);
        TradeActivity held = new TradeActivity(null, null, List.of(
                new TradeActivity.Position("SYN", new BigDecimal("10"), new BigDecimal("80"), "EUR"),
                new TradeActivity.Position("SYN", new BigDecimal("30"), new BigDecimal("76"), "EUR")));
        List<TradeMarker> drawn = new ChartTradeMarkers(rates).markers(nyse, held, TradeLayers.ALL, CANDLES, AggregationPeriod.FIVE_MINUTES);
        assertEquals(1, drawn.size());
        assertMarker(drawn.get(0), TradeMarker.Kind.POSITION_ENTRY, Side.BUY, "96.25");
        assertTrue(markers.markers(nyse, held, TradeLayers.ALL, CANDLES, AggregationPeriod.FIVE_MINUTES).isEmpty(), "never at the wrong price");
        assertMarker(new ChartTradeMarkers(rates).markers(XETRA, held, TradeLayers.ALL, CANDLES, AggregationPeriod.FIVE_MINUTES).get(0),
                TradeMarker.Kind.POSITION_ENTRY, Side.BUY, "77");
    }

    @Test void closedOrShortPositionsAreHandled() {
        assertTrue(build(new TradeActivity(null, null, List.of(
                new TradeActivity.Position("SYN", BigDecimal.ZERO, new BigDecimal("100"), "EUR"))), TradeLayers.ALL).isEmpty());
        List<TradeMarker> shortPosition = build(new TradeActivity(null, null, List.of(
                new TradeActivity.Position("SYN", new BigDecimal("-5"), new BigDecimal("101"), "EUR"))), TradeLayers.ALL);
        assertEquals(Side.SELL, shortPosition.get(0).side());
        assertEquals(0, new BigDecimal("5").compareTo(shortPosition.get(0).quantity()));
    }

    @Test void severalExecutionsSitOnTheirCandles() {
        List<TradeMarker> result = build(new TradeActivity(null, List.of(
                fill(Side.BUY, "99.8", "5", START.plusSeconds(60)),
                fill(Side.BUY, "99.8", "7", START.plusSeconds(200)),
                fill(Side.SELL, "101.2", "12", START.plusSeconds(3 * 300 + 10)),
                fill(Side.SELL, "101.2", "3", START.plusSeconds(11 * 300 + 299))), null), TradeLayers.ALL);
        assertEquals(3, result.size());
        assertEquals(0, result.get(0).candleIndex());
        assertEquals(0, new BigDecimal("12").compareTo(result.get(0).quantity()));
        assertEquals(2, result.get(0).sources(TradeActivity.Execution.class).size());
        assertEquals(3, result.get(1).candleIndex());
        assertEquals(11, result.get(2).candleIndex());
    }

    @Test void executionsOutsideTheLoadedCandlesOrWithoutTimeAreLeftOut() {
        assertTrue(build(new TradeActivity(null, List.of(
                fill(Side.BUY, "99", "1", START.minusSeconds(1)),
                fill(Side.BUY, "99", "1", START.plusSeconds(12 * 300)),
                fill(Side.BUY, "99", "1", null)), null), TradeLayers.ALL).isEmpty());
    }

    @Test void otherVenueCurrencyOrImplausibleDataIsNotDrawn() {
        List<TradeActivity.Order> orders = List.of(
                new TradeActivity.Order("a", "SYN", "TGAT", "EUR", Side.BUY, Type.LIMIT, BigDecimal.ONE, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("b", "SYN", null, "EUR", Side.BUY, Type.LIMIT, BigDecimal.ONE, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("c", "SYN", "XETR", "USD", Side.BUY, Type.LIMIT, BigDecimal.ONE, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("d", "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT, BigDecimal.ONE, new BigDecimal("9900"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("e", "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT, BigDecimal.ONE, new BigDecimal("-1"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("f", "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT, BigDecimal.ZERO, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("g", "SYN", "XETR", "EUR", null, Type.LIMIT, BigDecimal.ONE, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE),
                new TradeActivity.Order("h", "SYN", "XETR", "EUR", Side.BUY, Type.LIMIT, BigDecimal.ONE, null, null, OrderLifecycleStatus.ACTIVE));
        assertTrue(build(new TradeActivity(orders, null, null), TradeLayers.ALL).isEmpty());
        TradeActivity.Order missingCurrency = new TradeActivity.Order("i", "SYN", "XETR", null, Side.BUY, Type.LIMIT,
                null, new BigDecimal("99"), null, OrderLifecycleStatus.ACTIVE);
        List<TradeMarker> drawn = build(new TradeActivity(List.of(missingCurrency), null, null), TradeLayers.ALL);
        assertEquals(1, drawn.size());
        assertNull(drawn.get(0).quantity(), "an unknown open quantity is not invented");
    }

    @Test void layersSwitchEachKindSeparately() {
        TradeActivity all = activity();
        assertEquals(3, build(all, TradeLayers.ALL).size());
        assertEquals(List.of(TradeMarker.Kind.LIMIT_ORDER), kinds(build(all, new TradeLayers(true, false, false))));
        assertEquals(List.of(TradeMarker.Kind.POSITION_ENTRY), kinds(build(all, new TradeLayers(false, true, false))));
        assertEquals(List.of(TradeMarker.Kind.EXECUTION), kinds(build(all, new TradeLayers(false, false, true))));
        assertTrue(build(all, TradeLayers.NONE).isEmpty());
    }

    @Test void stateChangesAreReflectedOnRebuild() {
        TradeActivity.Order open = order("1", Type.LIMIT, Side.BUY, "99", null, OrderLifecycleStatus.ACTIVE);
        assertEquals(1, build(new TradeActivity(List.of(open), null, null), TradeLayers.ALL).size());
        TradeActivity.Order filled = order("1", Type.LIMIT, Side.BUY, "99", null, OrderLifecycleStatus.FILLED);
        List<TradeMarker> after = build(new TradeActivity(List.of(filled),
                List.of(fill(Side.BUY, "99", "10", START.plusSeconds(400))), null), TradeLayers.ALL);
        assertEquals(List.of(TradeMarker.Kind.EXECUTION), kinds(after));
    }

    @Test void candleIndexUsesIntervalStarts() {
        assertEquals(-1, ChartTradeMarkers.candleIndex(List.of(), START, AggregationPeriod.FIVE_MINUTES));
        assertEquals(0, ChartTradeMarkers.candleIndex(CANDLES, START, AggregationPeriod.FIVE_MINUTES));
        assertEquals(1, ChartTradeMarkers.candleIndex(CANDLES, START.plusSeconds(300), AggregationPeriod.FIVE_MINUTES));
        assertEquals(1, ChartTradeMarkers.candleIndex(CANDLES, START.plusSeconds(599), AggregationPeriod.FIVE_MINUTES));
        // A gap (overnight) belongs to the candle before it; after the last interval nothing.
        List<Candle> gap = List.of(CANDLES.get(0), new Candle(START.plusSeconds(86_400), BigDecimal.TEN,
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1));
        assertEquals(0, ChartTradeMarkers.candleIndex(gap, START.plusSeconds(3_600), AggregationPeriod.FIVE_MINUTES));
        assertEquals(1, ChartTradeMarkers.candleIndex(gap, START.plusSeconds(86_400 + 299), AggregationPeriod.FIVE_MINUTES));
        assertEquals(-1, ChartTradeMarkers.candleIndex(gap, START.plusSeconds(86_400 + 300), AggregationPeriod.FIVE_MINUTES));
        assertEquals(1, ChartTradeMarkers.candleIndex(gap, START.plusSeconds(86_400 + 3_600), AggregationPeriod.ONE_DAY));
    }

    @Test void ordersWithoutConfirmedTypeShowOnlyTheirReportedPrices() {
        List<TradeMarker> result = build(new TradeActivity(List.of(
                order("1", null, Side.BUY, "99.5", null, OrderLifecycleStatus.ACTIVE),
                order("2", null, Side.SELL, null, "97", OrderLifecycleStatus.ACTIVE),
                order("3", null, Side.BUY, "103", "102.5", OrderLifecycleStatus.ACTIVE),
                order("4", null, Side.BUY, null, null, OrderLifecycleStatus.ACTIVE)), null, null),
                TradeLayers.ALL);
        assertEquals(4, result.size(), "an order without prices draws nothing");
        assertMarker(result.get(0), TradeMarker.Kind.LIMIT_ORDER, Side.BUY, "99.5");
        assertMarker(result.get(1), TradeMarker.Kind.STOP_ORDER, Side.SELL, "97");
        assertMarker(result.get(2), TradeMarker.Kind.STOP_ORDER, Side.BUY, "102.5");
        assertMarker(result.get(3), TradeMarker.Kind.LIMIT_ORDER, Side.BUY, "103");
        assertNull(result.get(0).sources(TradeActivity.Order.class).get(0).type(), "no type is invented");
    }

    @Test void staleOrderDataMarksOrdersAndExecutionsButNotPositions() {
        TradeActivity current = activity();
        assertTrue(build(current, TradeLayers.ALL).stream().noneMatch(TradeMarker::stale));
        TradeActivity stale = new TradeActivity(current.orders(), current.executions(), current.positions(),
                TradeActivity.OrderState.STALE);
        List<TradeMarker> result = build(stale, TradeLayers.ALL);
        assertFalse(result.isEmpty());
        for (TradeMarker marker : result) {
            assertEquals(marker.kind() != TradeMarker.Kind.POSITION_ENTRY, marker.stale(), marker.toString());
        }
        assertTrue(stale.withPositions(List.of()).ordersStale(), "the state survives adding positions");
    }

    private List<TradeMarker> build(TradeActivity activity, TradeLayers layers) {
        return markers.markers(XETRA, activity, layers, CANDLES, AggregationPeriod.FIVE_MINUTES);
    }

    private static TradeActivity activity() {
        return new TradeActivity(
                List.of(order("1", Type.LIMIT, Side.BUY, "99", null, OrderLifecycleStatus.ACTIVE)),
                List.of(fill(Side.BUY, "100", "4", START.plusSeconds(30))),
                List.of(new TradeActivity.Position("SYN", new BigDecimal("4"), new BigDecimal("100"), "EUR")));
    }

    private static TradeActivity.Order order(String id, Type type, Side side, String limit, String stop,
                                             OrderLifecycleStatus status) {
        return new TradeActivity.Order(id, "SYN", "XETR", "EUR", side, type, BigDecimal.TEN,
                limit == null ? null : new BigDecimal(limit), stop == null ? null : new BigDecimal(stop), status);
    }

    private static TradeActivity.Execution fill(Side side, String price, String quantity, Instant time) {
        return new TradeActivity.Execution("o", "SYN", "XETR", "EUR", side, new BigDecimal(quantity),
                new BigDecimal(price), time, ExecutionBookingStatus.BOOKED);
    }

    private static void assertMarker(TradeMarker marker, TradeMarker.Kind kind, Side side, String price) {
        assertEquals(kind, marker.kind());
        assertEquals(side, marker.side());
        assertEquals(0, new BigDecimal(price).compareTo(marker.price()), marker.toString());
    }

    private static List<TradeMarker.Kind> kinds(List<TradeMarker> values) {
        return values.stream().map(TradeMarker::kind).toList();
    }

    private static List<Candle> candles(int count) {
        List<Candle> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BigDecimal open = BigDecimal.valueOf(100 + (i % 3) * 0.5);
            result.add(new Candle(START.plusSeconds(i * 300L), open, open.add(BigDecimal.ONE),
                    open.subtract(BigDecimal.ONE), open.add(new BigDecimal("0.2")), 1000));
        }
        return List.copyOf(result);
    }
}
