package com.aresstack.aitrader.application.tools;

import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * A day somebody says without a year, like "5.1.", and the year that goes with it. The running one is wrong around New
 * Year: on 30 December "5.1." is a few days ahead, on 5 January "30.12." a few days ago. 29 February only falls into
 * the years that have it.
 */
public record YearlessDay(MonthDay day) {
    private static final DateTimeFormatter GERMAN = DateTimeFormatter.ofPattern("d.M");
    /** From one leap year to the next, also across a turn of the century without one. */
    private static final int YEARS = 8;

    /**
     * Empty when the words are something else than a day and a month.
     *
     * @throws DateTimeParseException for a day that no year has, like "31.2."
     */
    public static Optional<YearlessDay> of(String words) {
        String text = words.strip();
        if (!text.matches("\\d\\d?\\.\\d\\d?\\.?")) return Optional.empty();
        return Optional.of(new YearlessDay(MonthDay.parse(text.endsWith(".") ? text.substring(0, text.length() - 1) : text, GERMAN)));
    }

    /** For what may lie behind as well as ahead: the closest one, and the one ahead when both are equally far. */
    public LocalDate nearest(LocalDate today) {
        LocalDate next = from(today);
        LocalDate last = until(today);
        return ChronoUnit.DAYS.between(today, next) <= ChronoUnit.DAYS.between(last, today) ? next : last;
    }

    /** For what is still to come, and for the end of a span: the first one from this day on. */
    public LocalDate from(LocalDate first) {
        return IntStream.rangeClosed(0, YEARS).map(years -> first.getYear() + years).filter(day::isValidYear).mapToObj(day::atYear)
                .filter(found -> !found.isBefore(first)).findFirst().orElseThrow();
    }

    /** For what has happened: the last one up to this day. */
    public LocalDate until(LocalDate last) {
        return IntStream.rangeClosed(0, YEARS).map(years -> last.getYear() - years).filter(day::isValidYear).mapToObj(day::atYear)
                .filter(found -> !found.isAfter(last)).findFirst().orElseThrow();
    }
}
