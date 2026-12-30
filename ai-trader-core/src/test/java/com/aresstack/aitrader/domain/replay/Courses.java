package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.application.replay.InventedCourses;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Courses for the tests; nothing in them was ever traded. */
public final class Courses {
    public static final LocalDate FIRST = LocalDate.of(2019, 3, 4);

    private Courses() {
    }

    /** A quiet past of 150 days closing at 50, then these days as {open, high, low, close}. */
    public static ReplayCourse after(double[]... days) {
        List<ReplayBar> bars = new ArrayList<>();
        for (int i = 0; i < 150; i++) bars.add(new ReplayBar(FIRST.plusDays(i), 50, 50.5, 49.5, 50, 1_000));
        for (double[] day : days) bars.add(new ReplayBar(FIRST.plusDays(bars.size()), day[0], day[1], day[2], day[3], 1_000));
        return new ReplayCourse("DEMO0001", "Geheime Werke AG", "Übungsbörse", true, bars);
    }

    /** The day asked about in {@link #after}. */
    public static final int MOMENT = 149;

    /** Forty days that follow a quiet past, each closing at these prices one after the other, the last one repeated. */
    public static ReplayCourse closing(double... closes) {
        double[][] days = new double[41][];
        double before = 50;
        for (int i = 0; i < days.length; i++) {
            double close = closes[Math.min(i, closes.length - 1)];
            days[i] = new double[] {before, Math.max(before, close) + 0.1, Math.min(before, close) - 0.1, close};
            before = close;
        }
        return after(days);
    }

    public static InventedCourses.Cast cast(int shares) {
        List<InventedCourses.Share> companies = new ArrayList<>();
        for (int i = 1; i <= shares; i++) {
            companies.add(new InventedCourses.Share("DEMO-" + i, "Erfundene Firma " + i, List.of("Großauftrag"), List.of("Gewinnwarnung")));
        }
        return new InventedCourses.Cast(42, LocalDate.of(2016, 1, 4), 1_600, companies, List.of("Gute Zahlen"), List.of("Schlechte Zahlen"), List.of("Alle Börsen fallen"));
    }
}
