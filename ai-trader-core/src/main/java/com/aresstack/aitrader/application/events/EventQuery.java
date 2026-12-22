package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Which part of the calendar to show.
 *
 * @param from     first day, inclusive, in each event's market zone
 * @param to       last day, inclusive
 * @param kinds    kinds to show; empty means all
 * @param subjects symbols or ISINs to restrict to; null means the whole market, an empty set matches nothing
 * @param industry industry label to restrict to; empty means all
 */
public record EventQuery(LocalDate from, LocalDate to, Set<EventKind> kinds, Set<String> subjects, String industry) {
    public EventQuery {
        java.util.Objects.requireNonNull(from, "from");
        java.util.Objects.requireNonNull(to, "to");
        if (to.isBefore(from)) throw new IllegalArgumentException("to before from");
        kinds = kinds == null || kinds.isEmpty() ? EnumSet.allOf(EventKind.class) : EnumSet.copyOf(kinds);
        subjects = subjects == null ? null : subjects.stream().filter(text -> text != null && !text.isBlank())
                .map(text -> text.strip().toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        industry = industry == null ? "" : industry.strip();
    }

    public static EventQuery between(LocalDate from, LocalDate to) {
        return new EventQuery(from, to, null, null, "");
    }

    public static EventQuery day(LocalDate day) {
        return between(day, day);
    }

    /** Monday to Sunday of the week after the given day. */
    public static EventQuery weekAfter(LocalDate today) {
        LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
        return between(monday, monday.plusDays(6));
    }

    public EventQuery ofKinds(Set<EventKind> newKinds) {
        return new EventQuery(from, to, newKinds, subjects, industry);
    }

    public EventQuery forSubjects(Set<String> newSubjects) {
        return new EventQuery(from, to, kinds, newSubjects, industry);
    }

    public EventQuery inIndustry(String newIndustry) {
        return new EventQuery(from, to, kinds, subjects, newIndustry);
    }
}
