package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VenueCalendarsTest {
    @ParameterizedTest
    @CsvSource({"2024,2024-03-31", "2025,2025-04-20", "2026,2026-04-05", "2027,2027-03-28"})
    void easterSunday(int year, LocalDate expected) {
        assertEquals(expected, VenueCalendars.easterSunday(year));
    }

    @Test
    void xetraKnowsItsHolidaysAndSession() {
        TradingCalendar xetra = VenueCalendars.of("ETR");
        assertTrue(xetra.holidaysKnown());
        assertFalse(xetra.tradingDay(LocalDate.of(2026, 4, 3)), "Good Friday");
        assertFalse(xetra.tradingDay(LocalDate.of(2026, 4, 6)), "Easter Monday");
        assertFalse(xetra.tradingDay(LocalDate.of(2026, 12, 24)));
        assertTrue(xetra.tradingDay(LocalDate.of(2026, 4, 2)));
        assertTrue(xetra.inSession(Instant.parse("2026-03-02T09:30:00Z")));
        assertFalse(xetra.inSession(Instant.parse("2026-03-02T16:30:00Z")), "17:30 in Berlin is after the close");
        assertEquals(LocalDate.of(2026, 4, 7), xetra.plusTradingDays(LocalDate.of(2026, 4, 2), 1));
        assertEquals(Optional.of("Heiligabend"), xetra.holiday(LocalDate.of(2026, 12, 24)));
        assertEquals(Optional.empty(), xetra.holiday(LocalDate.of(2026, 12, 23)));
        assertFalse(xetra.tradingDay(LocalDate.of(1999, 12, 24)), "the rules hold for every year, not only around today");
    }

    @Test
    void theLastTradingDayOfTheYearIsShortInFrankfurt() {
        TradingCalendar xetra = VenueCalendars.of("ETR");
        LocalDate last = LocalDate.of(2026, 12, 30);
        assertTrue(xetra.shortDay(last));
        assertEquals(LocalTime.of(14, 0), xetra.sessionClose(last));
        assertEquals(LocalTime.of(17, 30), xetra.sessionClose(LocalDate.of(2026, 12, 29)));
        assertFalse(xetra.inSession(Instant.parse("2026-12-30T13:00:00Z")), "14:00 in Berlin is the close of that day");
        // 30 December 2028 is a Saturday: the Friday before is the last trading day.
        assertTrue(xetra.shortDay(LocalDate.of(2028, 12, 29)));
        assertEquals(LocalTime.of(14, 0), VenueCalendars.of("FRA").sessionClose(last));
    }

    /** The holidays and early closes NYSE published for these years. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "2026; 01-01 01-19 02-16 04-03 05-25 06-19 07-03 09-07 11-26 12-25; 11-27 12-24",
            "2027; 01-01 01-18 02-15 03-26 05-31 06-18 07-05 09-06 11-25 12-24; 11-26",
            "2028; 01-17 02-21 04-14 05-29 06-19 07-04 09-04 11-23 12-25; 07-03 11-24"})
    void newYorkFollowsThePublishedCalendar(int year, String closed, String early) {
        TradingCalendar newYork = VenueCalendars.newYork();
        Set<LocalDate> holidays = days(year, closed);
        Set<LocalDate> shortDays = days(year, early);
        for (LocalDate day = LocalDate.of(year, 1, 1); day.getYear() == year; day = day.plusDays(1)) {
            assertEquals(holidays.contains(day), newYork.holiday(day).isPresent(), "holiday " + day);
            assertEquals(shortDays.contains(day), newYork.shortDay(day), "short day " + day);
            assertEquals(shortDays.contains(day) ? LocalTime.of(13, 0) : LocalTime.of(16, 0), newYork.sessionClose(day), "close " + day);
        }
    }

    @Test
    void newYearOnASaturdayIsNotMadeUpInNewYork() {
        assertTrue(VenueCalendars.newYork().tradingDay(LocalDate.of(2021, 12, 31)));
        assertEquals(Optional.of("Thanksgiving"), VenueCalendars.newYork().holiday(LocalDate.of(2026, 11, 26)));
    }

    private static Set<LocalDate> days(int year, String monthDays) {
        return Arrays.stream(monthDays.strip().split(" +")).map(day -> LocalDate.parse(year + "-" + day)).collect(Collectors.toSet());
    }

    @Test
    void otherVenuesAdmitThatTheirHolidaysAreUnknown() {
        TradingCalendar other = VenueCalendars.of("STU");
        assertFalse(other.holidaysKnown());
        assertTrue(other.tradingDay(LocalDate.of(2026, 4, 3)));
        assertFalse(other.tradingDay(LocalDate.of(2026, 4, 4)), "Saturday");
        assertFalse(VenueCalendars.of(null).holidaysKnown());
    }
}
