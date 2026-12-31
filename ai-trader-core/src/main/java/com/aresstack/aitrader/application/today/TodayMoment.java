package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * The moment the page is read at, with what every card asks about it. Days and times of day are German ones.
 *
 * @param lines so many lines a card has room for, at least {@link #FEW}
 */
public record TodayMoment(Instant now, DayPhase phase, int lines) {
    public static final ZoneId ZONE = VenueCalendars.BERLIN;
    /** What a card shows on a page of usual size. */
    public static final int FEW = 5;
    /** More than that nobody takes in at a glance, however large the window is. */
    public static final int MANY = 16;

    public TodayMoment {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(phase, "phase");
        lines = Math.max(FEW, Math.min(MANY, lines));
    }

    public TodayMoment(Instant now, DayPhase phase) {
        this(now, phase, FEW);
    }

    /** The same moment for a page with room for so many lines on each card. */
    public TodayMoment room(int lines) {
        return new TodayMoment(now, phase, lines);
    }

    public static TodayMoment at(Instant now) {
        return new TodayMoment(now, DayPhase.at(now));
    }

    public LocalDate today() {
        return now.atZone(ZONE).toLocalDate();
    }

    public boolean weekend() {
        return phase == DayPhase.WEEKEND;
    }

    /** The last day on or before today on which Xetra or New York traded. */
    public LocalDate lastTradingDay() {
        LocalDate day = today();
        while (!trades(day)) day = day.minusDays(1);
        return day;
    }

    /** The last day before {@code day} on which Xetra or New York traded. */
    public static LocalDate previousTradingDay(LocalDate day) {
        LocalDate previous = day.minusDays(1);
        while (!trades(previous)) previous = previous.minusDays(1);
        return previous;
    }

    /** The first day after {@code day} on which Xetra or New York trades. */
    public static LocalDate nextTradingDay(LocalDate day) {
        LocalDate next = day.plusDays(1);
        while (!trades(next)) next = next.plusDays(1);
        return next;
    }

    private static boolean trades(LocalDate day) {
        return xetra().tradingDay(day) || newYork().tradingDay(day);
    }

    public static TradingCalendar xetra() {
        return VenueCalendars.of("ETR");
    }

    public static TradingCalendar newYork() {
        return VenueCalendars.newYork();
    }
}
