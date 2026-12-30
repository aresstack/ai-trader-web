package com.aresstack.aitrader.application.ideas;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketDaysTest {
    private static final LocalDate TUESDAY = LocalDate.of(2026, 3, 10);

    @Test void aDayIsFinishedHalfAnHourAfterTheBellOfItsOwnMarket() {
        assertFalse(MarketDays.finished("de", TUESDAY, Instant.parse("2026-03-10T16:45:00Z")));
        assertTrue(MarketDays.finished("de", TUESDAY, Instant.parse("2026-03-10T17:00:00Z")));
        // New York closes at 16:00 local time, which is 20:00 UTC in summer time.
        assertFalse(MarketDays.finished("us", TUESDAY, Instant.parse("2026-03-10T20:20:00Z")));
        assertTrue(MarketDays.finished("us", TUESDAY, Instant.parse("2026-03-10T20:30:00Z")));
    }

    @Test void holidaysAreNoTradingDays() {
        // Thanksgiving on Thursday, 26 November 2026; Xetra trades on that day.
        LocalDate wednesday = LocalDate.of(2026, 11, 25);
        assertEquals(LocalDate.of(2026, 11, 27), MarketDays.plus("us", wednesday, 1));
        assertEquals(LocalDate.of(2026, 11, 26), MarketDays.plus("de", wednesday, 1));
        assertEquals(1, MarketDays.between("us", wednesday, LocalDate.of(2026, 11, 28)));
    }

    @Test void aDayLiesAheadUntilItsOpening() {
        assertTrue(MarketDays.ahead("us", TUESDAY, Instant.parse("2026-03-10T13:29:00Z")));
        assertFalse(MarketDays.ahead("us", TUESDAY, Instant.parse("2026-03-10T13:30:00Z")));
    }
}
