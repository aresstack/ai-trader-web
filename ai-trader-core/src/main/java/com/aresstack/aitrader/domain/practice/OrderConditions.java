package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What an order waits for, together with what it has already reached: the level a trailing stop
 * has moved to and whether a stop has been triggered. Immutable; {@link OrderMatching} returns the
 * conditions as they are after a price.
 *
 * @param trailingStop current level of a trailing stop; {@code null} before its first price
 * @param triggered    whether the stop of a stop-limit order was reached, so only its limit counts now
 */
public record OrderConditions(OrderDraft.Side side, OrderDraft.Type type, BigDecimal limit, BigDecimal stop,
                              TrailingOffset trailingOffset, BigDecimal trailingStop, boolean triggered) {
    public OrderConditions {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(type, "type");
    }

    public static OrderConditions of(OrderDraft draft) {
        return new OrderConditions(draft.side(), draft.type(), draft.limit(), draft.stop(), draft.trailingOffset(), null, false);
    }

    OrderConditions trailedTo(BigDecimal level) {
        return new OrderConditions(side, type, limit, stop, trailingOffset, level, triggered);
    }

    OrderConditions triggeredNow() {
        return new OrderConditions(side, type, limit, stop, trailingOffset, trailingStop, true);
    }

    /**
     * What a purchase reckons with as the price of its pieces: a limit above the present price is not used up, a stop below it
     * goes off at once. Where the order may buy at different prices it is the dearest: the stop of an OCO order, and the
     * level a trailing stop starts from.
     *
     * @param market the present price; {@code null} when none is known
     * @return {@code null} while no price can be told
     */
    public BigDecimal entry(BigDecimal market) {
        return switch (type) {
            case MARKET -> market;
            case LIMIT -> market == null ? limit : limit.min(market);
            case STOP -> market == null ? stop : stop.max(market);
            case OCO -> market == null ? stop : market.compareTo(limit) <= 0 ? market : stop.max(market);
            case STOP_LIMIT, TRAILING_STOP -> purchasePrice(market);
        };
    }

    /** The lowest of these prices: an OCO order may also buy at its limit, and a trailing stop follows the falling price. */
    public BigDecimal lowestEntry(BigDecimal market) {
        return switch (type) {
            case OCO -> limit.min(entry(market));
            case TRAILING_STOP -> market;
            default -> entry(market);
        };
    }

    /**
     * The highest price an open purchase has to reckon with, so its money can be set aside.
     *
     * @param market the present price; {@code null} when none is known
     * @return {@code null} for a sale, and while no price can be told
     */
    public BigDecimal purchasePrice(BigDecimal market) {
        if (side == OrderDraft.Side.SELL) return null;
        return switch (type) {
            case MARKET -> market;
            case LIMIT, STOP_LIMIT -> limit;
            case STOP, OCO -> stop;
            // Before its first price it is about to start from the present one.
            case TRAILING_STOP -> trailingStop != null || market == null ? trailingStop : trailingOffset.initialStop(side, market);
        };
    }
}
