package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntToDoubleFunction;

/** Invented trading days: one per weekday from the 2nd of January 2023. */
final class Days {
    static final LocalDate FIRST = LocalDate.of(2023, 1, 2);

    private Days() {
    }

    static LocalDate day(int index) {
        LocalDate day = FIRST;
        for (int left = index; left > 0; ) {
            day = day.plusDays(1);
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) left--;
        }
        return day;
    }

    static List<DailyBar> bars(int from, double... closes) {
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = day(from);
        for (double close : closes) {
            BigDecimal price = BigDecimal.valueOf(close);
            bars.add(new DailyBar(day, price, price, price, price, BigDecimal.valueOf(1000)));
            do day = day.plusDays(1); while (day.getDayOfWeek().getValue() > 5);
        }
        return bars;
    }

    static PriceHistory history(String isin, String name, int from, double... closes) {
        return PriceHistory.of(isin, name, Situation.Market.US, bars(from, closes), LocalDate.MAX, List.of());
    }

    static PriceHistory history(String isin, double... closes) {
        return history(isin, isin, 0, closes);
    }

    /** Closes that follow from the daily changes, beginning at 100. */
    static double[] closes(int count, IntToDoubleFunction change) {
        double[] closes = new double[count];
        closes[0] = 100;
        for (int i = 1; i < count; i++) closes[i] = closes[i - 1] * (1 + change.applyAsDouble(i));
        return closes;
    }

    /** Daily changes of the given size at random, the same ones every time. */
    static double[] noise(long seed, int count, double size) {
        Random random = new Random(seed);
        double[] changes = new double[count];
        for (int i = 0; i < count; i++) changes[i] = random.nextGaussian() * size;
        return changes;
    }
}
