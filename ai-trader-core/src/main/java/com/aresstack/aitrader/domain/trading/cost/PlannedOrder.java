package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A draft of the trading system: an intention with an order form, nothing more. It reserves no
 * pieces, is no broker order and can never be sent by a strategy, an assistant or a background
 * job; only the user turns it into an order in the order ticket.
 *
 * @param id      stable id of the draft; the same observation never produces a second one
 * @param planId  plan the draft belongs to; {@code null} for a draft without plan
 * @param account account the draft is meant for; {@code null} while none is chosen
 * @param origin  what created it, e.g. an observation id or "manual"
 */
public record PlannedOrder(String id, PlanId planId, AccountId account, OrderDraft draft, OrderIntent intent,
                           TradingMode mode, String origin, Instant createdAt) {
    public PlannedOrder {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A planned order needs an id.");
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(mode, "mode");
        origin = origin == null ? "" : origin;
        Objects.requireNonNull(createdAt, "createdAt");
        if (intent.sells() != (draft.side() == OrderDraft.Side.SELL)) {
            throw new IllegalArgumentException("Intent " + intent + " does not fit a " + draft.side() + " draft.");
        }
    }

    public BigDecimal quantity() {
        return draft.quantity();
    }

    /** Quantity times limit; {@code null} for a draft without limit. A plan value, not a realised one. */
    public BigDecimal plannedVolume() {
        return draft.limit() == null ? null : draft.limit().multiply(draft.quantity());
    }
}
