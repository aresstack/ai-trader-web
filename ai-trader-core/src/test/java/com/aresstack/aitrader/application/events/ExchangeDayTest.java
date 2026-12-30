package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the head of a day says about the exchanges. */
class ExchangeDayTest {
    private static final TradingCalendar NEW_YORK = VenueCalendars.newYork(), FRANKFURT = VenueCalendars.of("ETR");

    private static ExchangeDay day(int year, int month, int day) {
        return ExchangeDay.of(LocalDate.of(year, month, day), NEW_YORK, FRANKFURT);
    }

    @Test void saysWhoIsClosedAndWhoClosesEarlyInGermanTime() {
        assertEquals("", day(2026, 12, 29).text());
        assertTrue(day(2027, 1, 1).closed());
        assertEquals("Börsen geschlossen", day(2027, 1, 1).text());
        assertFalse(day(2027, 1, 1).reason().isEmpty());
        // Martin Luther King Day: New York rests, Frankfurt trades.
        assertEquals("New York geschlossen", day(2027, 1, 18).text());
        assertFalse(day(2027, 1, 18).closed());
        // Easter Monday the other way round.
        assertEquals("Frankfurt geschlossen", day(2027, 3, 29).text());
        // The day after Thanksgiving ends at 13:00 in New York.
        assertEquals("New York bis 19:00 Uhr", day(2026, 11, 27).text());
        assertEquals("", day(2027, 1, 2).text(), "a weekend needs no words");
    }
}
