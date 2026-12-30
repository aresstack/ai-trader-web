package com.aresstack.aitrader.domain.statistics;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * How much the price of a security fluctuates, now and over the last twelve months. Every figure is the standard
 * deviation of the daily changes scaled to a year, as a fraction: 0.3 are 30 percent a year, the unit in which the
 * price of a warrant states what it counts on.
 *
 * @param asOf  the newest trading day in it
 * @param spans the same measure over spans of different length, the shortest first; never empty
 */
public record VolatilityProfile(String isin, LocalDate asOf, List<Span> spans) {
    /** Trading days of a year. */
    public static final int YEAR = 252;
    /** So many spans have to be known before anybody can speak of the last twelve months. */
    public static final int COMPARABLE = 120;
    private static final double DAYS_PER_SESSION = 365.0 / YEAR;

    /**
     * The fluctuation over spans of one length: the newest one, and those that ended on each trading day of the last
     * twelve months.
     *
     * @param sessions trading days of a span
     * @param recent   the newest span
     * @param calm     one span in ten was calmer
     * @param usual    the middle one
     * @param wild     one span in ten was wilder
     * @param rank     the share of all spans that were calmer than the newest one, 0 to 1
     * @param compared how many spans there were
     */
    public record Span(int sessions, double recent, double calm, double usual, double wild, double rank, int compared) {
        /** Whether nearly a year is known, so that {@link #usual} can be called usual. */
        public boolean comparable() {
            return compared >= COMPARABLE;
        }
    }

    public VolatilityProfile {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(asOf, "asOf");
        spans = spans.stream().sorted(Comparator.comparingInt(Span::sessions)).toList();
        if (spans.isEmpty()) throw new IllegalArgumentException("no span");
    }

    /** What the price did over the last weeks: the newest span of the shortest length. */
    public double recent() {
        return spans.get(0).recent();
    }

    /** The span whose length comes closest to a time that lies ahead; empty while the past is too short to compare with. */
    public Optional<Span> closest(int calendarDays) {
        double wanted = Math.max(1, calendarDays) / DAYS_PER_SESSION;
        return spans.stream().filter(Span::comparable)
                .min(Comparator.comparingDouble(span -> Math.abs(Math.log(span.sessions() / wanted))));
    }

    /**
     * Whether a price counts on more or less fluctuation than there was.
     *
     * @param implied      the yearly fluctuation the price of a product contains, as a fraction
     * @param calendarDays how long the product still runs
     * @return empty without a usable figure or with too short a past
     */
    public Optional<VolatilityComparison> compare(double implied, int calendarDays) {
        if (!(implied > 0) || Double.isInfinite(implied)) return Optional.empty();
        return closest(calendarDays).map(span -> VolatilityComparison.of(implied, span, recent()));
    }
}
