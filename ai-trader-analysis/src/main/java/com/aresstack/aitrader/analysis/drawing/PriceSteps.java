package com.aresstack.aitrader.analysis.drawing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Round prices for whatever is placed with the mouse: whole steps of 1, 2 or 5, as fine as the picture tells apart. */
public final class PriceSteps {
    private static final int[] FACTORS = {2, 5, 10};

    private PriceSteps() {
    }

    /**
     * @param perPixel how much the price changes from one pixel to the next
     * @param decimals decimals the prices of the chart are written with
     */
    public static BigDecimal round(double price, double perPixel, int decimals) {
        int most = Math.max(2, decimals);
        BigDecimal step = BigDecimal.ONE.movePointLeft(most);
        for (int i = 0; step.doubleValue() < perPixel && i < 60; i++) {
            BigDecimal unit = BigDecimal.ONE.movePointLeft(most - i / 3);
            step = unit.multiply(BigDecimal.valueOf(FACTORS[i % 3]));
        }
        BigDecimal rounded = BigDecimal.valueOf(price).divide(step, 0, RoundingMode.HALF_UP).multiply(step);
        if (rounded.signum() <= 0) rounded = step;
        return rounded.setScale(Math.max(2, Math.min(most, Math.max(0, rounded.stripTrailingZeros().scale()))), RoundingMode.HALF_UP);
    }
}
