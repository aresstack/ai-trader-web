package com.aresstack.aitrader.domain.practice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * The fee a practice account assumes for an order while no confirmed tariff states one: a fixed
 * amount plus a share of the order value, within a minimum and a maximum. All amounts in euros.
 * Whatever is booked with it is marked as assumed.
 *
 * @param percent share of the order value in percent, e.g. 0.25
 */
public record PracticeFees(BigDecimal fixed, BigDecimal percent, BigDecimal minimum, BigDecimal maximum) {
    /** A usual German online broker: 4.90 plus 0.25 %, at least 9.90 and at most 59.90 euros. */
    public static final PracticeFees USUAL = new PracticeFees(new BigDecimal("4.90"), new BigDecimal("0.25"),
            new BigDecimal("9.90"), new BigDecimal("59.90"));

    public PracticeFees {
        fixed = notNegative(fixed, "fixed");
        percent = notNegative(percent, "percent");
        minimum = notNegative(minimum, "minimum");
        maximum = notNegative(maximum, "maximum");
        if (maximum.compareTo(minimum) < 0) throw new IllegalArgumentException("The maximum fee must not be below the minimum.");
    }

    private static BigDecimal notNegative(BigDecimal value, String field) {
        Objects.requireNonNull(value, field);
        if (value.signum() < 0) throw new IllegalArgumentException(field + " must not be negative.");
        return value;
    }

    /** The assumed fee of an order of this value, to the cent. */
    public BigDecimal of(BigDecimal orderValue) {
        BigDecimal share = orderValue.abs().multiply(percent).movePointLeft(2);
        return fixed.add(share).max(minimum).min(maximum).setScale(2, RoundingMode.HALF_UP);
    }
}
