package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;
import java.util.function.IntToDoubleFunction;

/**
 * The closing prices of one fund by trading day. Everything the ETF screener computes from prices starts here, so list, chart and
 * comparison always say the same. A span reaches back from the newest day as everywhere in the application: "1 Jahr" compares with
 * the last close on or before the same date a year ago.
 */
public final class FundCourse {
    /** How far back somebody looks. */
    public enum Span {
        MONTH("1 Monat", 1), HALF_YEAR("6 Monate", 6), YEAR("1 Jahr", 12), THREE_YEARS("3 Jahre", 36), FIVE_YEARS("5 Jahre", 60), TEN_YEARS("10 Jahre", 120);

        private final String label;
        private final int months;

        Span(String label, int months) {
            this.label = label;
            this.months = months;
        }

        public String label() {
            return label;
        }

        public LocalDate before(LocalDate day) {
            return day.minusMonths(months);
        }
    }

    /** A course that begins this many days after the start of a span still counts as reaching it: a holiday may be in between. */
    private static final int GRACE = 5;

    private final LocalDate[] days;
    private final double[] closes;

    private FundCourse(LocalDate[] days, double[] closes) {
        this.days = days;
        this.closes = closes;
    }

    public static FundCourse of(DailySeries series) {
        return of(series.bars());
    }

    /** @param bars oldest first */
    public static FundCourse of(List<DailyBar> bars) {
        return of(bars.size(), at -> bars.get(at).session(), at -> bars.get(at).close().doubleValue());
    }

    /** @param day the trading days, oldest first; days without a price are left out */
    public static FundCourse of(int count, IntFunction<LocalDate> day, IntToDoubleFunction close) {
        LocalDate[] days = new LocalDate[count];
        double[] closes = new double[count];
        int size = 0;
        for (int at = 0; at < count; at++) {
            double price = close.applyAsDouble(at);
            if (!(price > 0) || Double.isInfinite(price)) continue;
            days[size] = day.apply(at);
            closes[size++] = price;
        }
        return new FundCourse(Arrays.copyOf(days, size), Arrays.copyOf(closes, size));
    }

    /** This course as far back as it reaches, with a newer reading in place of its last days; the price of a running day still moves. */
    public FundCourse continued(FundCourse newer) {
        if (newer.isEmpty()) return this;
        int older = on(newer.first().minusDays(1)) + 1;
        LocalDate[] allDays = Arrays.copyOf(days, older + newer.size());
        double[] allCloses = Arrays.copyOf(closes, allDays.length);
        System.arraycopy(newer.days, 0, allDays, older, newer.size());
        System.arraycopy(newer.closes, 0, allCloses, older, newer.size());
        return new FundCourse(allDays, allCloses);
    }

    public int size() {
        return days.length;
    }

    public boolean isEmpty() {
        return days.length == 0;
    }

    public LocalDate day(int at) {
        return days[at];
    }

    public double close(int at) {
        return closes[at];
    }

    public LocalDate first() {
        return days[0];
    }

    public LocalDate last() {
        return days[days.length - 1];
    }

    /** Position of the newest day on or before the given one; -1 when the course begins later. */
    public int on(LocalDate day) {
        int found = Arrays.binarySearch(days, day);
        return found >= 0 ? found : -found - 2;
    }

    /** Where a span ending on the newest day begins; -1 when the course does not reach that far back. */
    public int start(Span span) {
        if (isEmpty()) return -1;
        LocalDate from = span.before(last());
        int at = on(from);
        return at >= 0 ? at : first().isAfter(from.plusDays(GRACE)) ? -1 : 0;
    }

    /** Change in percent over a span; NaN when the fund is younger. */
    public double change(Span span) {
        int from = start(span);
        return from < 0 || from == days.length - 1 ? Double.NaN : (closes[days.length - 1] / closes[from] - 1) * 100;
    }

    /** The deepest fall from a high within a span in percent, zero or less; NaN when the fund is younger. */
    public double deepestFall(Span span) {
        int from = start(span);
        if (from < 0) return Double.NaN;
        double high = 0, deepest = 0;
        for (int at = from; at < closes.length; at++) {
            high = Math.max(high, closes[at]);
            deepest = Math.min(deepest, closes[at] / high - 1);
        }
        return deepest * 100;
    }

    /** The closes of the newest days, oldest first, for a small line. */
    public double[] recent(int count) {
        return Arrays.copyOfRange(closes, Math.max(0, closes.length - count), closes.length);
    }
}
