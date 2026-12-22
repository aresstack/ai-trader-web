package com.aresstack.aitrader.domain.trading.data;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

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
}
