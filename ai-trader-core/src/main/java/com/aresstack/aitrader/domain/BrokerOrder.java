package com.aresstack.aitrader.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class BrokerOrder {
    private final String id;
    private final OrderLifecycleStatus status;
    private final OrderActionState actionState;
    private final List<OrderExecution> executions;

    public BrokerOrder(String id, OrderLifecycleStatus status, OrderActionState actionState,
                       List<OrderExecution> executions) {
        this.id = Objects.requireNonNull(id, "id");
        this.status = Objects.requireNonNull(status, "status");
        this.actionState = Objects.requireNonNull(actionState, "actionState");
        this.executions = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(executions, "executions")));
    }
    public String id() { return id; }
    public OrderLifecycleStatus status() { return status; }
    public OrderActionState actionState() { return actionState; }
    public List<OrderExecution> executions() { return executions; }
}
