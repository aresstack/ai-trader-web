package com.aresstack.aitrader.application.daily;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketHoursTest {
    /** What is said at eight in the morning. */
    private static List<String> notes(String first, String last, String today) {
        return notes(first, last, today, 8, 0);
    }

    private static List<String> notes(String first, String last, String today, int hour, int minute) {
        return MarketHours.notes(LocalDate.parse(first), LocalDate.parse(last), LocalDate.parse(today).atTime(hour, minute).atZone(DailyFixtures.BERLIN)).stream()
                .map(note -> DailyText.plain(note.statement())).toList();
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
        assertEquals(List.of("Heute schließt die Börse in Frankfurt schon um 14 Uhr."), notes("2026-12-30", "2026-12-30", "2026-12-30"));
    }

    @Test
    void whileBothRestTheReaderHearsWhenItGoesOn() {
        assertEquals(List.of("Heute bleiben die Börsen in Frankfurt und New York geschlossen: Neujahr. Weiter geht es am Montag."), notes("2027-01-01", "2027-01-04", "2027-01-01"));
        // On Easter Monday only New York trades.
        assertEquals(List.of("Morgen bleiben die Börsen in Frankfurt und New York geschlossen: Karfreitag. Weiter geht es am Montag in New York."), notes("2026-04-03", "2026-04-03", "2026-04-02"));
        assertEquals("Am Freitag bleiben die Börsen in Frankfurt und New York geschlossen: Karfreitag.", notes("2026-03-30", "2026-04-05", "2026-03-28").getLast());
    }

    @Test
    void whatHasHappenedByNowIsToldAsOver() {
        assertEquals(List.of("Heute hat die Börse in Frankfurt schon um 14 Uhr geschlossen."), notes("2026-12-30", "2026-12-30", "2026-12-30", 15, 5));
        assertEquals(List.of("Heute bleibt die Börse in Frankfurt geschlossen: Heiligabend.", "Heute hat die Wall Street schon um 19 Uhr geschlossen."),
                notes("2026-12-24", "2026-12-24", "2026-12-24", 20, 0));
        assertEquals(List.of("Wegen der Zeitumstellung hat die Wall Street heute schon um 14:30 Uhr geöffnet."), notes("2026-03-10", "2026-03-10", "2026-03-10", 14, 40));
    }

    @Test
    void theWeeksBetweenTheClockChangesAreExplainedOnce() {
        List<String> notes = notes("2026-03-09", "2026-03-13", "2026-03-07");
        assertEquals(List.of("Wegen der Zeitumstellung öffnet die Wall Street am Montag schon um 14:30 Uhr."), notes);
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
