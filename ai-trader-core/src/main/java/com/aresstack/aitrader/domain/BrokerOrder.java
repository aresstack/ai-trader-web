package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One of the user's own orders as reported by the broker. Read only: nothing here can change or
 * cancel the order. Every field the broker did not report stays {@code null}; the class derives
 * values (executed quantity, average price) only from data that is actually present.
 */
public final class BrokerOrder {
    /** How much of the order quantity is executed. */
    public enum FillState { NONE, PARTIAL, FULL, UNKNOWN }

    private final String id;
    private final String instrumentId;
    private final String exchangeId;
    private final OrderDraft.Side side;
    private final String type;
    private final BigDecimal quantity;
    private final BigDecimal limit;
    private final BigDecimal stop;
    private final String validity;
    private final OrderLifecycleStatus status;
    private final OrderActionState actionState;
    private final BigDecimal reportedExecutedQuantity;
    private final List<OrderExecution> executions;
    private final Instant created;
    private final Instant modified;

    public BrokerOrder(String id, OrderLifecycleStatus status, OrderActionState actionState,
                       List<OrderExecution> executions) {
        this(id, null, null, null, null, null, null, null, null, status, actionState, null, executions, null, null);
    }

    public BrokerOrder(String id, String instrumentId, String exchangeId, OrderDraft.Side side, String type,
                       BigDecimal quantity, BigDecimal limit, BigDecimal stop, String validity,
                       OrderLifecycleStatus status, OrderActionState actionState,
                       BigDecimal reportedExecutedQuantity, List<OrderExecution> executions,
                       Instant created, Instant modified) {
        this.id = Objects.requireNonNull(id, "id");
        this.instrumentId = instrumentId;
        this.exchangeId = exchangeId;
        this.side = side;
        this.type = type;
        this.quantity = quantity;
        this.limit = limit;
        this.stop = stop;
        this.validity = validity;
        this.status = Objects.requireNonNull(status, "status");
        this.actionState = Objects.requireNonNull(actionState, "actionState");
        this.reportedExecutedQuantity = reportedExecutedQuantity;
        this.executions = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(executions, "executions")));
        this.created = created;
        this.modified = modified;
    }

    public String id() { return id; }
    public String instrumentId() { return instrumentId; }
    public String exchangeId() { return exchangeId; }
    public OrderDraft.Side side() { return side; }
    /** Order type exactly as the broker names it; its semantics are not confirmed yet. */
    public String type() { return type; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal limit() { return limit; }
    public BigDecimal stop() { return stop; }
    /** Validity exactly as the broker reports it (e.g. a date or a keyword). */
    public String validity() { return validity; }
    public OrderLifecycleStatus status() { return status; }
    public OrderActionState actionState() { return actionState; }
    public List<OrderExecution> executions() { return executions; }
    public Instant created() { return created; }
    public Instant modified() { return modified; }

    /** Executed quantity as reported, else the sum of the executions, else {@code null}. */
    public BigDecimal executedQuantity() {
        if (reportedExecutedQuantity != null) return reportedExecutedQuantity;
        if (executions.isEmpty()) return null;
        BigDecimal sum = BigDecimal.ZERO;
        for (OrderExecution execution : executions) sum = sum.add(execution.quantity());
        return sum;
    }

    /** Quantity-weighted price of the executions; {@code null} without executions. */
    public BigDecimal averageExecutionPrice() {
        BigDecimal size = BigDecimal.ZERO;
        BigDecimal volume = BigDecimal.ZERO;
        for (OrderExecution execution : executions) {
            size = size.add(execution.quantity());
            volume = volume.add(execution.quantity().multiply(execution.price()));
        }
        if (size.signum() == 0) return null;
        return volume.divide(size, Math.max(4, volume.scale()), RoundingMode.HALF_EVEN).stripTrailingZeros();
    }

    public FillState fillState() {
        BigDecimal executed = executedQuantity();
        if (executed == null) {
            return status == OrderLifecycleStatus.FILLED ? FillState.FULL
                    : status == OrderLifecycleStatus.UNKNOWN ? FillState.UNKNOWN : FillState.NONE;
        }
        if (executed.signum() <= 0) return FillState.NONE;
        if (quantity == null) return status == OrderLifecycleStatus.FILLED ? FillState.FULL : FillState.UNKNOWN;
        return executed.compareTo(quantity) >= 0 ? FillState.FULL : FillState.PARTIAL;
    }

    /** Latest known change, for sorting; {@code null} when the broker reports no times. */
    public Instant lastChange() {
        Instant latest = modified != null ? modified : created;
        for (OrderExecution execution : executions) {
            if (execution.time() != null && (latest == null || execution.time().isAfter(latest))) latest = execution.time();
        }
        return latest;
    }
}
