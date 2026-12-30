package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile.Span;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Measures how much a price fluctuates: the standard deviation of the daily changes over spans of several lengths. */
public final class VolatilityMeasure {
    /** Trading days of the spans: a month, a quarter, half a year and a year. */
    private static final int[] SPANS = {20, 60, 120, 250};
    /** Trading days of the last twelve months, on each of which one of the compared spans ended. */
    private static final int COMPARED = 250;
    /** Finished days that serve every span. */
    public static final int SESSIONS = SPANS[SPANS.length - 1] + COMPARED;

    private VolatilityMeasure() {
    }

    /** Empty with less than a month of days. */
    public static Optional<VolatilityProfile> of(PriceHistory prices) {
        double[] changes = changes(prices);
        List<Span> spans = new ArrayList<>();
        for (int sessions : SPANS) {
            int count = Math.min(COMPARED, changes.length - sessions + 1);
            if (count < 1) break;
            double[] past = new double[count];
            for (int back = 0; back < count; back++) past[back] = yearly(changes, changes.length - back - sessions, sessions);
            spans.add(span(sessions, past));
        }
        return spans.isEmpty() ? Optional.empty()
                : Optional.of(new VolatilityProfile(prices.isin(), LocalDate.ofEpochDay(prices.day(prices.size() - 1)), spans));
    }

    /** The fluctuation over the shortest span as it stood on each day of the last twelve months, the oldest first. */
    public static List<VolatilityPoint> course(PriceHistory prices) {
        double[] changes = changes(prices);
        int sessions = SPANS[0];
        List<VolatilityPoint> course = new ArrayList<>();
        for (int end = Math.max(sessions, changes.length - COMPARED + 1); end <= changes.length; end++) {
            course.add(new VolatilityPoint(LocalDate.ofEpochDay(prices.day(end)), yearly(changes, end - sessions, sessions)));
        }
        return course;
    }

    /** The daily changes as logarithms, the oldest first. */
    static double[] changes(PriceHistory prices) {
        double[] changes = new double[Math.max(0, prices.size() - 1)];
        for (int i = 0; i < changes.length; i++) changes[i] = Math.log(prices.close(i + 1) / prices.close(i));
        return changes;
    }

    /** @param past the newest first */
    private static Span span(int sessions, double[] past) {
        double recent = past[0];
        double calmer = Arrays.stream(past).filter(value -> value < recent).count();
        double[] sorted = past.clone();
        Arrays.sort(sorted);
        return new Span(sessions, recent, quantile(sorted, 0.1), quantile(sorted, 0.5), quantile(sorted, 0.9), calmer / past.length, past.length);
    }

    /** Standard deviation of so many changes, scaled to a year. */
    static double yearly(double[] changes, int from, int count) {
        double sum = 0;
        for (int i = from; i < from + count; i++) sum += changes[i];
        double mean = sum / count, squares = 0;
        for (int i = from; i < from + count; i++) squares += (changes[i] - mean) * (changes[i] - mean);
        return Math.sqrt(squares / (count - 1) * VolatilityProfile.YEAR);
    }

    /** The value below which a share {@code part} of the sorted values lies, interpolated between two of them. */
    private static double quantile(double[] sorted, double part) {
        double position = part * (sorted.length - 1);
        int below = (int) position;
        return below + 1 >= sorted.length ? sorted[below] : sorted[below] + (position - below) * (sorted[below + 1] - sorted[below]);
    }
}
