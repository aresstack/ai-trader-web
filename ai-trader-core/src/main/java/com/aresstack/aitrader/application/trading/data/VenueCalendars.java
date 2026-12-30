package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Trading calendars of the venues the broker access offers. Only what is certain is built in:
 * German venues trade Monday to Friday in the Berlin time zone. Session times, exchange
 * holidays and shortened days are known rules for Xetra, Frankfurt and the New York exchanges;
 * for every other venue the calendar says that its holidays are not known, and strategies must
 * treat a missing candle there as "no data", not as a closed market.
 *
 * <p>Checked on 2026-12-30 against the published calendars: Deutsche Börse ("Trading hours and
 * trading calendar") and NYSE ("2026, 2027 and 2028 Holiday and Early Closings Calendar").
 */
public final class VenueCalendars {
    public static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final TradingCalendar XETRA = TradingCalendar.yearly(BERLIN, LocalTime.of(9, 0), LocalTime.of(17, 30),
            VenueCalendars::germanHolidays, VenueCalendars::germanShortDays);
    private static final TradingCalendar FRANKFURT = TradingCalendar.yearly(BERLIN, LocalTime.of(8, 0), LocalTime.of(22, 0),
            VenueCalendars::germanHolidays, VenueCalendars::germanShortDays);
    private static final TradingCalendar NEW_YORK = TradingCalendar.yearly(ZoneId.of("America/New_York"), LocalTime.of(9, 30),
            LocalTime.of(16, 0), VenueCalendars::newYorkHolidays, VenueCalendars::newYorkShortDays);

    private VenueCalendars() {
    }

    /** The calendar of a venue by the broker's exchange id; unknown ids get the generic weekday calendar. */
    public static TradingCalendar of(String exchangeId) {
        String id = exchangeId == null ? "" : exchangeId.strip().toUpperCase(Locale.ROOT);
        return switch (id) {
            case "XTR", "ETR", "XETR" -> XETRA;
            case "FRA", "XFRA" -> FRANKFURT;
            default -> TradingCalendar.weekdays(BERLIN, LocalTime.of(8, 0), LocalTime.of(22, 0), null);
        };
    }

    /** The regular session of NYSE and Nasdaq, which share their holidays and early closes. */
    public static TradingCalendar newYork() {
        return NEW_YORK;
    }

    /** Days without trading at the Frankfurt Stock Exchange and on Xetra. */
    static Map<LocalDate, String> germanHolidays(int year) {
        LocalDate easter = easterSunday(year);
        Map<LocalDate, String> days = new LinkedHashMap<>();
        days.put(LocalDate.of(year, 1, 1), "Neujahr");
        days.put(easter.minusDays(2), "Karfreitag");
        days.put(easter.plusDays(1), "Ostermontag");
        days.put(LocalDate.of(year, 5, 1), "Tag der Arbeit");
        days.put(LocalDate.of(year, 12, 24), "Heiligabend");
        days.put(LocalDate.of(year, 12, 25), "Weihnachten");
        days.put(LocalDate.of(year, 12, 26), "Weihnachten");
        days.put(LocalDate.of(year, 12, 31), "Silvester");
        return days;
    }

    /** The last trading day of the year ends at 14:00: 30 December, or the Friday before when that is a weekend. */
    static Map<LocalDate, LocalTime> germanShortDays(int year) {
        LocalDate last = LocalDate.of(year, 12, 30);
        while (weekend(last)) last = last.minusDays(1);
        return Map.of(last, LocalTime.of(14, 0));
    }

    /**
     * NYSE and Nasdaq: fixed days move to Friday or Monday when they fall on a weekend, except New
     * Year on a Saturday, which the exchange does not make up.
     */
    public static Map<LocalDate, String> newYorkHolidays(int year) {
        Map<LocalDate, String> days = new LinkedHashMap<>();
        LocalDate newYear = LocalDate.of(year, 1, 1);
        if (newYear.getDayOfWeek() != DayOfWeek.SATURDAY) days.put(observed(newYear), "Neujahr");
        days.put(nth(year, Month.JANUARY, DayOfWeek.MONDAY, 3), "Martin-Luther-King-Tag");
        days.put(nth(year, Month.FEBRUARY, DayOfWeek.MONDAY, 3), "Presidents’ Day");
        days.put(easterSunday(year).minusDays(2), "Karfreitag");
        days.put(LocalDate.of(year, 5, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)), "Memorial Day");
        if (year >= 2022) days.put(observed(LocalDate.of(year, 6, 19)), "Juneteenth");
        days.put(observed(LocalDate.of(year, 7, 4)), "Unabhängigkeitstag");
        days.put(nth(year, Month.SEPTEMBER, DayOfWeek.MONDAY, 1), "Labor Day");
        days.put(thanksgiving(year), "Thanksgiving");
        days.put(observed(LocalDate.of(year, 12, 25)), "Weihnachten");
        return days;
    }

    /**
     * NYSE and Nasdaq close at 13:00 on the day after Thanksgiving, on Christmas Eve and on the day
     * before Independence Day, the latter two only when they are trading days right before the holiday.
     */
    static Map<LocalDate, LocalTime> newYorkShortDays(int year) {
        LocalTime early = LocalTime.of(13, 0);
        Map<LocalDate, LocalTime> days = new LinkedHashMap<>();
        days.put(thanksgiving(year).plusDays(1), early);
        LocalDate christmas = LocalDate.of(year, 12, 25);
        if (!weekend(christmas) && !weekend(christmas.minusDays(1))) days.put(christmas.minusDays(1), early);
        LocalDate independence = LocalDate.of(year, 7, 4);
        if (!weekend(independence) && !weekend(independence.minusDays(1))) days.put(independence.minusDays(1), early);
        return days;
    }

    private static LocalDate thanksgiving(int year) {
        return nth(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4);
    }

    private static LocalDate nth(int year, Month month, DayOfWeek weekday, int ordinal) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(ordinal, weekday));
    }

    private static LocalDate observed(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY -> day.minusDays(1);
            case SUNDAY -> day.plusDays(1);
            default -> day;
        };
    }

    private static boolean weekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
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
