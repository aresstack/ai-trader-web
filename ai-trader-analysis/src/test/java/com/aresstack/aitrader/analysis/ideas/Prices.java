package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Invented daily prices for the tests of the idea rules. */
final class Prices {
    static final IdeaSecurity SHARE = new IdeaSecurity("XX0000000001", "demo-1", "DEM", "Demo AG", "EUR", "de", "Maschinenbau");

    private final List<DailyBar> bars = new ArrayList<>();
    private LocalDate day;

    private Prices(LocalDate first) {
        day = first;
    }

    static Prices from(LocalDate first) {
        return new Prices(first);
    }

    /** One trading day with a given volume. */
    Prices day(double open, double high, double low, double close, double volume) {
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.plusDays(1);
        bars.add(new DailyBar(day, price(open), price(high), price(low), price(close), BigDecimal.valueOf(volume)));
        day = day.plusDays(1);
        return this;
    }

    /** So many days that lead evenly from the last close to a new one, each half a percent wide around its body. */
    Prices to(double close, int days) {
        double start = bars.isEmpty() ? close : bars.getLast().close().doubleValue();
        for (int i = 1; i <= days; i++) {
            double open = start + (close - start) * (i - 1) / days, end = start + (close - start) * i / days;
            day(open, Math.max(open, end) * 1.005, Math.min(open, end) * 0.995, end, 100_000);
        }
        return this;
    }

    List<DailyBar> bars() {
        return List.copyOf(bars);
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    /** A random walk with an upward drift and phases of different movement. */
    static List<DailyBar> random(long seed, int days, LocalDate first) {
        Random random = new Random(seed);
        Prices prices = from(first);
        double close = 40 + random.nextInt(60);
        for (int i = 0; i < days; i++) {
            double size = (i / 120 % 2 == 0 ? 0.012 : 0.022) * (0.7 + random.nextDouble() * 0.6);
            double open = close * (1 + random.nextGaussian() * size * 0.3);
            double end = Math.max(1, open * (1 + random.nextGaussian() * size + 0.0004));
            double high = Math.max(open, end) * (1 + Math.abs(random.nextGaussian()) * size * 0.5);
            double low = Math.min(open, end) * (1 - Math.abs(random.nextGaussian()) * size * 0.5);
            prices.day(open, high, low, end, 80_000 + random.nextInt(120_000));
            close = end;
        }
        return prices.bars();
    }
}
