package com.aresstack.aitrader.application.daily;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketHoursTest {
    private static List<String> notes(String first, String last, String today) {
        return MarketHours.notes(LocalDate.parse(first), LocalDate.parse(last), LocalDate.parse(today), DailyFixtures.BERLIN).stream().map(note -> DailyText.plain(note.statement())).toList();
    }

    @Test
    void anOrdinaryWeekHasNothingToSay() {
        assertEquals(List.of(), notes("2026-06-08", "2026-06-12", "2026-06-06"));
    }

    @Test
    void holidaysAndEarlyClosesAreNamed() {
        assertEquals(List.of("Am Donnerstag bleibt die Wall Street geschlossen: Thanksgiving.", "Am Freitag schließt die Wall Street schon um 19 Uhr."),
                notes("2026-11-23", "2026-11-29", "2026-11-21"));
        assertEquals(List.of("Heute bleibt die Börse in Frankfurt geschlossen: Heiligabend.", "Heute schließt die Wall Street schon um 19 Uhr."), notes("2026-12-24", "2026-12-24", "2026-12-24"));
        assertEquals(List.of("Morgen bleiben die Börsen in Frankfurt und New York geschlossen: Karfreitag."), notes("2026-04-03", "2026-04-03", "2026-04-02"));
        assertEquals(List.of("Heute schließt die Börse in Frankfurt schon um 14 Uhr."), notes("2026-12-30", "2026-12-30", "2026-12-30"));
    }

    @Test
    void theWeeksBetweenTheClockChangesAreExplainedOnce() {
        List<String> notes = notes("2026-03-09", "2026-03-13", "2026-03-07");
        assertEquals(1, notes.size());
        assertTrue(notes.getFirst().startsWith("Am Montag öffnet die Wall Street schon um 14:30 Uhr, weil die Uhren"), notes.getFirst());
        assertEquals(List.of(), notes("2026-03-30", "2026-04-02", "2026-03-28"));
        assertEquals(1, notes("2026-10-26", "2026-10-30", "2026-10-24").size());
    }

    @Test
    void theNextTradingDaySkipsWeekendsAndSharedHolidays() {
        assertEquals(LocalDate.parse("2026-03-09"), MarketHours.next(LocalDate.parse("2026-03-06")));
        // New York trades on Easter Monday, Frankfurt does not.
        assertEquals(LocalDate.parse("2026-04-06"), MarketHours.next(LocalDate.parse("2026-04-02")));
        assertEquals(LocalDate.parse("2026-12-28"), MarketHours.next(LocalDate.parse("2026-12-24")));
    }
}
