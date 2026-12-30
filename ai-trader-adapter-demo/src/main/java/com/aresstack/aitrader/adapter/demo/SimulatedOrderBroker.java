package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory broker for tests and demos. It never contacts a real broker.
 *
 * <p>Each binding call takes the next scripted {@link Behaviour}, {@link Behaviour#ACCEPT} when
 * none is queued. {@link #fill} simulates an execution that happens independently of the client.
 */
public final class SimulatedOrderBroker implements OrderTradingPort.PlayMoney {
    public enum Behaviour {
        /** Accept the request and apply it at once. */
        ACCEPT,
        /** Refuse the request; nothing changes. */
        REJECT,
        /** Apply the request but lose the answer. */
        TIMEOUT_AFTER_APPLYING,
        /** Lose the request before it reaches the broker. */
        TIMEOUT_BEFORE_APPLYING,
        /** Accept a new order and execute half of it immediately. */
        PARTIAL_FILL,
        /** Hold the request until the bank approval, which the simulation never gives. */
        APPROVAL_REQUIRED,
        /** Acknowledge a change or cancellation but leave it pending. */
        PENDING
    }

    private record Entry(OrderDraft draft, BigDecimal quantity, OrderLifecycleStatus status,
                         OrderActionState actionState, List<OrderExecution> executions) {
        BrokerOrder toOrder(String id) { return new BrokerOrder(id, status, actionState, executions); }
        Entry with(OrderLifecycleStatus newStatus, OrderActionState newAction) {
            return new Entry(draft, quantity, newStatus, newAction, executions);
        }
    }

    private final Clock clock;
    private final Deque<Behaviour> script = new ArrayDeque<>();
    private final Map<String, Entry> orders = new LinkedHashMap<>();
    private final Map<String, String> requests = new LinkedHashMap<>();
    private final AtomicInteger bindingCalls = new AtomicInteger();
    private int nextId = 1;

    public SimulatedOrderBroker(Clock clock) {
        this.clock = clock;
    }

    public synchronized SimulatedOrderBroker then(Behaviour... behaviours) {
        script.addAll(List.of(behaviours));
        return this;
    }

    /** Number of place, change and cancel calls that reached this broker. */
    public int bindingCalls() {
        return bindingCalls.get();
    }

    public synchronized List<BrokerOrder> orders() {
        List<BrokerOrder> result = new ArrayList<>();
        orders.forEach((id, entry) -> result.add(entry.toOrder(id)));
        return result;
    }

    public synchronized Optional<BigDecimal> quantity(String orderId) {
        return Optional.ofNullable(orders.get(orderId)).map(Entry::quantity);
    }

    /** Execute part of an open order, as the market would. */
    public synchronized void fill(String orderId, BigDecimal quantity, BigDecimal price) {
        Entry entry = orders.get(orderId);
        List<OrderExecution> executions = new ArrayList<>(entry.executions());
        executions.add(new OrderExecution(quantity, price, clock.instant(), ExecutionBookingStatus.NOT_BOOKED));
        BigDecimal executed = executions.stream().map(OrderExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        OrderLifecycleStatus status = executed.compareTo(entry.quantity()) >= 0 ? OrderLifecycleStatus.FILLED : entry.status();
        orders.put(orderId, new Entry(entry.draft(), entry.quantity(), status, entry.actionState(), executions));
    }

    @Override public synchronized Optional<BrokerOrder> order(AccountId account, String orderId) {
        return Optional.ofNullable(orders.get(orderId)).map(entry -> entry.toOrder(orderId));
    }

    @Override public synchronized Optional<BrokerOrder> findByRequest(AccountId account, String requestId) {
        return Optional.ofNullable(requests.get(requestId)).flatMap(id -> order(account, id));
    }

    @Override public synchronized BrokerOrder place(AccountId account, String requestId, OrderDraft draft) {
        Behaviour behaviour = begin(requestId);
        String id = "SIM-" + nextId++;
        Entry entry = new Entry(draft, draft.quantity(), OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, List.of());
        orders.put(id, entry);
        requests.put(requestId, id);
        if (behaviour == Behaviour.PARTIAL_FILL) {
            BigDecimal half = draft.quantity().divide(BigDecimal.valueOf(2), 0, RoundingMode.DOWN).max(BigDecimal.ONE);
            fill(id, half, draft.limit() == null ? BigDecimal.TEN : draft.limit());
        }
        return finish(behaviour, id);
    }

    @Override public synchronized BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change) {
        Behaviour behaviour = begin(requestId);
        Entry entry = existing(orderId);
        requests.put(requestId, orderId);
        if (behaviour == Behaviour.PENDING) {
            orders.put(orderId, entry.with(entry.status(), OrderActionState.REQUEST_PENDING));
        } else {
            BigDecimal quantity = change.quantity() == null ? entry.quantity() : change.quantity();
            orders.put(orderId, new Entry(entry.draft(), quantity, entry.status(), OrderActionState.NONE, entry.executions()));
        }
        return finish(behaviour, orderId);
    }

    @Override public synchronized BrokerOrder cancel(AccountId account, String requestId, String orderId) {
        Behaviour behaviour = begin(requestId);
        Entry entry = existing(orderId);
        requests.put(requestId, orderId);
        orders.put(orderId, behaviour == Behaviour.PENDING
                ? entry.with(entry.status(), OrderActionState.REQUEST_PENDING)
                : entry.with(OrderLifecycleStatus.CANCELED, OrderActionState.NONE));
        return finish(behaviour, orderId);
    }

    private Behaviour begin(String requestId) {
        bindingCalls.incrementAndGet();
        if (requests.containsKey(requestId)) {
            throw new OrderRejectedException("Doppelte Anfrage-ID.");
        }
        Behaviour behaviour = script.isEmpty() ? Behaviour.ACCEPT : script.removeFirst();
        switch (behaviour) {
            case REJECT -> throw new OrderRejectedException("Simulierte Ablehnung.");
            case TIMEOUT_BEFORE_APPLYING -> throw new OrderTimeoutException("Simulierter Verbindungsabbruch.");
            case APPROVAL_REQUIRED -> throw new BankApprovalRequiredException("Bitte in der Banking-App freigeben.");
            default -> { }
        }
        return behaviour;
    }

    private BrokerOrder finish(Behaviour behaviour, String orderId) {
        if (behaviour == Behaviour.TIMEOUT_AFTER_APPLYING) {
            throw new OrderTimeoutException("Simulierte verlorene Antwort.");
        }
        return orders.get(orderId).toOrder(orderId);
    }

    private Entry existing(String orderId) {
        Entry entry = orders.get(orderId);
        if (entry == null) throw new OrderRejectedException("Unbekannte Order.");
        return entry;
    }
}
