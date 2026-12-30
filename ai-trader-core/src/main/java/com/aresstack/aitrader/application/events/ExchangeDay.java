package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What is different about trading on a day, for the head of that day: a closed exchange or an early close, in German
 * time. An ordinary day and a weekend have nothing to say.
 *
 * @param text   e.g. "New York geschlossen", "Frankfurt bis 14:00 Uhr"; empty on an ordinary day
 * @param reason name of the holiday; empty when there is none
 * @param closed neither exchange trades
 */
public record ExchangeDay(LocalDate day, String text, String reason, boolean closed) {
    public static ExchangeDay of(LocalDate day, TradingCalendar newYork, TradingCalendar frankfurt) {
        if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) return new ExchangeDay(day, "", "", true);
        boolean american = newYork.tradingDay(day), german = frankfurt.tradingDay(day);
        String reason = !american ? newYork.holiday(day).orElse("") : !german ? frankfurt.holiday(day).orElse("") : "";
        if (!american && !german) return new ExchangeDay(day, "Börsen geschlossen", reason, true);
        List<String> parts = new ArrayList<>();
        if (!american) parts.add("New York geschlossen");
        else if (newYork.shortDay(day)) parts.add("New York bis " + close(day, newYork) + " Uhr");
        if (!german) parts.add("Frankfurt geschlossen");
        else if (frankfurt.shortDay(day)) parts.add("Frankfurt bis " + close(day, frankfurt) + " Uhr");
        return new ExchangeDay(day, String.join(", ", parts), reason, false);
    }

    private static String close(LocalDate day, TradingCalendar calendar) {
        LocalTime close = ZonedDateTime.of(day, calendar.sessionClose(day), calendar.zone()).withZoneSameInstant(GermanMoment.ZONE).toLocalTime();
        return GermanMoment.clock(close);
    }
}
