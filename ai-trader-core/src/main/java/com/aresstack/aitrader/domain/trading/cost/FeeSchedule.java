package com.aresstack.aitrader.domain.trading.cost;

import java.math.BigDecimal;

/**
 * The broker's own fee of one rule: fixed part plus percentage of the assessment base, clamped
 * to a minimum and a maximum. Parts that do not exist are {@code null}, not zero.
 *
 * @param percent percentage of the base, e.g. 0.25 for 0.25 %
 */
public record FeeSchedule(BigDecimal fixed, BigDecimal percent, BigDecimal minimum, BigDecimal maximum) {
    public FeeSchedule {
        if (minimum != null && maximum != null && minimum.compareTo(maximum) > 0) {
            throw new IllegalArgumentException("Minimum fee must not exceed the maximum fee.");
        }
    }

    public static FeeSchedule fixed(String amount) {
        return new FeeSchedule(new BigDecimal(amount), null, null, null);
    }

    public static FeeSchedule free() {
        return new FeeSchedule(BigDecimal.ZERO, null, null, null);
    }

    /** Fee for a base amount, unrounded. */
    public BigDecimal feeFor(BigDecimal base) {
        BigDecimal fee = fixed == null ? BigDecimal.ZERO : fixed;
        if (percent != null) fee = fee.add(base.multiply(percent).movePointLeft(2));
        if (minimum != null && fee.compareTo(minimum) < 0) fee = minimum;
        if (maximum != null && fee.compareTo(maximum) > 0) fee = maximum;
        return fee;
    }
}
