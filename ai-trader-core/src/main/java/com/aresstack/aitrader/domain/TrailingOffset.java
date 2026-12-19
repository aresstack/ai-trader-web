package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Distance a trailing stop keeps from the best price reached since the order was placed.
 *
 * <p>{@code ABSOLUTE} is a price distance in the listing's currency, {@code PERCENT} a share of
 * that best price (e.g. 5 for five percent).
 */
public record TrailingOffset(BigDecimal amount, Unit unit) {
    public enum Unit { ABSOLUTE, PERCENT }

    public TrailingOffset {
        Objects.requireNonNull(unit, "unit");
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("Trailing offset must be positive.");
        if (unit == Unit.PERCENT && amount.compareTo(new BigDecimal("100")) >= 0) {
            throw new IllegalArgumentException("Trailing offset in percent must be below 100.");
        }
    }

    /** Initial stop for a trailing stop that starts from {@code reference}; sell stops trail below, buy stops above. */
    public BigDecimal initialStop(OrderDraft.Side side, BigDecimal reference) {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(reference, "reference");
        BigDecimal distance = unit == Unit.ABSOLUTE ? amount
                : reference.multiply(amount).divide(new BigDecimal("100"), java.math.MathContext.DECIMAL64);
        return side == OrderDraft.Side.SELL ? reference.subtract(distance) : reference.add(distance);
    }
}
