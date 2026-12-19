package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The user's own orders of one account, kept consistent across snapshots. Every snapshot from
 * the broker replaces the list completely, so a reconnect cannot leave stale orders behind; the
 * returned changes describe what moved between two snapshots (new orders, state changes, further
 * executions). Not thread-safe: use it from one thread.
 */
public final class OwnOrderBook {
    /** Newest change first; orders without any time last, then by id for a stable order. */
    public static final Comparator<BrokerOrder> NEWEST_FIRST = Comparator
            .comparing(BrokerOrder::lastChange, Comparator.nullsLast(Comparator.<Instant>reverseOrder()))
            .thenComparing(BrokerOrder::id);

    /** What happened to one order between two snapshots. */
    public record Change(String orderId, OrderLifecycleStatus previousStatus, OrderLifecycleStatus status,
                         BigDecimal previousExecuted, BigDecimal executed) {
        public boolean added() {
            return previousStatus == null;
        }

        public boolean statusChanged() {
            return previousStatus != null && previousStatus != status;
        }

        public boolean executionChanged() {
            return previousStatus != null && compare(previousExecuted, executed) != 0;
        }

        private static int compare(BigDecimal a, BigDecimal b) {
            if (a == null || b == null) return a == b ? 0 : 1;
            return a.compareTo(b);
        }
    }

    private final Map<String, BrokerOrder> orders = new LinkedHashMap<>();
    private boolean loaded;

    /** Replace all orders with a full snapshot and report what changed against the previous one. */
    public List<Change> replace(List<BrokerOrder> snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        Map<String, BrokerOrder> next = new LinkedHashMap<>();
        for (BrokerOrder order : snapshot) next.put(Objects.requireNonNull(order, "order").id(), order);
        List<Change> changes = new ArrayList<>();
        if (loaded) {
            for (BrokerOrder order : next.values()) {
                BrokerOrder before = orders.get(order.id());
                Change change = before == null
                        ? new Change(order.id(), null, order.status(), null, order.executedQuantity())
                        : new Change(order.id(), before.status(), order.status(),
                        before.executedQuantity(), order.executedQuantity());
                if (change.added() || change.statusChanged() || change.executionChanged()) changes.add(change);
            }
        }
        orders.clear();
        orders.putAll(next);
        loaded = true;
        return Collections.unmodifiableList(changes);
    }

    /** Forget everything, e.g. after the connection or the account changed. */
    public void clear() {
        orders.clear();
        loaded = false;
    }

    public boolean loaded() {
        return loaded;
    }

    public List<BrokerOrder> orders() {
        List<BrokerOrder> sorted = new ArrayList<>(orders.values());
        sorted.sort(NEWEST_FIRST);
        return Collections.unmodifiableList(sorted);
    }

    /**
     * Orders matching the status filter and, when given, the instrument.
     *
     * @param instrumentId {@code null} for all instruments
     */
    public List<BrokerOrder> select(OrderFilter filter, String instrumentId) {
        return filter(orders(), filter, instrumentId);
    }

    public static List<BrokerOrder> filter(List<BrokerOrder> orders, OrderFilter filter, String instrumentId) {
        OrderFilter effective = filter == null ? OrderFilter.ALL : filter;
        List<BrokerOrder> result = new ArrayList<>();
        for (BrokerOrder order : orders) {
            if (!effective.matches(order)) continue;
            if (instrumentId != null && !instrumentId.equals(order.instrumentId())) continue;
            result.add(order);
        }
        return Collections.unmodifiableList(result);
    }
}
