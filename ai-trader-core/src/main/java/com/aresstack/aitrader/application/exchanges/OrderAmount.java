package com.aresstack.aitrader.application.exchanges;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** How much an order is about: a sum of money or a number of pieces. */
public record OrderAmount(BigDecimal value, Unit unit) {
    public enum Unit { MONEY, PIECES }

    /** How far the price of the pieces may move away from the sum before their number changes. */
    private static final BigDecimal LEEWAY = new BigDecimal("0.03");

    public OrderAmount {
        Objects.requireNonNull(unit, "unit");
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException("An order is about more than nothing.");
    }

    public static OrderAmount money(BigDecimal value) {
        return new OrderAmount(value, Unit.MONEY);
    }

    public static OrderAmount pieces(BigDecimal value) {
        return new OrderAmount(value, Unit.PIECES);
    }

    /**
     * The pieces of the order: for a sum of money the whole ones it pays for, and at least one, so that a security dearer than
     * the sum can be compared too.
     *
     * @param price  price of one piece in the currency of the sum
     * @param before the number found last, or null. It stays while it still comes close to the sum, because a number
     *               that changes with every price cannot be read.
     */
    public BigDecimal at(BigDecimal price, BigDecimal before) {
        if (unit == Unit.PIECES) return value;
        if (price == null || price.signum() <= 0) return before == null ? BigDecimal.ONE : before;
        if (before != null && before.multiply(price).compareTo(value.multiply(BigDecimal.ONE.add(LEEWAY))) <= 0
                && before.add(BigDecimal.ONE).multiply(price).compareTo(value.multiply(BigDecimal.ONE.subtract(LEEWAY))) > 0) return before;
        return value.divide(price, 0, RoundingMode.FLOOR).max(BigDecimal.ONE);
    }
}
