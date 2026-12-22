package com.aresstack.aitrader.domain.trading;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * An exact amount in one currency. Amounts keep the scale they were calculated with; round only
 * for display or where a tariff demands it. Amounts of different currencies never combine:
 * convert explicitly with a sourced exchange rate first.
 */
public record Money(BigDecimal amount, String currency) implements Comparable<Money> {
    public Money {
        Objects.requireNonNull(amount, "amount");
        if (currency == null || currency.isBlank()) throw new IllegalArgumentException("Currency is required.");
        currency = currency.strip().toUpperCase(java.util.Locale.ROOT);
    }

    public static Money of(String amount, String currency) {
        return new Money(new BigDecimal(amount), currency);
    }

    public static Money eur(String amount) {
        return of(amount, "EUR");
    }

    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        return new Money(amount.add(same(other).amount), currency);
    }

    public Money minus(Money other) {
        return new Money(amount.subtract(same(other).amount), currency);
    }

    public Money times(BigDecimal factor) {
        return new Money(amount.multiply(factor), currency);
    }

    public Money negate() {
        return new Money(amount.negate(), currency);
    }

    /** Round half up to the cent, for display and for booked amounts. */
    public Money toCents() {
        return new Money(amount.setScale(2, RoundingMode.HALF_UP), currency);
    }

    public int signum() {
        return amount.signum();
    }

    @Override public int compareTo(Money other) {
        return amount.compareTo(same(other).amount);
    }

    /** Equal amount regardless of scale: 1.0 EUR is 1.00 EUR. */
    public boolean sameValue(Money other) {
        return other != null && currency.equals(other.currency) && amount.compareTo(other.amount) == 0;
    }

    private Money same(Money other) {
        Objects.requireNonNull(other, "other");
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Currencies differ: " + currency + " and " + other.currency + ".");
        }
        return other;
    }

    @Override public String toString() {
        return amount.toPlainString() + " " + currency;
    }
}
