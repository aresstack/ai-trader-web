package com.aresstack.aitrader.domain.trading.data;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;

/**
 * Trading days and session times of one venue. Strategies count holding periods in trading days
 * and discard intraday observations at the session end through this, never through wall-clock days.
 */
public interface TradingCalendar {
    ZoneId zone();

    boolean tradingDay(LocalDate day);

    LocalTime sessionOpen(LocalDate day);

    LocalTime sessionClose(LocalDate day);

    /** Whether the holidays of the venue are known; without them only weekends are excluded. */
    boolean holidaysKnown();

    /** The name of the holiday that keeps the venue closed on that day, if there is one and it is known. */
    default Optional<String> holiday(LocalDate day) {
        return Optional.empty();
    }

    /** Whether the venue closes earlier than usual on that trading day; {@link #sessionClose} then gives the early time. */
    default boolean shortDay(LocalDate day) {
        return false;
    }

    default LocalDate dayOf(Instant instant) {
        return instant.atZone(zone()).toLocalDate();
    }

    default boolean inSession(Instant instant) {
        ZonedDateTime local = instant.atZone(zone());
        LocalDate day = local.toLocalDate();
        if (!tradingDay(day)) return false;
        LocalTime time = local.toLocalTime();
        return !time.isBefore(sessionOpen(day)) && time.isBefore(sessionClose(day));
    }

    default Instant sessionEnd(LocalDate day) {
        return day.atTime(sessionClose(day)).atZone(zone()).toInstant();
    }

    /** The trading day {@code count} trading days after {@code day}; {@code count} 0 returns the next trading day on or after it. */
    default LocalDate plusTradingDays(LocalDate day, int count) {
        LocalDate current = day;
        while (!tradingDay(current)) current = current.plusDays(1);
        for (int i = 0; i < count; i++) {
            do current = current.plusDays(1); while (!tradingDay(current));
        }
        return current;
    }

    /** Trading days after {@code from} up to and including {@code to}; 0 when {@code to} is not after {@code from}. */
    default int tradingDaysBetween(LocalDate from, LocalDate to) {
        int count = 0;
        for (LocalDate day = from.plusDays(1); !day.isAfter(to); day = day.plusDays(1)) {
            if (tradingDay(day)) count++;
        }
        return count;
    }

    /** Monday to Friday with fixed session times and the given holidays; without holidays {@link #holidaysKnown()} is false. */
    static TradingCalendar weekdays(ZoneId zone, LocalTime open, LocalTime close, Set<LocalDate> holidays) {
        Set<LocalDate> closed = holidays == null ? Set.of() : Set.copyOf(holidays);
        return new TradingCalendar() {
            @Override public ZoneId zone() { return zone; }
            @Override public boolean tradingDay(LocalDate day) {
                return day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY && !closed.contains(day);
            }
            @Override public LocalTime sessionOpen(LocalDate day) { return open; }
            @Override public LocalTime sessionClose(LocalDate day) { return close; }
            @Override public boolean holidaysKnown() { return !closed.isEmpty(); }
        };
    }

    /**
     * Monday to Friday, with holidays and shortened days that follow rules. The rules are asked for
     * the year of the day in question, so the calendar is right for any year, not only around today.
     *
     * @param holidays  the closed days of a year with their names
     * @param shortDays the days of a year with an earlier close and that closing time
     */
    static TradingCalendar yearly(ZoneId zone, LocalTime open, LocalTime close, IntFunction<Map<LocalDate, String>> holidays,
                                  IntFunction<Map<LocalDate, LocalTime>> shortDays) {
        Map<Integer, Map<LocalDate, String>> closed = new ConcurrentHashMap<>();
        Map<Integer, Map<LocalDate, LocalTime>> early = new ConcurrentHashMap<>();
        return new TradingCalendar() {
            @Override public ZoneId zone() { return zone; }
            @Override public boolean tradingDay(LocalDate day) {
                return day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY && holiday(day).isEmpty();
            }
            @Override public LocalTime sessionOpen(LocalDate day) { return open; }
            @Override public LocalTime sessionClose(LocalDate day) { return earlyClose(day).orElse(close); }
            @Override public boolean holidaysKnown() { return true; }
            @Override public Optional<String> holiday(LocalDate day) {
                return Optional.ofNullable(closed.computeIfAbsent(day.getYear(), holidays::apply).get(day));
            }
            @Override public boolean shortDay(LocalDate day) { return tradingDay(day) && earlyClose(day).isPresent(); }
            private Optional<LocalTime> earlyClose(LocalDate day) {
                return Optional.ofNullable(early.computeIfAbsent(day.getYear(), shortDays::apply).get(day));
            }
        };
    }
}
