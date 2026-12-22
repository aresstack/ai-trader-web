package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What the broker confirmed about one order, reduced to what position keeping needs: confirmed
 * quantity, cumulative executions and status. A cancel request alone releases nothing; only a
 * final status does.
 *
 * @param quantity        order quantity the broker confirmed; {@code null} when it reported none
 * @param executed        cumulative executed quantity; {@code null} when unknown
 * @param cancelRequested a change or cancellation is on its way but not confirmed
 * @param limit           the order's limit, otherwise its stop; {@code null} when it has neither or
 *                        the broker reported none. Needed to value an open buy order.
 */
public record BrokerOrderState(String orderId, String instrumentId, OrderDraft.Side side, BigDecimal quantity,
                               BigDecimal executed, OrderLifecycleStatus status, boolean cancelRequested,
                               BigDecimal limit) {
    public BrokerOrderState {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(status, "status");
    }

    /** Without a price, e.g. for a sell order whose reservation only depends on pieces. */
    public BrokerOrderState(String orderId, String instrumentId, OrderDraft.Side side, BigDecimal quantity,
                            BigDecimal executed, OrderLifecycleStatus status, boolean cancelRequested) {
        this(orderId, instrumentId, side, quantity, executed, status, cancelRequested, null);
    }

    public static BrokerOrderState of(BrokerOrder order) {
        return new BrokerOrderState(order.id(), order.instrumentId(), order.side(), order.quantity(),
                order.executedQuantity(), order.status(), order.actionState() != OrderActionState.NONE,
                order.limit() != null ? order.limit() : order.stop());
    }

    /** Whether the order can still execute: active, accepted or waiting for its trigger. */
    public boolean working() {
        return status == OrderLifecycleStatus.ACTIVE || status == OrderLifecycleStatus.ACCEPTED
                || status == OrderLifecycleStatus.UNTRIGGERED;
    }

    /** Whether the broker's data suffices to tell how many pieces the order still holds. */
    public boolean determinate() {
        return status != OrderLifecycleStatus.UNKNOWN && side != null && (!working() || quantity != null);
    }

    /**
     * Pieces a working sell order still reserves: confirmed quantity minus executions. Zero for a
     * buy order and for an order in a final status. Call only when {@link #determinate()}.
     */
    public BigDecimal reserved() {
        if (side != OrderDraft.Side.SELL || !working()) return BigDecimal.ZERO;
        BigDecimal open = quantity.subtract(executed == null ? BigDecimal.ZERO : executed);
        return open.signum() < 0 ? BigDecimal.ZERO : open;
    }

    /** Pieces a working order of either side can still execute; zero in a final status. Call only when {@link #determinate()}. */
    public BigDecimal open() {
        if (!working()) return BigDecimal.ZERO;
        BigDecimal open = quantity.subtract(executed == null ? BigDecimal.ZERO : executed);
        return open.signum() < 0 ? BigDecimal.ZERO : open;
    }

    /**
     * Money a working buy order still binds: open pieces times {@link #limit}. Zero for a sell order
     * and in a final status; empty when status, side, quantity or price are unknown, so nothing is invented.
     */
    public java.util.Optional<BigDecimal> reservedValue() {
        if (side == OrderDraft.Side.SELL) return java.util.Optional.of(BigDecimal.ZERO);
        // An unknown status does not prove that the order released its money.
        if (status == OrderLifecycleStatus.UNKNOWN) return java.util.Optional.empty();
        if (!working()) return java.util.Optional.of(BigDecimal.ZERO);
        if (side == null || quantity == null || limit == null) return java.util.Optional.empty();
        return java.util.Optional.of(open().multiply(limit));
    }
}
