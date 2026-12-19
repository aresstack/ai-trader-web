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
 *
 * <p>{@code orderState} says how far orders and executions can be trusted; positions come from
 * the portfolio and are not covered by it.
 */
public record TradeActivity(List<Order> orders, List<Execution> executions, List<Position> positions,
                            OrderState orderState) {
    /** How current the orders and executions are. */
    public enum OrderState {
        /** Up to date: followed live, or fetched just now for this request. */
        CURRENT,
        /**
         * Last known state only: live updates were interrupted or are not offered, so orders may
         * have been filled, changed or cancelled since.
         */
        STALE,
        /** No order data for this account (not connected, not offered, failed or still loading). */
        UNAVAILABLE
    }

    /** Nothing to show, and nothing missing. */
    public static final TradeActivity EMPTY = new TradeActivity(List.of(), List.of(), List.of());
    /** No order data could be obtained; not the same as "the account has no orders". */
    public static final TradeActivity UNAVAILABLE =
            new TradeActivity(List.of(), List.of(), List.of(), OrderState.UNAVAILABLE);

    public TradeActivity {
        orders = orders == null ? List.of() : List.copyOf(orders);
        executions = executions == null ? List.of() : List.copyOf(executions);
        positions = positions == null ? List.of() : List.copyOf(positions);
        orderState = orderState == null ? OrderState.UNAVAILABLE : orderState;
    }

    /** Current order data. */
    public TradeActivity(List<Order> orders, List<Execution> executions, List<Position> positions) {
        this(orders, executions, positions, OrderState.CURRENT);
    }

    public TradeActivity withPositions(List<Position> values) {
        return new TradeActivity(orders, executions, values, orderState);
    }

    /** Orders and executions may be outdated and must not be presented as current. */
    public boolean ordersStale() {
        return orderState == OrderState.STALE;
    }

    public boolean isEmpty() {
        return orders.isEmpty() && executions.isEmpty() && positions.isEmpty();
    }

    /**
     * An own order. {@code exchangeId} names the venue it was routed to; {@code currency}
     * the currency of limit and stop. {@code type} is set only when the broker's order type is
     * confirmed, otherwise {@code null} ("unknown"): it is never derived from the prices.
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
