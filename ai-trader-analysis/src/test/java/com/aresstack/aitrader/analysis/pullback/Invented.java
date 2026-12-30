package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.research.history.DailyBar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Invented daily bars for the tests of this package. */
final class Invented {
    static final LocalDate START = LocalDate.of(2022, 1, 3);

    private Invented() {
    }

    /** Weekdays from {@link #START} on. */
    static List<LocalDate> days(int count) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = START; days.size() < count; day = day.plusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(day);
        }
        return days;
    }

    /** Daily changes as shares, normally distributed around the drift. */
    static double[] changes(int count, double drift, double spread, long seed) {
        Random random = new Random(seed);
        double[] changes = new double[count];
        for (int i = 1; i < count; i++) changes[i] = drift + spread * random.nextGaussian();
        return changes;
    }

    /** Bars whose closes follow the changes; each opens at the close before and moves half a percent around both. */
    static List<DailyBar> bars(double start, double... changes) {
        List<LocalDate> days = days(changes.length);
        List<DailyBar> bars = new ArrayList<>();
        double before = start;
        for (int i = 0; i < changes.length; i++) {
            double close = before * (1 + changes[i]);
            bars.add(bar(days.get(i), before, Math.max(before, close) * 1.005, Math.min(before, close) * 0.995, close, 1_000_000));
            before = close;
        }
        return bars;
    }

    static DailyBar bar(LocalDate day, double open, double high, double low, double close, double volume) {
        return new DailyBar(day, number(open), number(high), number(low), number(close), number(volume));
    }

    private static BigDecimal number(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_EVEN);
    }

    static double[] plus(double[] first, double factor, double[] second) {
        double[] sum = new double[first.length];
        for (int i = 0; i < sum.length; i++) sum[i] = first[i] + factor * second[i];
        return sum;
    }
}
