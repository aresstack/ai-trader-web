package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderExecution;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts every execution of an account's orders exactly once. The broker reports executions
 * without an id, so a fill is recognised by order, quantity, price and time. Three rules remove
 * a fill that was merely delivered twice:
 *
 * <ol>
 * <li>In the first snapshot after a connect, reconnect or reload the broker may replay what it
 * already delivered. There a fill with a time counts as often as it was known before; one
 * further copy is accepted only when it is new, that is unknown so far or newer than the newest
 * fill known before. Copies beyond that are replays.</li>
 * <li>When the fills of an order add up to more than the broker's own cumulative figure (or,
 * without one, the order quantity), surplus copies of identical fills are dropped.</li>
 * <li>A copy that was dropped stays dropped while the broker keeps reporting it.</li>
 * </ol>
 *
 * Identical fills that arrive one after another in an uninterrupted reading stay separate:
 * equal values alone do not make two executions one. Dropping in doubt errs towards fewer
 * executed and therefore more reserved pieces, never towards more free pieces; the position
 * itself always comes from the depot, not from this count. Not thread-safe; one ledger per
 * account.
 */
public final class ExecutionLedger {
    /** One execution as the ledger identifies it. */
    public record Fill(String orderId, BigDecimal quantity, BigDecimal price, Instant time) {
        static Fill of(String orderId, OrderExecution execution) {
            return new Fill(orderId, execution.quantity().stripTrailingZeros(), execution.price().stripTrailingZeros(), execution.time());
        }
    }

    /**
     * @param orders  the orders with every execution once
     * @param dropped how many duplicate deliveries this reading contained
     */
    public record Reading(List<BrokerOrder> orders, int dropped) {
        public Reading {
            orders = List.copyOf(orders);
        }
    }

    private final Map<Fill, Integer> known = new HashMap<>();
    private final Map<Fill, Integer> suppressed = new HashMap<>();
    private final Map<String, Instant> newest = new HashMap<>();
    private int droppedTotal;

    /**
     * Take a complete snapshot of the account's orders.
     *
     * @param resync whether this is the first snapshot after a reconnect or reload, where the
     *               broker may replay what it already delivered
     */
    public Reading accept(List<BrokerOrder> snapshot, boolean resync) {
        List<BrokerOrder> result = new ArrayList<>();
        Map<Fill, Integer> seen = new HashMap<>();
        Map<Fill, Integer> dropping = new HashMap<>();
        Map<Fill, Integer> previouslySuppressed = new HashMap<>(suppressed);
        int dropped = 0;
        for (BrokerOrder order : snapshot) {
            Map<Fill, List<OrderExecution>> groups = new LinkedHashMap<>();
            for (OrderExecution execution : order.executions()) {
                groups.computeIfAbsent(Fill.of(order.id(), execution), key -> new ArrayList<>()).add(execution);
            }
            Instant highWater = newest.get(order.id());
            for (Map.Entry<Fill, List<OrderExecution>> group : groups.entrySet()) {
                int before = known.getOrDefault(group.getKey(), 0);
                int surplus = group.getValue().size() - before;
                int drop;
                if (resync) {
                    Instant time = group.getKey().time();
                    boolean fresh = before == 0 || (highWater != null && time != null && time.isAfter(highWater));
                    drop = time == null ? 0 : surplus - (fresh ? 1 : 0);
                } else {
                    drop = Math.min(suppressed.getOrDefault(group.getKey(), 0), surplus);
                }
                for (int i = 0; i < drop; i++) group.getValue().remove(group.getValue().size() - 1);
                if (drop > 0) {
                    dropped += drop;
                    dropping.put(group.getKey(), drop);
                }
            }
            BigDecimal sum = sum(groups);
            BigDecimal reported = reported(order);
            BigDecimal cap = reported != null ? reported : order.quantity();
            while (cap != null && sum.compareTo(cap) > 0) {
                List<OrderExecution> surplus = groups.values().stream().filter(group -> group.size() > 1)
                        .reduce((first, second) -> second).orElse(null);
                if (surplus == null) break;
                OrderExecution removed = surplus.remove(surplus.size() - 1);
                sum = sum.subtract(removed.quantity());
                dropping.merge(Fill.of(order.id(), removed), 1, Integer::sum);
                dropped++;
            }
            List<OrderExecution> executions = new ArrayList<>();
            for (OrderExecution execution : order.executions()) {
                List<OrderExecution> group = groups.get(Fill.of(order.id(), execution));
                if (group.remove(execution)) executions.add(execution);
            }
            for (OrderExecution execution : executions) {
                seen.merge(Fill.of(order.id(), execution), 1, Integer::sum);
                if (execution.time() != null) newest.merge(order.id(), execution.time(), (a, b) -> a.isAfter(b) ? a : b);
            }
            result.add(executions.size() == order.executions().size() ? order : copy(order, reported, executions));
        }
        known.clear();
        known.putAll(seen);
        suppressed.clear();
        suppressed.putAll(dropping);
        // Count a replay once, not again with every snapshot that still carries it.
        droppedTotal = Math.max(droppedTotal, 0) + newlyDropped(dropping, previouslySuppressed);
        return new Reading(result, dropped);
    }

    private static int newlyDropped(Map<Fill, Integer> now, Map<Fill, Integer> before) {
        int count = 0;
        for (Map.Entry<Fill, Integer> entry : now.entrySet()) {
            count += Math.max(0, entry.getValue() - before.getOrDefault(entry.getKey(), 0));
        }
        return count;
    }

    /** Duplicate deliveries removed since the ledger was created; a replay the broker keeps reporting counts once. */
    public int dropped() {
        return droppedTotal;
    }

    private static BigDecimal sum(Map<Fill, List<OrderExecution>> groups) {
        BigDecimal sum = BigDecimal.ZERO;
        for (List<OrderExecution> group : groups.values()) {
            for (OrderExecution execution : group) sum = sum.add(execution.quantity());
        }
        return sum;
    }

    /** The broker's own cumulative figure, when it reported one that differs from the sum of the fills. */
    private static BigDecimal reported(BrokerOrder order) {
        BigDecimal executed = order.executedQuantity();
        if (executed == null) return null;
        BigDecimal sum = BigDecimal.ZERO;
        for (OrderExecution execution : order.executions()) sum = sum.add(execution.quantity());
        return executed.compareTo(sum) == 0 ? null : executed;
    }

    private static BrokerOrder copy(BrokerOrder order, BigDecimal reported, List<OrderExecution> executions) {
        return new BrokerOrder(order.id(), order.instrumentId(), order.exchangeId(), order.side(), order.type(), order.quantity(),
                order.limit(), order.stop(), order.validity(), order.status(), order.actionState(), reported, executions,
                order.created(), order.modified());
    }
}
