package com.aresstack.aitrader.application.events;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * When the next report of a company is due although nobody names its day. Companies report in the same weeks every year,
 * so whatever followed the counterpart of the last report a year ago names the next one. Checked against what 100
 * American companies published in five years: 98 of 100 such estimates are at most ten days off, 75 at most three.
 */
public final class ReportRhythm {
    /** An estimate is seldom further off than this, whichever way. */
    public static final int AROUND_DAYS = 10;
    /** A year later on the same weekday. */
    private static final int YEAR = 364;
    /** The last report and one of a year ago are counterparts when their places in the year are this close. */
    private static final int COUNTERPART_DAYS = 10;
    /** Two sources name the days of one report this close together. */
    private static final int SAME_REPORT_DAYS = 3;
    /** Figures that came so shortly before others were a foretaste: the deliveries of a car maker, the outlook of a drug maker in January. */
    private static final int FORETASTE_DAYS = 45;
    /** Nobody lets more time pass between two quarters; then a report is missing in what is known. */
    private static final int QUARTER_DAYS = 140;
    /** A report may still come this long after its estimated day. After that the estimate was wrong. */
    private static final int LATE_DAYS = 14;

    /**
     * @param day    the day to reckon with; never one that has passed, for a late report can come any day
     * @param first  the day the rhythm names; before {@code day} only when the report is late
     * @param before the day of the report a year earlier
     */
    public record Expected(LocalDate day, LocalDate first, LocalDate before) {
    }

    private ReportRhythm() {
    }

    /**
     * The next report after the last one known. Empty when much less than a year is known of the company, when it reports
     * in no such rhythm and when the estimated day has passed for good.
     *
     * @param reports days on which the company published results, in any order
     */
    public static Optional<Expected> next(Collection<LocalDate> reports, LocalDate today) {
        List<LocalDate> known = reports.stream().filter(day -> !day.isAfter(today)).distinct().sorted().toList();
        if (known.size() < 3) return Optional.empty();
        LocalDate last = known.getLast(), yearAgo = last.minusDays(YEAR);
        Optional<LocalDate> counterpart = known.stream().filter(day -> days(day, yearAgo) <= COUNTERPART_DAYS).min(Comparator.comparingLong(day -> days(day, yearAgo)));
        // What is known of a young company may begin right after the counterpart.
        if (counterpart.isEmpty() && known.getFirst().isBefore(yearAgo)) return Optional.empty();
        LocalDate from = counterpart.orElse(yearAgo);
        List<LocalDate> later = known.stream().filter(day -> day.isAfter(from.plusDays(SAME_REPORT_DAYS))).toList();
        int next = 0;
        while (next + 1 < later.size() && days(later.get(next), later.get(next + 1)) < FORETASTE_DAYS) next++;
        LocalDate before = later.get(next);
        if (!before.isBefore(last) || days(from, before) > QUARTER_DAYS || counterpart.isEmpty() && days(from, before) < FORETASTE_DAYS) return Optional.empty();
        LocalDate first = weekday(before.plusDays(YEAR));
        if (first.isBefore(today) && days(first, today) > LATE_DAYS) return Optional.empty();
        return Optional.of(new Expected(first.isBefore(today) ? weekday(today) : first, first, before));
    }

    /** Nobody reports on a weekend. */
    private static LocalDate weekday(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY -> day.plusDays(2);
            case SUNDAY -> day.plusDays(1);
            default -> day;
        };
    }

    private static long days(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other));
    }
}
