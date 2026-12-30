package com.aresstack.aitrader.application.depot;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * How a depot did over the days, next to an index. Only what the prices made counts: the days are chained by their own gain,
 * so that money paid in or a purchase does not look like success.
 */
public final class DepotCourse {
    /**
     * One day of a depot.
     *
     * @param value  of its holdings at the end of the day, or as it stands now
     * @param gained what this day brought; null when it is not known
     * @param held   tells whether the same pieces were held as on another day
     */
    public record Day(LocalDate day, double value, Double gained, String held) {
        public Day {
            held = held == null ? "" : held;
        }
    }

    /** Both in percent since the first day; the index may be missing. */
    public record Point(LocalDate day, double depot, Double index) {
    }

    private DepotCourse() {
    }

    /** @param before the last trading day before a day */
    public static List<Point> of(List<Day> days, NavigableMap<LocalDate, Double> index, java.util.function.UnaryOperator<LocalDate> before) {
        List<Point> points = new ArrayList<>();
        double worth = 1;
        Day last = null;
        Double start = null;
        for (Day day : days) {
            if (last != null) worth *= 1 + change(last, day, before).orElse(0);
            Double level = Optional.ofNullable(index.floorEntry(day.day())).map(java.util.Map.Entry::getValue).orElse(null);
            if (start == null) start = level;
            points.add(new Point(day.day(), (worth - 1) * 100, level == null || start == 0 ? null : (level / start - 1) * 100));
            last = day;
        }
        return points;
    }

    /** The course of an account that knows its whole value, cash included, and to which no money is added. */
    public static List<Point> ofTotal(List<Day> days, double begin, NavigableMap<LocalDate, Double> index) {
        List<Point> points = new ArrayList<>();
        Double start = null;
        for (Day day : days) {
            Double level = Optional.ofNullable(index.floorEntry(day.day())).map(java.util.Map.Entry::getValue).orElse(null);
            if (start == null) start = level;
            points.add(new Point(day.day(), begin <= 0 ? 0 : (day.value() / begin - 1) * 100, level == null || start == 0 ? null : (level / start - 1) * 100));
        }
        return points;
    }

    private static OptionalDouble change(Day last, Day day, java.util.function.UnaryOperator<LocalDate> before) {
        // The program was not running every day: with the same pieces the two values tell what happened meanwhile.
        boolean gap = before.apply(day.day()).isAfter(last.day());
        if (gap && !day.held().isEmpty() && day.held().equals(last.held()) && last.value() > 0) return OptionalDouble.of(day.value() / last.value() - 1);
        if (day.gained() == null || day.value() - day.gained() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of(day.gained() / (day.value() - day.gained()));
    }

    /** The days with another one added or, for the same day, replaced. */
    public static List<Day> with(List<Day> days, Day newest) {
        List<Day> all = new ArrayList<>(days);
        all.removeIf(day -> !day.day().isBefore(newest.day()));
        all.add(newest);
        return all;
    }
}
