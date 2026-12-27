package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Trading calendars of the venues the broker access offers. Only what is certain is built in:
 * German venues trade Monday to Friday in the Berlin time zone. Session times and exchange
 * holidays are known rules for Xetra and Frankfurt; for every other venue the calendar says
 * that its holidays are not known, and strategies must treat a missing candle there as "no
 * data", not as a closed market.
 */
public final class VenueCalendars {
    public static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private VenueCalendars() {
    }

    /** The calendar of a venue by the broker's exchange id; unknown ids get the generic weekday calendar. */
    public static TradingCalendar of(String exchangeId) {
        String id = exchangeId == null ? "" : exchangeId.strip().toUpperCase(Locale.ROOT);
        return switch (id) {
            case "ETR", "XETR" -> TradingCalendar.weekdays(BERLIN, LocalTime.of(9, 0), LocalTime.of(17, 30), holidays());
            case "FRA", "XFRA" -> TradingCalendar.weekdays(BERLIN, LocalTime.of(8, 0), LocalTime.of(22, 0), holidays());
            default -> TradingCalendar.weekdays(BERLIN, LocalTime.of(8, 0), LocalTime.of(22, 0), null);
        };
    }

    /**
     * Days without trading at the Frankfurt Stock Exchange for the years around today: New Year,
     * Good Friday, Easter Monday, 1 May, 24 to 26 and 31 December.
     */
    static Set<LocalDate> holidays() {
        Set<LocalDate> days = new HashSet<>();
        int current = LocalDate.now(BERLIN).getYear();
        for (int year = current - 12; year <= current + 3; year++) days.addAll(holidays(year));
        return days;
    }

    static Set<LocalDate> holidays(int year) {
        LocalDate easter = easterSunday(year);
        return Set.of(LocalDate.of(year, 1, 1), easter.minusDays(2), easter.plusDays(1), LocalDate.of(year, 5, 1),
                LocalDate.of(year, 12, 24), LocalDate.of(year, 12, 25), LocalDate.of(year, 12, 26), LocalDate.of(year, 12, 31));
    }

    /** Gregorian Easter Sunday (anonymous Gregorian algorithm). */
    public static LocalDate easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }
}
