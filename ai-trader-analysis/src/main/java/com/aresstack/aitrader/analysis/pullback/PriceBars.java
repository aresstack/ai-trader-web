package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * The daily bars of one stock as plain numbers, oldest first. Ten years of several hundred stocks
 * are held at once, so nothing more than these arrays is kept.
 *
 * <p>Share splits are taken out: the bars before a split are given in today's shares, or every
 * average across it would be wrong. {@link #rawClose} gives the price as it stood then.
 */
final class PriceBars {
    /** From this bar on one old share is this many new ones; below 1 when shares were put together. */
    record Split(int index, double ratio) { }

    /** Average change after some trading days, and the share of stretches that ended higher. */
    record Usual(double mean, double higher, int count) { }

    /** Sessions the slow average runs over. */
    static final int SLOW = 200;

    private final int[] day;
    private final float[] open;
    private final float[] high;
    private final float[] low;
    private final float[] close;
    private final float[] volume;
    private final List<Split> splits;
    private float[] average;
    private float[] belowHigh;
    private final Usual[] usual = new Usual[61];

    private PriceBars(int[] day, float[] open, float[] high, float[] low, float[] close, float[] volume, List<Split> splits) {
        this.day = day;
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.volume = volume;
        this.splits = splits;
    }

    static PriceBars of(List<DailyBar> bars) {
        List<DailyBar> valid = bars.stream().filter(bar -> bar.close().signum() > 0).toList();
        int size = valid.size();
        int[] day = new int[size];
        float[][] values = new float[5][size];
        for (int i = 0; i < size; i++) {
            DailyBar bar = valid.get(i);
            float last = bar.close().floatValue();
            day[i] = (int) bar.session().toEpochDay();
            values[0][i] = bar.open().signum() > 0 ? bar.open().floatValue() : last;
            values[1][i] = Math.max(last, bar.high().floatValue());
            values[2][i] = bar.low().signum() > 0 ? Math.min(last, bar.low().floatValue()) : last;
            values[3][i] = last;
            values[4][i] = bar.volume() == null ? 0 : bar.volume().floatValue();
        }
        return unsplit(day, values);
    }

    /** What the given stocks did on average, day by day; stands for the market where no index is known. */
    static PriceBars mean(Collection<PriceBars> stocks) {
        int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
        for (PriceBars stock : stocks) {
            if (stock.size() < 2) continue;
            first = Math.min(first, stock.day[1]);
            last = Math.max(last, stock.day[stock.last()]);
        }
        if (first > last) return new PriceBars(new int[0], new float[0], new float[0], new float[0], new float[0], new float[0], List.of());
        double[] sum = new double[last - first + 1];
        int[] count = new int[sum.length];
        for (PriceBars stock : stocks) {
            for (int i = 1; i < stock.size(); i++) {
                // One stock's price jump is not the market's.
                sum[stock.day[i] - first] += Math.max(-0.2, Math.min(0.2, stock.change(i - 1, i)));
                count[stock.day[i] - first]++;
            }
        }
        int size = (int) Arrays.stream(count).filter(stocksThatDay -> stocksThatDay > 0).count();
        int[] day = new int[size];
        float[] close = new float[size];
        double level = 1000;
        int i = 0;
        for (int offset = 0; offset < sum.length; offset++) {
            if (count[offset] == 0) continue;
            level *= 1 + sum[offset] / count[offset];
            day[i] = first + offset;
            close[i++] = (float) level;
        }
        return new PriceBars(day, close, close, close, close, new float[size], List.of());
    }

    /** The bars up to a day, as they were when it was the newest one. */
    PriceBars until(LocalDate session) {
        int length = at(session) + 1;
        if (length >= size()) return this;
        return new PriceBars(Arrays.copyOf(day, length), Arrays.copyOf(open, length), Arrays.copyOf(high, length), Arrays.copyOf(low, length),
                Arrays.copyOf(close, length), Arrays.copyOf(volume, length), splits.stream().filter(split -> split.index() < length).toList());
    }

    /**
     * The newest day while it is still traded.
     *
     * @param previousClose close of the day before as the exchange states it, already in today's shares; 0 when unknown
     */
    record Running(LocalDate day, double open, double high, double low, double close, double volume, double previousClose) { }

    /** The same bars with the running day: it replaces the newest bar when that is the same day, or follows it. */
    PriceBars with(Running now) {
        int running = (int) now.day().toEpochDay();
        int size = size();
        if (size == 0 || day[size - 1] > running) return this;
        boolean same = day[size - 1] == running;
        int length = same ? size : size + 1;
        int at = length - 1;
        int[] days = Arrays.copyOf(day, length);
        float[][] values = {Arrays.copyOf(open, length), Arrays.copyOf(high, length), Arrays.copyOf(low, length),
                Arrays.copyOf(close, length), Arrays.copyOf(volume, length)};
        days[at] = running;
        values[0][at] = (float) (now.open() > 0 ? now.open() : now.close());
        values[1][at] = (float) Math.max(now.high(), now.close());
        values[2][at] = (float) (now.low() > 0 ? Math.min(now.low(), now.close()) : now.close());
        values[3][at] = (float) now.close();
        values[4][at] = (float) now.volume();
        List<Split> known = new ArrayList<>(splits);
        if (at > 0 && splits.stream().noneMatch(split -> split.index() == at)) {
            double ratio = Splits.stated(values[3][at - 1], now.previousClose());
            if (ratio != 1) divide(values, known, at, ratio);
        }
        return new PriceBars(days, values[0], values[1], values[2], values[3], values[4], List.copyOf(known));
    }

    /** Looks for splits and brings everything before them to today's shares. */
    private static PriceBars unsplit(int[] day, float[][] values) {
        List<Split> splits = new ArrayList<>();
        for (int i = 1; i < day.length; i++) {
            double ratio = Splits.at(values[0], values[1], values[2], values[3], values[4], i);
            if (ratio != 1) divide(values, splits, i, ratio);
        }
        return new PriceBars(day, values[0], values[1], values[2], values[3], values[4], List.copyOf(splits));
    }

    private static void divide(float[][] values, List<Split> splits, int index, double ratio) {
        splits.add(new Split(index, ratio));
        for (int k = 0; k < index; k++) {
            for (int column = 0; column < 4; column++) values[column][k] /= (float) ratio;
            values[4][k] *= (float) ratio;
        }
    }

    int size() {
        return day.length;
    }

    int last() {
        return day.length - 1;
    }

    LocalDate day(int index) {
        return LocalDate.ofEpochDay(day[index]);
    }

    /** The same as {@link #day} as a number, for loops over thousands of bars. */
    int epoch(int index) {
        return day[index];
    }

    double open(int index) {
        return open[index];
    }

    double high(int index) {
        return high[index];
    }

    double low(int index) {
        return low[index];
    }

    double close(int index) {
        return close[index];
    }

    double volume(int index) {
        return volume[index];
    }

    List<Split> splits() {
        return splits;
    }

    /** The close as it was paid on that day, before later splits. */
    double rawClose(int index) {
        double price = close[index];
        for (Split split : splits) if (split.index() > index) price *= split.ratio();
        return price;
    }

    /** Change from one close to another as a share, e.g. -0.08. */
    double change(int from, int to) {
        return close[from] == 0 ? 0 : (double) close[to] / close[from] - 1;
    }

    /** Position of the newest bar at or before the day; -1 when all are later. */
    int at(LocalDate session) {
        return at((int) session.toEpochDay());
    }

    int at(int epochDay) {
        int found = Arrays.binarySearch(day, epochDay);
        return found >= 0 ? found : -found - 2;
    }

    /** For each bar of the other stock the position of the own bar at or before that day; -1 before the first one. */
    int[] alignedTo(PriceBars other) {
        int[] positions = new int[other.size()];
        int own = -1;
        for (int i = 0; i < positions.length; i++) {
            while (own + 1 < day.length && day[own + 1] <= other.day[i]) own++;
            positions[i] = own;
        }
        return positions;
    }

    /** Average close of the last sessions up to this bar; NaN when there are not that many. */
    double average(int index, int sessions) {
        if (index + 1 < sessions || index < 0) return Double.NaN;
        if (sessions == SLOW) return slow()[index];
        double sum = 0;
        for (int i = index - sessions + 1; i <= index; i++) sum += close[i];
        return sum / sessions;
    }

    private float[] slow() {
        float[] known = average;
        if (known != null) return known;
        float[] line = new float[day.length];
        double sum = 0;
        for (int i = 0; i < line.length; i++) {
            sum += close[i];
            if (i >= SLOW) sum -= close[i - SLOW];
            line[i] = i + 1 < SLOW ? Float.NaN : (float) (sum / SLOW);
        }
        average = line;
        return line;
    }

    /** Distance of the close to the highest close of the 52 weeks before it, as a share; 0 at a new high. */
    double belowHigh(int index) {
        float[] known = belowHigh;
        if (known == null) {
            known = new float[day.length];
            int top = 0;
            for (int i = 0; i < known.length; i++) {
                if (close[i] >= close[top]) top = i;
                else if (i - top > PullbackSpan.YEAR) top = highest(i);
                known[i] = close[i] / close[top] - 1;
            }
            belowHigh = known;
        }
        return known[index];
    }

    /** Position of the highest close within the 52 weeks up to this bar, the newest one of equals. */
    int highest(int index) {
        int top = index;
        for (int i = index - 1; i >= Math.max(0, index - PullbackSpan.YEAR); i--) if (close[i] > close[top]) top = i;
        return top;
    }

    /** Average range of a trading day over the last sessions, gaps included. */
    double range(int index, int sessions) {
        int from = Math.max(1, index - sessions + 1);
        if (index < from) return index < 0 ? 0 : high[index] - low[index];
        double sum = 0;
        for (int i = from; i <= index; i++) sum += Math.max(high[i], close[i - 1]) - Math.min(low[i], close[i - 1]);
        return sum / (index - from + 1);
    }

    /** Average volume of the sessions before this bar; 0 when it is unknown. */
    double usualVolume(int index, int sessions) {
        double sum = 0;
        int count = 0;
        for (int i = Math.max(0, index - sessions); i < index; i++) {
            if (volume[i] <= 0) continue;
            sum += volume[i];
            count++;
        }
        return count < sessions / 2 ? 0 : sum / count;
    }

    /** Whoever bought at the opening after this bar and sold at the close some sessions later: the change as a share; NaN when that lies ahead. */
    double after(int index, int sessions) {
        return index + sessions >= day.length || index < 0 ? Double.NaN : (double) close[index + sessions] / open[index + 1] - 1;
    }

    /** The same for every bar with a slow average. */
    Usual usual(int sessions) {
        Usual known = usual[sessions];
        if (known != null) return known;
        double sum = 0;
        int higher = 0, count = 0;
        for (int i = SLOW - 1; i + sessions < day.length; i++) {
            double change = after(i, sessions);
            sum += change;
            if (change > 0) higher++;
            count++;
        }
        known = count == 0 ? new Usual(0, 0, 0) : new Usual(sum / count, (double) higher / count, count);
        usual[sessions] = known;
        return known;
    }
}
