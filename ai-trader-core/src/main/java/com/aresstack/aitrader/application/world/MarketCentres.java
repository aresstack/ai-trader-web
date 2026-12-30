package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.GeoPoint;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * The trading places the globe shows. Session times are the regular hours of the main exchange
 * in local time; half days and one-off closures are not modelled.
 *
 * <p>Exchange holidays are built in only where they follow fixed rules: Frankfurt, London, Paris,
 * Zurich and New York. For the other places {@link TradingCalendar#holidaysKnown()} is false and
 * only weekends count as closed, which the display says.
 */
public final class MarketCentres {
    private MarketCentres() {
    }

    public static List<MarketCentre> major() {
        LocalDate today = LocalDate.now();
        return List.of(
                centre("tokyo", "Tokio", "Japan Exchange", "JP", MarketRegion.ASIA_PACIFIC, 35.68, 139.77,
                        weekdays("Asia/Tokyo", 9, 0, 15, 30, null, today), LocalTime.of(11, 30), LocalTime.of(12, 30)),
                centre("seoul", "Seoul", "Korea Exchange", "KR", MarketRegion.ASIA_PACIFIC, 37.57, 126.98,
                        weekdays("Asia/Seoul", 9, 0, 15, 30, null, today), null, null),
                centre("shanghai", "Shanghai", "Shanghai Stock Exchange", "CN", MarketRegion.ASIA_PACIFIC, 31.23, 121.47,
                        weekdays("Asia/Shanghai", 9, 30, 15, 0, null, today), LocalTime.of(11, 30), LocalTime.of(13, 0)),
                centre("hongkong", "Hongkong", "HKEX", "HK", MarketRegion.ASIA_PACIFIC, 22.28, 114.16,
                        weekdays("Asia/Hong_Kong", 9, 30, 16, 0, null, today), LocalTime.of(12, 0), LocalTime.of(13, 0)),
                centre("singapore", "Singapur", "SGX", "SG", MarketRegion.ASIA_PACIFIC, 1.28, 103.85,
                        weekdays("Asia/Singapore", 9, 0, 17, 0, null, today), LocalTime.of(12, 0), LocalTime.of(13, 0)),
                centre("sydney", "Sydney", "ASX", "AU", MarketRegion.ASIA_PACIFIC, -33.87, 151.21,
                        weekdays("Australia/Sydney", 10, 0, 16, 0, null, today), null, null),
                centre("mumbai", "Mumbai", "NSE", "IN", MarketRegion.ASIA_PACIFIC, 18.93, 72.83,
                        weekdays("Asia/Kolkata", 9, 15, 15, 30, null, today), null, null),
                centre("frankfurt", "Frankfurt", "Xetra", "DE", MarketRegion.EUROPE_AFRICA, 50.11, 8.68,
                        VenueCalendars.of("ETR"), null, null),
                centre("london", "London", "London Stock Exchange", "GB", MarketRegion.EUROPE_AFRICA, 51.51, -0.09,
                        weekdays("Europe/London", 8, 0, 16, 30, MarketCentres::london, today), null, null),
                centre("paris", "Paris", "Euronext", "FR", MarketRegion.EUROPE_AFRICA, 48.87, 2.34,
                        weekdays("Europe/Paris", 9, 0, 17, 30, MarketCentres::euronext, today), null, null),
                centre("zurich", "Zürich", "SIX", "CH", MarketRegion.EUROPE_AFRICA, 47.37, 8.54,
                        weekdays("Europe/Zurich", 9, 0, 17, 30, MarketCentres::zurich, today), null, null),
                centre("johannesburg", "Johannesburg", "JSE", "ZA", MarketRegion.EUROPE_AFRICA, -26.20, 28.05,
                        weekdays("Africa/Johannesburg", 9, 0, 17, 0, null, today), null, null),
                centre("newyork", "New York", "NYSE · Nasdaq", "US", MarketRegion.AMERICAS, 40.71, -74.01,
                        weekdays("America/New_York", 9, 30, 16, 0, MarketCentres::newYork, today), null, null),
                centre("toronto", "Toronto", "TSX", "CA", MarketRegion.AMERICAS, 43.65, -79.38,
                        weekdays("America/Toronto", 9, 30, 16, 0, null, today), null, null),
                centre("saopaulo", "São Paulo", "B3", "BR", MarketRegion.AMERICAS, -23.55, -46.63,
                        weekdays("America/Sao_Paulo", 10, 0, 17, 0, null, today), null, null));
    }

    private static MarketCentre centre(String id, String city, String exchange, String country, MarketRegion region,
                                       double latitude, double longitude, TradingCalendar calendar,
                                       LocalTime breakStart, LocalTime breakEnd) {
        return new MarketCentre(id, city, exchange, country, region, new GeoPoint(latitude, longitude), calendar,
                breakStart, breakEnd);
    }

    /** Monday to Friday; with a holiday rule the years around today are closed on its days. */
    private static TradingCalendar weekdays(String zone, int openHour, int openMinute, int closeHour, int closeMinute,
                                            IntFunction<Set<LocalDate>> holidays, LocalDate today) {
        Set<LocalDate> closed = null;
        if (holidays != null) {
            closed = new HashSet<>();
            for (int year = today.getYear() - 1; year <= today.getYear() + 2; year++) closed.addAll(holidays.apply(year));
        }
        return TradingCalendar.weekdays(ZoneId.of(zone), LocalTime.of(openHour, openMinute),
                LocalTime.of(closeHour, closeMinute), closed);
    }

    /** NYSE: fixed days move to Friday or Monday when they fall on a weekend, except New Year on a Saturday. */
    public static Set<LocalDate> newYork(int year) {
        Set<LocalDate> days = new HashSet<>();
        LocalDate newYear = LocalDate.of(year, 1, 1);
        if (newYear.getDayOfWeek() != DayOfWeek.SATURDAY) days.add(observed(newYear));
        days.add(nth(year, 1, DayOfWeek.MONDAY, 3));
        days.add(nth(year, 2, DayOfWeek.MONDAY, 3));
        days.add(VenueCalendars.easterSunday(year).minusDays(2));
        days.add(last(year, 5, DayOfWeek.MONDAY));
        if (year >= 2022) days.add(observed(LocalDate.of(year, 6, 19)));
        days.add(observed(LocalDate.of(year, 7, 4)));
        days.add(nth(year, 9, DayOfWeek.MONDAY, 1));
        days.add(nth(year, 11, DayOfWeek.THURSDAY, 4));
        days.add(observed(LocalDate.of(year, 12, 25)));
        return days;
    }

    /** London: bank holidays; days on a weekend are made up on the next free weekdays. */
    static Set<LocalDate> london(int year) {
        LocalDate easter = VenueCalendars.easterSunday(year);
        Set<LocalDate> days = new HashSet<>();
        days.add(easter.minusDays(2));
        days.add(easter.plusDays(1));
        days.add(nth(year, 5, DayOfWeek.MONDAY, 1));
        days.add(last(year, 5, DayOfWeek.MONDAY));
        days.add(last(year, 8, DayOfWeek.MONDAY));
        substitute(days, LocalDate.of(year, 1, 1));
        substitute(days, LocalDate.of(year, 12, 25));
        substitute(days, LocalDate.of(year, 12, 26));
        return days;
    }

    static Set<LocalDate> euronext(int year) {
        LocalDate easter = VenueCalendars.easterSunday(year);
        return Set.of(LocalDate.of(year, 1, 1), easter.minusDays(2), easter.plusDays(1), LocalDate.of(year, 5, 1),
                LocalDate.of(year, 12, 25), LocalDate.of(year, 12, 26));
    }

    static Set<LocalDate> zurich(int year) {
        LocalDate easter = VenueCalendars.easterSunday(year);
        return Set.of(LocalDate.of(year, 1, 1), LocalDate.of(year, 1, 2), easter.minusDays(2), easter.plusDays(1),
                LocalDate.of(year, 5, 1), easter.plusDays(39), easter.plusDays(50), LocalDate.of(year, 8, 1),
                LocalDate.of(year, 12, 24), LocalDate.of(year, 12, 25), LocalDate.of(year, 12, 26), LocalDate.of(year, 12, 31));
    }

    private static LocalDate observed(LocalDate day) {
        return switch (day.getDayOfWeek()) {
            case SATURDAY -> day.minusDays(1);
            case SUNDAY -> day.plusDays(1);
            default -> day;
        };
    }

    /** Adds the day, or when it is a weekend or already taken the next free weekday. */
    private static void substitute(Set<LocalDate> days, LocalDate day) {
        LocalDate candidate = day;
        while (candidate.getDayOfWeek() == DayOfWeek.SATURDAY || candidate.getDayOfWeek() == DayOfWeek.SUNDAY
                || days.contains(candidate)) {
            candidate = candidate.plusDays(1);
        }
        days.add(candidate);
    }

    private static LocalDate nth(int year, int month, DayOfWeek weekday, int ordinal) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(ordinal, weekday));
    }

    private static LocalDate last(int year, int month, DayOfWeek weekday) {
        return LocalDate.of(year, month, 1).with(TemporalAdjusters.lastInMonth(weekday));
    }
}
