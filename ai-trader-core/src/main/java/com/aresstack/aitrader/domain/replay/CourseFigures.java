package com.aresstack.aitrader.domain.replay;

import java.util.List;
import java.util.function.ToDoubleBiFunction;

/**
 * Figures of a course as they could be known on one of its days: every method takes the index of
 * a day and reads that day and the ones before it, never a later one.
 */
public final class CourseFigures {
    /**
     * A straight line through the closing prices of a stretch.
     *
     * @param move how far the line leads from its first to its last day, in percent of its start
     * @param fit  0 to 1: how closely the prices keep to it (coefficient of determination)
     */
    public record Slope(double move, double fit) { }

    private final int size;
    private final double[] open, high, low, close, volume;
    private final double[] closes, volumes, ranges;

    private CourseFigures(int size, ToDoubleBiFunction<Integer, Integer> value) {
        this.size = size;
        open = new double[size];
        high = new double[size];
        low = new double[size];
        close = new double[size];
        volume = new double[size];
        closes = new double[size + 1];
        volumes = new double[size + 1];
        ranges = new double[size + 1];
        for (int i = 0; i < size; i++) {
            open[i] = value.applyAsDouble(i, 0);
            high[i] = value.applyAsDouble(i, 1);
            low[i] = value.applyAsDouble(i, 2);
            close[i] = value.applyAsDouble(i, 3);
            volume[i] = value.applyAsDouble(i, 4);
            closes[i + 1] = closes[i] + close[i];
            volumes[i + 1] = volumes[i] + volume[i];
            ranges[i + 1] = ranges[i] + range(i);
        }
    }

    public static CourseFigures of(List<ReplayBar> bars) {
        return new CourseFigures(bars.size(), (i, field) -> {
            ReplayBar bar = bars.get(i);
            return switch (field) {
                case 0 -> bar.open();
                case 1 -> bar.high();
                case 2 -> bar.low();
                case 3 -> bar.close();
                default -> bar.volume();
            };
        });
    }

    /** The same figures of what the user sees. */
    public static CourseFigures ofSeen(List<SeenBar> bars) {
        return new CourseFigures(bars.size(), (i, field) -> {
            SeenBar bar = bars.get(i);
            return switch (field) {
                case 0 -> bar.open();
                case 1 -> bar.high();
                case 2 -> bar.low();
                case 3 -> bar.close();
                default -> bar.volume();
            };
        });
    }

    public int size() {
        return size;
    }

    public double open(int i) {
        return open[i];
    }

    public double high(int i) {
        return high[i];
    }

    public double low(int i) {
        return low[i];
    }

    public double close(int i) {
        return close[i];
    }

    public double volume(int i) {
        return volume[i];
    }

    /** The day's span including the gap to the close before it. */
    public double range(int i) {
        if (i == 0) return high[0] - low[0];
        return Math.max(high[i], close[i - 1]) - Math.min(low[i], close[i - 1]);
    }

    /** What the price usually moves within a day: the mean range of the last 14 days, this one included. */
    public double usualRange(int i) {
        int from = Math.max(0, i - 13);
        return (ranges[i + 1] - ranges[from]) / (i + 1 - from);
    }

    /** Mean closing price of the last {@code days} days; NaN when the course is not that long yet. */
    public double average(int i, int days) {
        return i + 1 < days ? Double.NaN : (closes[i + 1] - closes[i + 1 - days]) / days;
    }

    /** The day's turnover as a multiple of what was usual in the 20 days before; NaN without turnover. */
    public double turnover(int i) {
        int from = Math.max(0, i - 20);
        double usual = i == from ? 0 : (volumes[i] - volumes[from]) / (i - from);
        return usual > 0 ? volume[i] / usual : Double.NaN;
    }

    /** Highest price of the last {@code days} days, this one included. */
    public double highest(int i, int days) {
        double found = high[i];
        for (int k = Math.max(0, i - days + 1); k < i; k++) found = Math.max(found, high[k]);
        return found;
    }

    /** Lowest price of the last {@code days} days, this one included. */
    public double lowest(int i, int days) {
        double found = low[i];
        for (int k = Math.max(0, i - days + 1); k < i; k++) found = Math.min(found, low[k]);
        return found;
    }

    /** The day of the lowest price within the last {@code days} days; the latest one of equal lows. */
    public int lowestDay(int i, int days) {
        int found = i;
        for (int k = i - 1; k >= Math.max(0, i - days + 1); k--) if (low[k] < low[found]) found = k;
        return found;
    }

    /** Change of the closing price over the last {@code days} days in percent. */
    public double change(int i, int days) {
        return (close[i] / close[Math.max(0, i - days)] - 1) * 100;
    }

    /** Where the day closed within its own span: 0 at the low, 1 at the high, 0.5 without a span. */
    public double closedAt(int i) {
        double span = high[i] - low[i];
        return span > 0 ? (close[i] - low[i]) / span : 0.5;
    }

    /** The line through the last {@code days} closing prices. */
    public Slope slope(int i, int days) {
        int from = Math.max(0, i - days + 1);
        int n = i - from + 1;
        if (n < 3) return new Slope(0, 0);
        double meanX = (n - 1) / 2.0;
        double meanY = (closes[i + 1] - closes[from]) / n;
        double xx = 0, xy = 0, yy = 0;
        for (int k = 0; k < n; k++) {
            double x = k - meanX, y = close[from + k] - meanY;
            xx += x * x;
            xy += x * y;
            yy += y * y;
        }
        double slope = xy / xx;
        double start = meanY - slope * meanX;
        return new Slope(start > 0 ? slope * (n - 1) / start * 100 : 0, yy > 0 ? slope * slope * xx / yy : 0);
    }

    /**
     * How often the closing price went all the way from the upper to the lower third of what it
     * covered in the last {@code days} days, or back: many times where a price swings to and fro,
     * once or twice where it only fell and recovered.
     */
    public int swings(int i, int days) {
        int from = Math.max(0, i - days + 1);
        double least = close[from], most = close[from];
        for (int k = from + 1; k <= i; k++) {
            least = Math.min(least, close[k]);
            most = Math.max(most, close[k]);
        }
        double third = (most - least) / 3;
        int side = 0, swings = 0;
        for (int k = from; k <= i && third > 0; k++) {
            int now = close[k] >= most - third ? 1 : close[k] <= least + third ? -1 : 0;
            if (now == 0 || now == side) continue;
            if (side != 0) swings++;
            side = now;
        }
        return swings;
    }

    /**
     * The low a stop belongs below: the lowest price of the latest pullback. It is the last day of
     * the previous {@code days} whose low is not undercut by the three days on either side, seen
     * from today; without one the lowest price of the last ten days.
     */
    public double lastLow(int i, int days) {
        for (int k = i - 1; k >= Math.max(3, i - days); k--) {
            boolean lowest = true;
            for (int n = Math.max(0, k - 3); n <= Math.min(i, k + 3) && lowest; n++) lowest = low[n] >= low[k];
            if (lowest && low[k] < close[i]) return low[k];
        }
        return lowest(i, 10);
    }
}
