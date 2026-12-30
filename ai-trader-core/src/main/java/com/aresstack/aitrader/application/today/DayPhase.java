package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;

/** The part of the day that decides what is worth reading first on the page "Heute". */
public enum DayPhase {
    /** Before the first exchange opens: dates of the day and what happened over night. */
    MORNING,
    /** Xetra trades: movements and the depot. */
    TRADING,
    /** Xetra has closed: the American exchanges, reports after their close, tomorrow. */
    EVENING,
    /** Neither Xetra nor New York trades that day, at a weekend or on a shared holiday: the past week and the next one. */
    WEEKEND;

    /** The phase at a moment, by the German calendar day. A day on which only New York trades has no trading phase of Xetra. */
    public static DayPhase at(Instant now) {
        TradingCalendar xetra = VenueCalendars.of("ETR");
        TradingCalendar newYork = VenueCalendars.newYork();
        LocalDate day = now.atZone(VenueCalendars.BERLIN).toLocalDate();
        boolean here = xetra.tradingDay(day);
        boolean there = newYork.tradingDay(day);
        if (!here && !there) return WEEKEND;
        TradingCalendar first = here ? xetra : newYork;
        if (now.isBefore(day.atTime(first.sessionOpen(day)).atZone(first.zone()).toInstant())) return MORNING;
        return here && now.isBefore(xetra.sessionEnd(day)) ? TRADING : EVENING;
    }
}
