package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Everything of an order draft a cost answer depends on. A cost answer is valid for exactly the
 * parameters it was asked for; any difference in this key makes it worthless.
 */
public record OrderCostKey(String listingId, String instrumentId, String exchangeId, OrderDraft.Side side, OrderDraft.Type type,
                           BigDecimal quantity, BigDecimal limit, BigDecimal stop, String trailing, OrderDraft.Validity validity,
                           LocalDate validUntil, OrderDraft.Restriction restriction) {
    public static OrderCostKey of(OrderDraft draft) {
        return new OrderCostKey(draft.listing().id().value(), draft.listing().instrumentId(), draft.listing().exchangeId(),
                draft.side(), draft.type(), plain(draft.quantity()), plain(draft.limit()), plain(draft.stop()),
                draft.trailingOffset() == null ? "" : draft.trailingOffset().toString(), draft.validity(), draft.validUntil(),
                draft.restriction());
    }

    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }
}
