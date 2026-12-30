package com.aresstack.aitrader.analysis.research.screener;

/**
 * How much of a usual day's volume is traded by a certain minute of the session. Trading is busiest after the opening and
 * at the close, so the volume at half time is not half the day's. The curves are rounded and rough on purpose: they are
 * there to tell "three times as much as usual" from "as usual" in the middle of a session, nothing finer.
 */
public enum VolumeCurve {
    /** Regular American session, 390 minutes. */
    US(new double[][] {{0, 0}, {15, 0.09}, {30, 0.15}, {60, 0.24}, {90, 0.31}, {120, 0.37}, {180, 0.46}, {240, 0.54}, {300, 0.63},
            {330, 0.69}, {360, 0.77}, {385, 0.9}, {390, 1}}),
    /** Xetra, 510 minutes and the closing auction. */
    EUROPE(new double[][] {{0, 0}, {15, 0.05}, {30, 0.08}, {60, 0.13}, {120, 0.22}, {180, 0.29}, {240, 0.35}, {300, 0.41}, {360, 0.48},
            {390, 0.53}, {450, 0.66}, {480, 0.72}, {510, 0.78}, {516, 1}});

    private static final int TOO_EARLY = 15;

    private final double[][] points;

    VolumeCurve(double[][] points) {
        this.points = points;
    }

    /** The part traded so many minutes after the opening; NaN in the first quarter of an hour, when nobody can tell yet. */
    public double share(double minutes) {
        if (minutes < TOO_EARLY) return Double.NaN;
        for (int i = 1; i < points.length; i++) {
            if (minutes <= points[i][0]) {
                double[] before = points[i - 1], after = points[i];
                return before[1] + (after[1] - before[1]) * (minutes - before[0]) / (after[0] - before[0]);
            }
        }
        return 1;
    }
}
