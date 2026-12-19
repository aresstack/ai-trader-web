package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Read-only snapshot of one account's own trading activity as the chart needs it: orders,
 * executions and held positions. Fields the broker did not deliver stay {@code null};
 * {@link ChartTradeMarkers} then leaves the item out instead of guessing.
 */
public record TradeActivity(List<Order> orders, List<Execution> executions, List<Position> positions) {
    public static final TradeActivity EMPTY = new TradeActivity(List.of(), List.of(), List.of());

    public TradeActivity {
        orders = orders == null ? List.of() : List.copyOf(orders);
        executions = executions == null ? List.of() : List.copyOf(executions);
        positions = positions == null ? List.of() : List.copyOf(positions);
    }

    public TradeActivity withPositions(List<Position> values) {
        return new TradeActivity(orders, executions, values);
    }

    public boolean isEmpty() {
        return orders.isEmpty() && executions.isEmpty() && positions.isEmpty();
    }

    /**
     * An own order. {@code exchangeId} names the venue it was routed to; {@code currency}
     * the currency of limit and stop.
     */
    public record Order(String id, String instrumentId, String exchangeId, String currency,
                        OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity,
                        BigDecimal limit, BigDecimal stop, OrderLifecycleStatus status) {
    }

    /** One partial or full fill of an own order. */
    public record Execution(String orderId, String instrumentId, String exchangeId, String currency,
                            OrderDraft.Side side, BigDecimal quantity, BigDecimal price, Instant time,
                            ExecutionBookingStatus bookingStatus) {
    }

    /** A held position with its average entry price in {@code currency}. */
    public record Position(String instrumentId, BigDecimal quantity, BigDecimal averageCost, String currency) {
    }
}
