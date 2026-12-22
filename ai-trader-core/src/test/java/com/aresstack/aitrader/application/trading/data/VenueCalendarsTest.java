package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;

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
