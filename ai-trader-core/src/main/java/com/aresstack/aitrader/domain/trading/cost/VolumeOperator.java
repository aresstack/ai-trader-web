package com.aresstack.aitrader.domain.trading.cost;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** How an order volume compares with a threshold: "from" (at least) or "above" (strictly more). */
public enum VolumeOperator {
    /** At least the threshold. */
    GTE("ab"),
    /** Strictly more than the threshold. */
    GT("über");

    private final String label;

    VolumeOperator(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean satisfied(BigDecimal volume, BigDecimal threshold) {
        int relation = volume.compareTo(threshold);
        return this == GTE ? relation >= 0 : relation > 0;
    }

    /**
     * Smallest whole number of pieces whose volume at {@code price} satisfies the threshold:
     * ceil(threshold / price) for {@link #GTE}, floor(threshold / price) + 1 for {@link #GT}.
     * Exact decimals, no rounding to whole euros beforehand. Minimum order size, lot size and the
     * price grid are applied by the caller afterwards.
     */
    public BigDecimal minimumQuantity(BigDecimal threshold, BigDecimal price) {
        if (price == null || price.signum() <= 0) throw new IllegalArgumentException("Price must be positive.");
        if (threshold.signum() <= 0) return this == GTE ? BigDecimal.ZERO : BigDecimal.ONE;
        return this == GTE
                ? threshold.divide(price, 0, RoundingMode.CEILING)
                : threshold.divide(price, 0, RoundingMode.FLOOR).add(BigDecimal.ONE);
    }
}
