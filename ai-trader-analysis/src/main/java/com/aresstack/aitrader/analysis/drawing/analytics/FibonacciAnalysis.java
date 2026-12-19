package com.aresstack.aitrader.analysis.drawing.analytics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fibonacci retracements, fans, arcs and time zones between two anchor points.
 *
 * <p>Like in the earlier ProTrader the first anchor is level 0 % and the second anchor 100 %;
 * levels above 100 % are extensions beyond the second anchor.
 */
public final class FibonacciAnalysis {
    /** Classic retracement ratios. */
    public static final List<Ratio> RETRACEMENT = ratios(0, 0.236, 0.382, 0.5, 0.618, 0.786, 1);
    /** Retracement ratios plus the common extensions. */
    public static final List<Ratio> EXTENDED = ratios(0, 0.236, 0.382, 0.5, 0.618, 0.786, 1, 1.618, 2.618, 4.236);
    /** Fan and arc ratios; 0 % and 100 % are omitted because they coincide with the trend line. */
    public static final List<Ratio> FAN = ratios(0.236, 0.382, 0.5, 0.618, 0.786, 1);
    /** Fibonacci numbers used as multiples of the unit distance for time zones. */
    public static final List<Integer> TIME_ZONE_NUMBERS = List.of(0, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89, 144);

    private FibonacciAnalysis() {
    }

    /** Horizontal price levels: {@code y0 + (y1 - y0) * ratio}. */
    public static List<Level> retracement(double y0, double y1, List<Ratio> ratios) {
        double span = y1 - y0;
        List<Level> levels = new ArrayList<>(ratios.size());
        for (Ratio ratio : ratios) levels.add(new Level(ratio, y0 + span * ratio.value()));
        return List.copyOf(levels);
    }

    /**
     * Fan rays from the first anchor through the points at {@code x1} that divide the price span
     * by each ratio. A vertical anchor pair yields no rays.
     */
    public static List<Ray> fan(double x0, double y0, double x1, double y1, List<Ratio> ratios) {
        double dx = x1 - x0;
        if (dx == 0 || !Double.isFinite(dx)) return List.of();
        int direction = dx > 0 ? 1 : -1;
        double span = y1 - y0;
        List<Ray> rays = new ArrayList<>(ratios.size());
        for (Ratio ratio : ratios) rays.add(new Ray(ratio, x0, y0, span * ratio.value() / dx, direction));
        return List.copyOf(rays);
    }

    /**
     * Radii of the arcs around the second anchor: each ratio of the distance between both anchors.
     * The caller measures the distance in its own (screen) coordinates, because a circle in
     * time/price units would not stay round on screen.
     */
    public static List<Level> arcRadii(double distance, List<Ratio> ratios) {
        double d = Math.abs(distance);
        List<Level> radii = new ArrayList<>(ratios.size());
        for (Ratio ratio : ratios) radii.add(new Level(ratio, d * ratio.value()));
        return List.copyOf(radii);
    }

    /**
     * Vertical time zones: starting at {@code x0}, one line at each Fibonacci multiple of the unit
     * {@code |x1 - x0|}, in the direction of the second anchor, up to {@code limit} inclusive.
     */
    public static List<Level> timeZones(double x0, double x1, double limit) {
        double unit = x1 - x0;
        if (unit == 0 || !Double.isFinite(unit)) return List.of(new Level(new Ratio(0, "0"), x0));
        List<Level> zones = new ArrayList<>();
        for (int n : TIME_ZONE_NUMBERS) {
            double x = x0 + unit * n;
            if (unit > 0 ? x > limit : x < limit) break;
            zones.add(new Level(new Ratio(n, Integer.toString(n)), x));
        }
        return List.copyOf(zones);
    }

    /** German percentage caption, e.g. 0.618 becomes "61,8 %". */
    public static String percent(double ratio) {
        double pct = Math.round(ratio * 1000) / 10.0;
        String text = pct == Math.rint(pct)
                ? String.format(Locale.GERMANY, "%.0f", pct)
                : String.format(Locale.GERMANY, "%.1f", pct);
        return text + " %";
    }

    private static List<Ratio> ratios(double... values) {
        List<Ratio> ratios = new ArrayList<>(values.length);
        for (double value : values) ratios.add(new Ratio(value, percent(value)));
        return List.copyOf(ratios);
    }
}
