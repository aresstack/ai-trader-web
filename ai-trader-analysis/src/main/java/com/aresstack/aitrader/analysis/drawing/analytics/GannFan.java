package com.aresstack.aitrader.analysis.drawing.analytics;

import java.util.ArrayList;
import java.util.List;

/**
 * Gann fan: rays from an origin whose slopes are fixed multiples of the 1x1 line.
 *
 * <p>The second anchor defines the 1x1 line, i.e. how much price corresponds to one time unit.
 * A ratio "1x2" rises one price unit per two time units (half the slope), "2x1" twice the slope.
 */
public final class GannFan {
    /** The nine classic Gann angles, flattest first. */
    public static final List<Ratio> ANGLES = List.of(
            new Ratio(1.0 / 8, "1x8"), new Ratio(1.0 / 4, "1x4"), new Ratio(1.0 / 3, "1x3"),
            new Ratio(1.0 / 2, "1x2"), new Ratio(1, "1x1"), new Ratio(2, "2x1"),
            new Ratio(3, "3x1"), new Ratio(4, "4x1"), new Ratio(8, "8x1"));

    private GannFan() {
    }

    /** Rays through the origin with the 1x1 slope given by the second anchor. */
    public static List<Ray> rays(double x0, double y0, double x1, double y1) {
        double dx = x1 - x0;
        if (dx == 0 || !Double.isFinite(dx)) return List.of();
        int direction = dx > 0 ? 1 : -1;
        double unitSlope = (y1 - y0) / dx;
        List<Ray> rays = new ArrayList<>(ANGLES.size());
        for (Ratio angle : ANGLES) rays.add(new Ray(angle, x0, y0, unitSlope * angle.value(), direction));
        return List.copyOf(rays);
    }
}
