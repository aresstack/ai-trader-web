package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.AccountPosition;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Pieces of a product somebody holds.
 *
 * @param quantity pieces, more than zero
 * @param cost     what one piece cost on average, in the currency the product trades in; empty when nobody knows
 */
public record Holding(BigDecimal quantity, Optional<BigDecimal> cost) {
    public Holding {
        Objects.requireNonNull(quantity, "quantity");
        if (quantity.signum() <= 0) throw new IllegalArgumentException("A holding has at least one piece.");
        cost = cost == null ? Optional.empty() : cost.filter(price -> price.signum() > 0);
    }

    /** The holding of a depot position; empty when nothing is left of it. */
    public static Optional<Holding> of(AccountPosition position) {
        if (position == null || position.quantity() == null || position.quantity().signum() <= 0) return Optional.empty();
        return Optional.of(new Holding(position.quantity(), Optional.ofNullable(position.averageCost())));
    }
}
