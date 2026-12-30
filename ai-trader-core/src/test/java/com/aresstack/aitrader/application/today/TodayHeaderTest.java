package com.aresstack.aitrader.application.today;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.aresstack.aitrader.application.today.DayPhaseTest.berlin;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TodayHeaderTest {
    private static List<String> at(String time) {
        return TodayHeader.of(TodayMoment.at(berlin(time)), "").sessions().stream().map(TodayHeader.Statement::text).toList();
    }

    @Test
    void theDayIsWrittenOut() {
        assertEquals("Mittwoch, 30. Dezember", TodayHeader.of(TodayMoment.at(berlin("2026-12-30T10:00:00")), "").date());
    }

    @Test
    void beforeTheOpeningTheTimeUntilThenIsTold() {
        assertEquals(List.of("Xetra öffnet in 35 Minuten.", "New York öffnet um 15:30 Uhr."), at("2026-03-04T08:25:00"));
        assertEquals(List.of("Xetra ist geöffnet bis 17:30 Uhr.", "New York öffnet in 2 Stunden."), at("2026-03-04T13:30:00"));
        assertEquals(List.of("Xetra ist geöffnet bis 17:30 Uhr.", "New York ist geöffnet bis 22:00 Uhr."), at("2026-03-04T16:00:00"));
    }

    @Test
    void inTheEveningNewYorkComesFirstAndThenTheNextMorning() {
        assertEquals(List.of("New York ist geöffnet bis 22:00 Uhr."), at("2026-03-04T19:00:00"));
        assertEquals(List.of("New York hat geschlossen.", "Xetra öffnet morgen um 9:00 Uhr."), at("2026-03-04T22:30:00"));
        assertEquals(List.of("New York hat geschlossen.", "Xetra öffnet am Montag um 9:00 Uhr."), at("2026-03-06T22:30:00"));
    }

    @Test
    void aHolidayInTheUnitedStatesIsSaid() {
        List<String> thanksgiving = at("2026-11-26T10:00:00");
        assertEquals("Xetra ist geöffnet bis 17:30 Uhr.", thanksgiving.get(0));
        assertTrue(thanksgiving.get(1).startsWith("Heute Feiertag in den USA ("), thanksgiving.get(1));
    }

    @Test
    void aShortDayInNewYorkIsSaidBeforeItSurprises() {
        assertEquals("New York öffnet in 2 Stunden, heute nur bis 19:00 Uhr.", at("2026-11-27T13:30:00").get(1));
        assertEquals("New York ist heute nur bis 19:00 Uhr geöffnet.", at("2026-11-27T16:00:00").get(1));
    }

    @Test
    void whileXetraRestsOnChristmasEveItIsClosedWithoutBeingAPublicHoliday() {
        List<String> eve = at("2026-12-24T10:00:00");
        assertTrue(eve.get(0).startsWith("Xetra bleibt heute geschlossen"), eve.get(0));
        assertTrue(eve.get(1).contains("heute nur bis 19:00 Uhr"), eve.get(1));
    }

    @Test
    void atTheWeekendTheNextOpeningCounts() {
        assertEquals(List.of("Die Börsen öffnen wieder am Montag."), at("2026-03-07T11:00:00"));
        List<String> goodFriday = at("2026-04-03T11:00:00");
        assertTrue(goodFriday.get(0).startsWith("Xetra und New York bleiben heute geschlossen ("), goodFriday.get(0));
        assertEquals("Xetra öffnet am Dienstag um 9:00 Uhr.", goodFriday.get(1));
        assertEquals("New York öffnet am Montag um 15:30 Uhr.", goodFriday.get(2));
    }

    @Test
    void theExactTimesStandBehindTheStatement() {
        TodayHeader header = TodayHeader.of(TodayMoment.at(berlin("2026-03-04T13:30:00")), "Europa fester.");
        assertEquals("New York: Handel von 15:30 bis 22:00 Uhr.", header.sessions().get(1).detail());
        assertEquals("Europa fester.", header.market());
    }

    @Test
    void anHourAndAHalfIsSaidTheWayOneSaysIt() {
        assertEquals("in einer Minute", TodayHeader.countdown(Duration.ofSeconds(40)));
        assertEquals("in 12 Minuten", TodayHeader.countdown(Duration.ofMinutes(12)));
        assertEquals("in einer Stunde", TodayHeader.countdown(Duration.ofMinutes(60)));
        assertEquals("in 1½ Stunden", TodayHeader.countdown(Duration.ofMinutes(90)));
        assertEquals("in gut 2 Stunden", TodayHeader.countdown(Duration.ofMinutes(130)));
        assertEquals("in knapp 3 Stunden", TodayHeader.countdown(Duration.ofMinutes(170)));
    }
}
