package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When somebody who trades in the evening has to be told about a date. Synthetic companies only. */
class ReminderTimeTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 14);

    private static CalendarItem item(MarketEvent event) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(Instant.parse("2027-01-14T10:00:00Z"), ZoneId.of("Europe/Berlin")));
        calendar.record(List.of(event));
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()).getFirst();
    }

    private static CalendarItem report(LocalDate day, MarketPhase phase) {
        return item(CalendarItemsTest.report("NORD", "Nordlicht Energy", 20, day, phase));
    }

    @Test void beforeAReportAfterTheCloseTheEveningOfTheSameDayIsTheLastChance() {
        CalendarItem evening = report(LocalDate.of(2027, 1, 20), MarketPhase.AFTER_CLOSE);
        assertEquals("Mittwoch, 20. Januar, 15:30 Uhr", ReminderTime.LAST_SESSION.when(evening, TODAY));
        assertEquals("Mittwoch, 20. Januar, 8:00 Uhr", ReminderTime.MORNING.when(evening, TODAY));
        assertEquals("Mittwoch, 20. Januar, 21:00 Uhr", ReminderTime.HOUR_BEFORE.when(evening, TODAY));
        assertEquals("Nordlicht Energy: Quartalszahlen heute nach Börsenschluss (ab 22:00 Uhr)", ReminderTime.LAST_SESSION.title(evening));
    }

    @Test void beforeAReportInTheMorningItIsTheEveningBeforeAndNeverAHoliday() {
        // The Monday before this Tuesday is a holiday in New York.
        CalendarItem morning = report(LocalDate.of(2027, 1, 19), MarketPhase.BEFORE_OPEN);
        assertEquals("morgen, 15:30 Uhr", ReminderTime.LAST_SESSION.when(morning, TODAY));
        assertTrue(ReminderTime.LAST_SESSION.title(morning).startsWith("Nordlicht Energy: Quartalszahlen am Dienstag, 19. Januar"), ReminderTime.LAST_SESSION.title(morning));
    }

    @Test void aDayWithoutAnHourCountsAsKnownBeforeTheOpening() {
        CalendarItem untimed = report(LocalDate.of(2027, 1, 21), MarketPhase.UNKNOWN);
        assertEquals("Mittwoch, 20. Januar, 15:30 Uhr", ReminderTime.LAST_SESSION.when(untimed, TODAY));
        assertEquals("", ReminderTime.HOUR_BEFORE.when(untimed, TODAY));
        assertTrue(ReminderTime.HOUR_BEFORE.at(untimed).isEmpty());
    }

    @Test void newYorkOpensAnHourEarlierHereWhileOnlyAmericaHasSummerTime() {
        CalendarItem spring = report(LocalDate.of(2027, 3, 17), MarketPhase.AFTER_CLOSE);
        assertEquals("Mittwoch, 17. März, 14:30 Uhr", ReminderTime.LAST_SESSION.when(spring, TODAY));
        assertEquals("Mittwoch, 17. März, 20:00 Uhr", ReminderTime.HOUR_BEFORE.when(spring, TODAY));
    }

    @Test void anEconomicFigureHasItsMinute() {
        CalendarItem inflation = item(CalendarItemsTest.economic("Inflation Rate YoY", "USA", LocalDate.of(2027, 1, 14), LocalTime.of(8, 30), "2.7", "2.6", null));
        assertEquals("heute, 13:30 Uhr", ReminderTime.HOUR_BEFORE.when(inflation, TODAY));
        assertEquals(Instant.parse("2027-01-14T12:30:00Z"), ReminderTime.HOUR_BEFORE.at(inflation).orElseThrow());
        assertEquals("US-Inflation heute um 14:30 Uhr", ReminderTime.HOUR_BEFORE.title(inflation));
    }
}
