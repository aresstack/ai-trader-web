package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * How much an order is about while nobody has said it: the windows about prices start with it, and the advisors reckon with it.
 *
 * @param why where the amount comes from, as an advisor says it
 */
public record UsualOrder(OrderAmount amount, String why) {
    public UsualOrder {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(why, "why");
    }

    /**
     * @param held  pieces in the depot, with which a sale starts; empty when there are none
     * @param typed what the user has typed last in one of these windows
     * @param stake what the user usually puts into one trade
     */
    public static UsualOrder of(Side side, Optional<BigDecimal> held, Optional<OrderAmount> typed, Money stake) {
        if (side == Side.SELL && held.isPresent()) return new UsualOrder(OrderAmount.pieces(held.get()), "so viel hat der Nutzer im Depot");
        return typed.map(amount -> new UsualOrder(amount, "so viel hat der Nutzer in den Kursfenstern eingestellt"))
                .orElseGet(() -> new UsualOrder(OrderAmount.money(stake.amount()), "so viel setzt der Nutzer üblicherweise ein"));
    }
}
