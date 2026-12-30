package com.aresstack.aitrader.application.today;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DayPhaseTest {
    static Instant berlin(String time) {
        return LocalDateTime.parse(time).atZone(TodayMoment.ZONE).toInstant();
    }

    @Test
    void theDayGoesFromTheMorningThroughTheTradingToTheEvening() {
        assertEquals(DayPhase.MORNING, DayPhase.at(berlin("2026-03-04T06:30:00")));
        assertEquals(DayPhase.MORNING, DayPhase.at(berlin("2026-03-04T08:59:59")));
        assertEquals(DayPhase.TRADING, DayPhase.at(berlin("2026-03-04T09:00:00")));
        assertEquals(DayPhase.TRADING, DayPhase.at(berlin("2026-03-04T17:29:00")));
        assertEquals(DayPhase.EVENING, DayPhase.at(berlin("2026-03-04T17:30:00")));
        assertEquals(DayPhase.EVENING, DayPhase.at(berlin("2026-03-04T23:30:00")));
    }

    @Test
    void aDayOnWhichNobodyTradesIsPartOfTheWeekend() {
        assertEquals(DayPhase.WEEKEND, DayPhase.at(berlin("2026-03-07T11:00:00")));
        // Good Friday: Xetra and New York rest.
        assertEquals(DayPhase.WEEKEND, DayPhase.at(berlin("2026-04-03T11:00:00")));
    }

    @Test
    void onADayOfNewYorkAloneTheMorningLastsUntilItsOpening() {
        // Easter Monday: Xetra rests, New York trades.
        assertEquals(DayPhase.MORNING, DayPhase.at(berlin("2026-04-06T12:00:00")));
        assertEquals(DayPhase.EVENING, DayPhase.at(berlin("2026-04-06T16:00:00")));
    }

    @Test
    void theLastTradingDayIsTheOneBeforeTheWeekend() {
        TodayMoment sunday = TodayMoment.at(berlin("2026-03-08T11:00:00"));
        assertEquals("2026-03-06", sunday.lastTradingDay().toString());
        assertEquals("2026-03-09", TodayMoment.nextTradingDay(sunday.today()).toString());
    }
}
