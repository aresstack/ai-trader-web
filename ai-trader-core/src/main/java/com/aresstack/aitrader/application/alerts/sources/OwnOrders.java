package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.NearOrderCondition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/** The user's own orders for the alarms: where the open ones wait, and what has just been executed. Reads only. */
public final class OwnOrders implements NearOrderCondition.Orders {
    private final Supplier<List<BrokerOrder>> orders;

    /** @param orders all orders the broker reports, from memory */
    public OwnOrders(Supplier<List<BrokerOrder>> orders) {
        this.orders = Objects.requireNonNull(orders, "orders");
    }

    @Override public List<NearOrderCondition.Order> open(Instrument instrument) {
        if (instrument == null) return List.of();
        List<NearOrderCondition.Order> open = new ArrayList<>();
        for (BrokerOrder order : OwnOrderBook.filter(orders.get(), OrderFilter.OPEN, instrument.id())) {
            // A stop waits for its stop price; its limit only counts after that.
            BigDecimal price = order.stop() != null ? order.stop() : order.limit();
            if (price == null) continue;
            open.add(new NearOrderCondition.Order(order.id(), price, side(order) + ", " + (order.stop() != null ? "Stopp " : "Limit ")
                    + AlertText.price(price)));
        }
        return open;
    }

    private static String side(BrokerOrder order) {
        return order.side() == null ? "Order" : order.side() == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
    }

    /** The orders of which more pieces are executed than in the state before, the oldest first. */
    public static List<BrokerOrder> executed(OwnOrderFeed.State state) {
        Set<String> executed = new HashSet<>();
        for (OwnOrderBook.Change change : state.changes()) {
            boolean more = change.executed() != null && change.executed().signum() > 0 && (change.added() || change.executionChanged());
            boolean filled = change.status() == OrderLifecycleStatus.FILLED && change.previousStatus() != OrderLifecycleStatus.FILLED;
            if (more || filled) executed.add(change.orderId());
        }
        return state.orders().reversed().stream().filter(order -> executed.contains(order.id())).toList();
    }

    /**
     * The orders of a state that has just been loaded of which something was executed since a moment, the oldest first.
     * Such a state has no changes to go by, but nobody has seen these executions.
     */
    public static List<BrokerOrder> executedSince(Instant since, OwnOrderFeed.State state) {
        return state.orders().stream().filter(order -> order.fillState() == BrokerOrder.FillState.PARTIAL || order.fillState() == BrokerOrder.FillState.FULL)
                .filter(order -> executedAt(order) != null && !executedAt(order).isBefore(since)).sorted(Comparator.comparing(OwnOrders::executedAt)).toList();
    }

    /** When the last pieces were executed; null when the broker does not say so. */
    public static Instant executedAt(BrokerOrder order) {
        return order.executions().stream().map(OrderExecution::time).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(order.lastChange());
    }

    /**
     * An execution in the user's words.
     *
     * @param time     when it became known, or happened if nobody was watching
     * @param names    the name of a security by its id; empty when unknown
     * @param currency the currency the broker states prices in, or empty
     */
    public static Happening happening(BrokerOrder order, Instant time, Function<String, String> names, String currency) {
        BigDecimal pieces = order.executedQuantity() == null ? order.quantity() : order.executedQuantity();
        boolean partly = order.fillState() == BrokerOrder.FillState.PARTIAL;
        String name = order.instrumentId() == null ? "" : Objects.requireNonNullElse(names.apply(order.instrumentId()), "");
        StringBuilder text = new StringBuilder(side(order));
        if (pieces != null) {
            text.append(' ').append(AlertText.number(pieces));
            if (partly) text.append(" von ").append(AlertText.number(order.quantity()));
            text.append(" Stück");
        }
        if (!name.isEmpty()) text.append(' ').append(name);
        if (order.averageExecutionPrice() != null) text.append(" zu ").append(AlertText.price(order.averageExecutionPrice(), currency));
        return new Happening(Happening.ORDERS, order.id() + ":" + (pieces == null ? order.status() : pieces.stripTrailingZeros().toPlainString()), time, text.toString(),
                "", order.instrumentId() == null ? Set.of() : Set.of(order.instrumentId()));
    }
}
