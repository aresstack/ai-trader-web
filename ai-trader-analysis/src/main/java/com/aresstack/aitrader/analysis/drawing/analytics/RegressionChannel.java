package com.aresstack.aitrader.analysis.drawing.analytics;

import java.util.Optional;
import java.util.function.IntToDoubleFunction;

/**
 * Linear regression channel: least squares line through the closes between two time positions,
 * with parallel boundaries at the largest deviation (as in the earlier ProTrader) and at a
 * configurable number of standard deviations.
 *
 * @param fromX        first sample position used for the fit
 * @param toX          last sample position used for the fit
 * @param intercept    regression value at position 0
 * @param slope        price change per time unit
 * @param maxDeviation largest absolute distance of a sample from the line
 * @param stdDeviation standard deviation of the residuals
 */
public record RegressionChannel(int fromX, int toX, double intercept, double slope,
                                double maxDeviation, double stdDeviation) {

    /** How far the channel boundaries lie from the regression line. */
    public enum Width {
        /** Boundaries touch the most distant sample, so every close lies inside the channel. */
        MAX_DEVIATION,
        /** Boundaries at two standard deviations. */
        TWO_SIGMA
    }

    /**
     * Fit the channel over the sample positions between {@code a} and {@code b} (inclusive, in any
     * order, clamped to {@code 0..count-1}). Samples that are not finite are skipped.
     *
     * @return empty when fewer than two usable samples remain
     */
    public static Optional<RegressionChannel> fit(int a, int b, int count, IntToDoubleFunction value) {
        if (count < 2) return Optional.empty();
        int from = clamp(Math.min(a, b), count);
        int to = clamp(Math.max(a, b), count);
        double sx = 0, sy = 0, sxy = 0, sxx = 0;
        int n = 0;
        for (int i = from; i <= to; i++) {
            double y = value.applyAsDouble(i);
            if (!Double.isFinite(y)) continue;
            sx += i;
            sy += y;
            sxy += i * y;
            sxx += (double) i * i;
            n++;
        }
        if (n < 2) return Optional.empty();
        double denominator = n * sxx - sx * sx;
        if (denominator == 0) return Optional.empty();
        double slope = (n * sxy - sx * sy) / denominator;
        double intercept = (sy - slope * sx) / n;
        double max = 0, squares = 0;
        for (int i = from; i <= to; i++) {
            double y = value.applyAsDouble(i);
            if (!Double.isFinite(y)) continue;
            double residual = y - (intercept + slope * i);
            max = Math.max(max, Math.abs(residual));
            squares += residual * residual;
        }
        return Optional.of(new RegressionChannel(from, to, intercept, slope, max, Math.sqrt(squares / n)));
    }

    /** Value of the regression line at a time position. */
    public double valueAt(double x) {
        return intercept + slope * x;
    }

    /** Distance of the boundaries from the regression line. */
    public double offset(Width width) {
        return width == Width.TWO_SIGMA ? 2 * stdDeviation : maxDeviation;
    }

    public double upperAt(double x, Width width) {
        return valueAt(x) + offset(width);
    }

    public double lowerAt(double x, Width width) {
        return valueAt(x) - offset(width);
    }

    private static int clamp(int index, int count) {
        return Math.max(0, Math.min(count - 1, index));
    }
}
