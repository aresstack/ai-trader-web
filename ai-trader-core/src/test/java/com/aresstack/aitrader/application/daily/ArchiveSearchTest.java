package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** People type words and days as they say them. */
class ArchiveSearchTest {
    /** A Tuesday. */
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 3);

    private static void finds(String typed, String words, String from, String to, DailyKind kind) {
        assertEquals(new ArchiveSearch(words, from == null ? null : LocalDate.parse(from), to == null ? null : LocalDate.parse(to), kind), ArchiveSearch.of(typed, TODAY), typed);
    }

    @Test void wordsAloneStayAsTheyAre() {
        finds("  Demo   Industrie ", "Demo Industrie", null, null, null);
        finds("Zinsen 4,12 %", "Zinsen 4,12 %", null, null, null);
        finds("Q4 2026", "Q4 2026", null, null, null);
        assertTrue(ArchiveSearch.of(" ", TODAY).everything());
        assertTrue(ArchiveSearch.of(null, TODAY).everything());
        assertFalse(ArchiveSearch.of("heute", TODAY).everything());
    }

    @Test void aDayIsUnderstoodInEveryUsualForm() {
        finds("27.2.", "", "2026-02-27", "2026-02-27", null);
        finds("27.02.2026", "", "2026-02-27", "2026-02-27", null);
        finds("27.2.26", "", "2026-02-27", "2026-02-27", null);
        finds("2026-02-27", "", "2026-02-27", "2026-02-27", null);
        finds("am 27. Februar", "", "2026-02-27", "2026-02-27", null);
        finds("Zölle vom 29.12.", "Zölle", "2025-12-29", "2025-12-29", null);
        finds("29. Dezember 2024", "", "2024-12-29", "2024-12-29", null);
    }

    @Test void nearDaysGoByTheirNames() {
        finds("heute", "", "2026-03-03", "2026-03-03", null);
        finds("gestern Zinsen", "Zinsen", "2026-03-02", "2026-03-02", null);
        finds("vorgestern", "", "2026-03-01", "2026-03-01", null);
        finds("Freitag", "", "2026-02-27", "2026-02-27", null);
        finds("am letzten Freitag", "", "2026-02-27", "2026-02-27", null);
        finds("Dienstag", "", "2026-03-03", "2026-03-03", null);
    }

    @Test void weeksAndMonthsAreSpans() {
        finds("Zölle letzte Woche", "Zölle", "2026-02-23", "2026-03-01", null);
        finds("in der vergangenen Woche", "", "2026-02-23", "2026-03-01", null);
        finds("diese Woche", "", "2026-03-02", "2026-03-08", null);
        finds("letzten Monat Demo", "Demo", "2026-02-01", "2026-02-28", null);
        finds("Februar", "", "2026-02-01", "2026-02-28", null);
        finds("Dezember", "", "2025-12-01", "2025-12-31", null);
        finds("im Mai 2025", "", "2025-05-01", "2025-05-31", null);
        finds("Zölle seit Freitag", "Zölle", "2026-02-27", null, null);
    }

    @Test void theReportGoesByItsTitle() {
        finds("Abendbericht vom Freitag", "", "2026-02-27", "2026-02-27", DailyKind.EVENING);
        finds("Wochenbericht Zinsen", "Zinsen", null, null, DailyKind.WEEK);
        // The newspaper of that town is a word like any other.
        finds("New York", "New York", null, null, null);
    }

    @Test void whatIsNoDayIsAWord() {
        finds("31.2.", "31.2.", null, null, null);
        finds("5.812", "5.812", null, null, null);
        finds("Montagewerk", "Montagewerk", null, null, null);
        finds("Maien", "Maien", null, null, null);
    }
}
