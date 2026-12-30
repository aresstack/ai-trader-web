package com.aresstack.aitrader.application.events;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Report days of invented companies in the patterns real ones follow. */
class ReportRhythmTest {
    /** Four times a year, a day earlier or later each time. */
    private static final List<LocalDate> QUARTERS = days("2025-01-30", "2025-05-01", "2025-07-31", "2025-10-30", "2026-01-29", "2026-04-30", "2026-07-30", "2026-10-29");

    private static List<LocalDate> days(String... days) {
        return Stream.of(days).map(LocalDate::parse).toList();
    }

    private static ReportRhythm.Expected next(List<LocalDate> reports, String today) {
        return ReportRhythm.next(reports, LocalDate.parse(today)).orElseThrow();
    }

    private static boolean unknown(List<LocalDate> reports, String today) {
        return ReportRhythm.next(reports, LocalDate.parse(today)).isEmpty();
    }

    @Test void theNextReportComesInTheWeekOfAYearAgo() {
        assertEquals(new ReportRhythm.Expected(LocalDate.of(2027, 1, 28), LocalDate.of(2027, 1, 28), LocalDate.of(2026, 1, 29)), next(QUARTERS, "2026-12-30"));
        assertEquals(LocalDate.of(2027, 1, 28), next(QUARTERS, "2026-10-30").day(), "right after the last report");
        assertEquals(LocalDate.of(2026, 10, 29), next(QUARTERS.subList(0, 7), "2026-08-15").day());
        assertEquals(LocalDate.of(2026, 10, 29), next(QUARTERS, "2026-08-15").day(), "what lies ahead of that day counts for nothing");
    }

    @Test void aReportThatIsLateCanComeAnyDay() {
        List<LocalDate> known = QUARTERS;
        assertEquals(LocalDate.of(2027, 1, 28), next(known, "2027-01-28").day());
        assertEquals(LocalDate.of(2027, 2, 2), next(known, "2027-02-02").day(), "not the one of April: the figures of the winter are still to come");
        assertEquals(LocalDate.of(2027, 1, 28), next(known, "2027-02-02").first());
        assertEquals(LocalDate.of(2027, 2, 8), next(known, "2027-02-06").day(), "nobody reports on a Saturday");
        assertTrue(unknown(known, "2027-02-20"), "three weeks late: something else has happened");
    }

    @Test void aForetasteIsNotTheReport() {
        // Deliveries at the start of each quarter, the figures three weeks later.
        List<LocalDate> cars = days("2025-10-02", "2025-10-22", "2026-01-02", "2026-01-28", "2026-04-02", "2026-04-22", "2026-07-02", "2026-07-22", "2026-10-02", "2026-10-21");
        assertEquals(LocalDate.of(2027, 1, 27), next(cars, "2026-12-30").day());
        assertEquals(LocalDate.of(2026, 10, 21), next(cars, "2026-10-05").day(), "the deliveries are out, the figures are not");
        List<LocalDate> drugs = days("2025-10-28", "2026-01-12", "2026-02-24", "2026-04-28", "2026-07-28", "2026-10-27");
        assertEquals(LocalDate.of(2027, 2, 23), next(drugs, "2026-12-30").day(), "the outlook at a conference in January says little about the figures");
    }

    @Test void withoutARhythmNothingIsClaimed() {
        assertTrue(unknown(List.of(), "2026-12-30"));
        assertTrue(unknown(QUARTERS.subList(5, 8), "2026-12-30"), "only since April, so nothing says when the winter is told");
        assertTrue(unknown(days("2025-10-30", "2026-04-30", "2026-07-30", "2026-10-29"), "2026-12-30"), "the report of January is missing, and April would be a false all-clear");
        assertTrue(unknown(days("2024-12-30", "2025-03-01", "2025-08-14", "2026-02-20", "2026-11-05"), "2026-12-30"));
        List<LocalDate> yearly = days("2024-03-20", "2025-03-19", "2026-03-18");
        assertTrue(unknown(yearly, "2026-12-30"));
    }

    @Test void fourReportsAreEnoughForAYoungCompany() {
        assertEquals(LocalDate.of(2027, 1, 28), next(QUARTERS.subList(4, 8), "2026-12-30").day());
        assertEquals(LocalDate.of(2026, 1, 29), next(QUARTERS.subList(0, 4), "2025-12-30").day());
        assertTrue(unknown(QUARTERS.subList(0, 3), "2025-12-30"), "in October something was told that nobody knows");
    }

    @Test void twoSourcesMayNameNeighbouringDays() {
        List<LocalDate> both = new ArrayList<>(QUARTERS);
        QUARTERS.forEach(day -> both.add(day.plusDays(1)));
        assertEquals(LocalDate.of(2027, 1, 29), next(both, "2026-12-30").day());
    }
}
