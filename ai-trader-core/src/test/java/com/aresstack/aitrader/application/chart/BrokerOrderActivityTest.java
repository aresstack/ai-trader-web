package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic orders only: the orders panel's data feeds the chart markers unchanged. */
class BrokerOrderActivityTest {
    private static final Instant START = Instant.parse("2026-12-14T08:00:00Z");

    @Test void ordersAndExecutionsKeepTheirFieldsAndTypesAreNotGuessed() {
        OrderExecution fill = new OrderExecution(new BigDecimal("4"), new BigDecimal("99.4"),
                START.plus(Duration.ofMinutes(12)), ExecutionBookingStatus.values()[0]);
        TradeActivity activity = BrokerOrderActivity.of(List.of(
                order("1", new BigDecimal("99.5"), null, OrderLifecycleStatus.ACTIVE, List.of(fill)),
                order("2", null, new BigDecimal("97"), OrderLifecycleStatus.UNTRIGGERED, List.of()),
                order("3", new BigDecimal("103"), new BigDecimal("102.5"), OrderLifecycleStatus.ACTIVE, List.of()),
                order("4", null, null, OrderLifecycleStatus.ACTIVE, List.of())));

        assertTrue(activity.orders().stream().allMatch(order -> order.type() == null),
                "the broker's type text is not confirmed, so no type is derived from the prices");
        assertEquals(new BigDecimal("103"), activity.orders().get(2).limit());
        assertEquals(new BigDecimal("102.5"), activity.orders().get(2).stop());
        assertEquals(TradeActivity.OrderState.CURRENT, activity.orderState());
        TradeActivity.Order first = activity.orders().get(0);
        assertEquals("SYN", first.instrumentId());
        assertEquals("XETR", first.exchangeId());
        assertEquals(OrderDraft.Side.BUY, first.side());
        assertEquals(new BigDecimal("10"), first.quantity());
        assertEquals(1, activity.executions().size());
        TradeActivity.Execution execution = activity.executions().get(0);
        assertEquals("1", execution.orderId());
        assertEquals(OrderDraft.Side.BUY, execution.side(), "the fill takes the side of its order");
        assertEquals(new BigDecimal("99.4"), execution.price());
        assertTrue(activity.positions().isEmpty());
        assertSame(TradeActivity.EMPTY, BrokerOrderActivity.of(List.of()));
        assertSame(TradeActivity.EMPTY, BrokerOrderActivity.of(null));
    }

    @Test void stateIsCarriedAndUnavailableIsNotAnEmptyList() {
        List<BrokerOrder> orders = List.of(order("1", new BigDecimal("99.5"), null, OrderLifecycleStatus.ACTIVE, List.of()));
        TradeActivity stale = BrokerOrderActivity.of(orders, TradeActivity.OrderState.STALE);
        assertTrue(stale.ordersStale());
        assertEquals(1, stale.orders().size());
        assertTrue(BrokerOrderActivity.of(List.of(), TradeActivity.OrderState.STALE).ordersStale(),
                "an outdated empty list is not 'no orders'");
        assertSame(TradeActivity.UNAVAILABLE, BrokerOrderActivity.of(orders, TradeActivity.OrderState.UNAVAILABLE));
        assertNotEquals(TradeActivity.EMPTY, TradeActivity.UNAVAILABLE);
    }

    @Test void chartDrawsTheOrdersPanelsOrders() {
        Listing xetra = new Listing(new ListingId("SYN.XETR"), "SYN", "XETR", "Xetra", "EUR", BigDecimal.ONE);
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            BigDecimal price = new BigDecimal(100 + i % 3);
            candles.add(new Candle(START.plus(Duration.ofMinutes(5L * i)), price, price.add(BigDecimal.ONE),
                    price.subtract(BigDecimal.ONE), price, BigDecimal.TEN));
        }
        TradeActivity activity = BrokerOrderActivity.of(List.of(
                order("1", new BigDecimal("99.5"), null, OrderLifecycleStatus.ACTIVE, List.of())));
        List<TradeMarker> markers = new ChartTradeMarkers().markers(xetra, activity, TradeLayers.ALL, candles,
                AggregationPeriod.FIVE_MINUTES);
        assertFalse(markers.isEmpty(), "an open limit order of the orders panel shows as a line in the chart");
    }

    private static BrokerOrder order(String id, BigDecimal limit, BigDecimal stop, OrderLifecycleStatus status,
                                     List<OrderExecution> executions) {
        return new BrokerOrder(id, "SYN", "XETR", OrderDraft.Side.BUY, "raw", new BigDecimal("10"), limit, stop, null,
                status, OrderActionState.values()[0], null, executions, START, null);
    }
}
