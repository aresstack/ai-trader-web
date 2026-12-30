package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Decides whether an order would have been executed, and at which price. The one set of rules for
 * the practice account and the demo depots.
 *
 * <p>Against a running quote a purchase pays the ask and a sale receives the bid, never the last
 * price or the middle. Against candles (the program was off) nothing is assumed in the user's
 * favour: a gap fills at the opening price, a candle that reaches both sides of an
 * one-cancels-other order counts as the stop, and what a candle leaves open waits for the next one.
 */
public final class OrderMatching {
    /** Which condition of the order led to the execution. */
    public enum Cause { MARKET, LIMIT, STOP }

    /**
     * @param conditions the conditions after this price, to be kept for the next one
     * @param price      execution price; empty while the order keeps waiting
     */
    public record Result(OrderConditions conditions, Optional<BigDecimal> price, Optional<Cause> cause) {
        static Result waiting(OrderConditions conditions) {
            return new Result(conditions, Optional.empty(), Optional.empty());
        }

        static Result filled(OrderConditions conditions, BigDecimal price, Cause cause) {
            return new Result(conditions, Optional.of(price), Optional.of(cause));
        }

        public boolean filled() {
            return price.isPresent();
        }
    }

    private OrderMatching() {
    }

    /**
     * One running quote. Only the side the order trades against decides: the ask for a purchase,
     * the bid for a sale; without it the order waits.
     */
    public static Result onQuote(OrderConditions order, BigDecimal bid, BigDecimal ask) {
        Objects.requireNonNull(order, "order");
        BigDecimal price = order.side() == OrderDraft.Side.BUY ? ask : bid;
        if (price == null || price.signum() <= 0) return Result.waiting(order);
        return switch (order.type()) {
            case MARKET -> Result.filled(order, price, Cause.MARKET);
            case LIMIT -> withinLimit(order, price) ? Result.filled(order, price, Cause.LIMIT) : Result.waiting(order);
            case STOP -> beyond(order, order.stop(), price) ? Result.filled(order, price, Cause.STOP) : Result.waiting(order);
            case STOP_LIMIT -> {
                OrderConditions now = order.triggered() || !beyond(order, order.stop(), price) ? order : order.triggeredNow();
                yield now.triggered() && withinLimit(now, price) ? Result.filled(now, price, Cause.LIMIT) : Result.waiting(now);
            }
            case TRAILING_STOP -> {
                if (order.trailingStop() != null && beyond(order, order.trailingStop(), price)) {
                    yield Result.filled(order, price, Cause.STOP);
                }
                yield Result.waiting(trail(order, price));
            }
            case OCO -> {
                if (beyond(order, order.stop(), price)) yield Result.filled(order, price, Cause.STOP);
                yield withinLimit(order, price) ? Result.filled(order, price, Cause.LIMIT) : Result.waiting(order);
            }
        };
    }

    /** One finished candle of the time in which nobody watched the running quote. */
    public static Result onCandle(OrderConditions order, Candle candle) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(candle, "candle");
        return switch (order.type()) {
            case MARKET -> Result.filled(order, candle.open(), Cause.MARKET);
            case LIMIT -> limitIn(order, candle);
            case STOP -> stopIn(order, order.stop(), candle);
            case STOP_LIMIT -> stopLimitIn(order, candle);
            case TRAILING_STOP -> trailingIn(order, candle);
            case OCO -> {
                Result limit = limitIn(order, candle);
                Result stop = stopIn(order, order.stop(), candle);
                // The opening price came first; after it nobody knows the order, so the loss counts.
                if (limit.filled() && withinLimit(order, candle.open())) yield limit;
                yield stop.filled() ? stop : limit;
            }
        };
    }

    private static Result limitIn(OrderConditions order, Candle candle) {
        if (withinLimit(order, candle.open())) return Result.filled(order, candle.open(), Cause.LIMIT);
        return withinLimit(order, best(order, candle)) ? Result.filled(order, order.limit(), Cause.LIMIT) : Result.waiting(order);
    }

    private static Result stopIn(OrderConditions order, BigDecimal stop, Candle candle) {
        if (beyond(order, stop, candle.open())) return Result.filled(order, candle.open(), Cause.STOP);
        return beyond(order, stop, worst(order, candle)) ? Result.filled(order, stop, Cause.STOP) : Result.waiting(order);
    }

    private static Result stopLimitIn(OrderConditions order, Candle candle) {
        if (order.triggered()) return limitIn(order, candle);
        if (beyond(order, order.stop(), candle.open())) {
            // Triggered at the opening: the whole candle lies behind the trigger.
            return limitIn(order.triggeredNow(), candle);
        }
        if (!beyond(order, order.stop(), worst(order, candle))) return Result.waiting(order);
        OrderConditions now = order.triggeredNow();
        // Triggered inside the candle: the price was exactly at the stop then; anything later is unknown.
        return withinLimit(now, order.stop()) ? Result.filled(now, order.stop(), Cause.LIMIT) : Result.waiting(now);
    }

    private static Result trailingIn(OrderConditions order, Candle candle) {
        OrderConditions now = order.trailingStop() == null ? trail(order, candle.open()) : order;
        Result old = stopIn(now, now.trailingStop(), candle);
        if (old.filled()) return old;
        OrderConditions moved = trail(now, best(order, candle));
        // The close comes last: when it lies behind the moved stop, the stop was crossed after the extreme.
        return beyond(moved, moved.trailingStop(), candle.close())
                ? Result.filled(moved, moved.trailingStop(), Cause.STOP) : Result.waiting(moved);
    }

    /** Move the level of a trailing stop along with a better price; it never moves back. */
    private static OrderConditions trail(OrderConditions order, BigDecimal price) {
        BigDecimal level = order.trailingOffset().initialStop(order.side(), price);
        BigDecimal current = order.trailingStop();
        if (current == null) return order.trailedTo(level);
        boolean better = order.side() == OrderDraft.Side.SELL ? level.compareTo(current) > 0 : level.compareTo(current) < 0;
        return better ? order.trailedTo(level) : order;
    }

    /** Whether a price is as good as the limit or better. */
    private static boolean withinLimit(OrderConditions order, BigDecimal price) {
        int relation = price.compareTo(order.limit());
        return order.side() == OrderDraft.Side.BUY ? relation <= 0 : relation >= 0;
    }

    /** Whether a price has reached a stop: at or above it for a purchase, at or below it for a sale. */
    private static boolean beyond(OrderConditions order, BigDecimal stop, BigDecimal price) {
        int relation = price.compareTo(stop);
        return order.side() == OrderDraft.Side.BUY ? relation >= 0 : relation <= 0;
    }

    private static BigDecimal best(OrderConditions order, Candle candle) {
        return order.side() == OrderDraft.Side.BUY ? candle.low() : candle.high();
    }

    private static BigDecimal worst(OrderConditions order, Candle candle) {
        return order.side() == OrderDraft.Side.BUY ? candle.high() : candle.low();
    }
}
