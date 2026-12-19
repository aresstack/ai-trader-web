package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class NewsPeriodTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test void periodsStartAtLocalMidnight() {
        Instant now = ZonedDateTime.of(2026, 12, 19, 0, 30, 0, 0, BERLIN).toInstant();
        assertEquals(ZonedDateTime.of(2026, 12, 19, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.TODAY.start(now, BERLIN).orElseThrow(), "UTC is still the previous day");
        assertEquals(ZonedDateTime.of(2026, 12, 18, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.SINCE_YESTERDAY.start(now, BERLIN).orElseThrow());
        assertEquals(ZonedDateTime.of(2026, 12, 17, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.THREE_DAYS.start(now, BERLIN).orElseThrow());
        assertEquals(ZonedDateTime.of(2026, 12, 13, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.ONE_WEEK.start(now, BERLIN).orElseThrow());
        assertEquals(ZonedDateTime.of(2026, 11, 19, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.ONE_MONTH.start(now, BERLIN).orElseThrow());
        assertTrue(NewsPeriod.ALL.start(now, BERLIN).isEmpty());
    }

    @Test void respectsDaylightSavingChange() {
        Instant now = ZonedDateTime.of(2026, 3, 30, 12, 0, 0, 0, BERLIN).toInstant();
        assertEquals(ZonedDateTime.of(2026, 3, 29, 0, 0, 0, 0, BERLIN).toInstant(),
                NewsPeriod.SINCE_YESTERDAY.start(now, BERLIN).orElseThrow());
    }
}
