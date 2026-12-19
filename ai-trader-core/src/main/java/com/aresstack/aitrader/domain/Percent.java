package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Percentages of the depot valuation, rounded to two decimals. */
public final class Percent {
    private Percent() {}

    /** Part relative to the absolute base, in percent; the base must not be zero. */
    public static BigDecimal of(BigDecimal part, BigDecimal base) {
        if (base.signum() == 0) throw new ArithmeticException("Base must not be zero.");
        return part.multiply(BigDecimal.valueOf(100))
                .divide(base.abs(), MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }
}
