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
     * The highest price an open purchase has to reckon with, so its money can be set aside;
     * {@code null} for a sale, for a market order and for a trailing stop without a first price.
     */
    public BigDecimal purchasePrice() {
        if (side == OrderDraft.Side.SELL) return null;
        return switch (type) {
            case MARKET -> null;
            case LIMIT, STOP_LIMIT -> limit;
            case STOP, OCO -> stop;
            case TRAILING_STOP -> trailingStop;
        };
    }
}
