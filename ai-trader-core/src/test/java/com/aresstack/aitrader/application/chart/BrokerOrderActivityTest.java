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

    @Test void ordersAndExecutionsKeepTheirFieldsAndTypesFollowThePrices() {
        OrderExecution fill = new OrderExecution(new BigDecimal("4"), new BigDecimal("99.4"),
                START.plus(Duration.ofMinutes(12)), ExecutionBookingStatus.values()[0]);
        TradeActivity activity = BrokerOrderActivity.of(List.of(
                order("1", new BigDecimal("99.5"), null, OrderLifecycleStatus.ACTIVE, List.of(fill)),
                order("2", null, new BigDecimal("97"), OrderLifecycleStatus.UNTRIGGERED, List.of()),
                order("3", new BigDecimal("103"), new BigDecimal("102.5"), OrderLifecycleStatus.ACTIVE, List.of()),
                order("4", null, null, OrderLifecycleStatus.ACTIVE, List.of())));

        assertEquals(List.of(OrderDraft.Type.LIMIT, OrderDraft.Type.STOP, OrderDraft.Type.STOP_LIMIT),
                activity.orders().stream().limit(3).map(TradeActivity.Order::type).toList());
        assertNull(activity.orders().get(3).type(), "an order without prices gets no guessed type");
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
