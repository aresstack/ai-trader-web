package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DailyScheduleTest {
    private final DailySchedule schedule = new DailySchedule(DailyFixtures.BERLIN);
    private final DailySettings on = DailySettings.standard().withAutomatic(DailySettings.Automatic.DATA);

    private static Instant at(String day, int hour, int minute) {
        return DailyFixtures.at(LocalDate.parse(day), hour, minute);
    }

    private Optional<DailyKind> due(Instant now) {
        return schedule.due(now, on, due -> false).map(DailySchedule.Due::kind);
    }

    @Test
    void nothingComesByItselfUntilItIsSwitchedOn() {
        assertEquals(DailySettings.Automatic.OFF, DailySettings.standard().automatic());
        assertEquals(Optional.empty(), schedule.due(at("2026-03-03", 8, 0), DailySettings.standard(), due -> false));
        assertEquals(Optional.empty(), schedule.next(at("2026-03-03", 8, 0), DailySettings.standard()));
    }

    @Test
    void everyReportComesAtItsTimeAndIsMadeUpForAsLongAsItSaysSomethingNew() {
        assertEquals(Optional.empty(), due(at("2026-03-03", 7, 29)));
        assertEquals(Optional.of(DailyKind.MORNING), due(at("2026-03-03", 7, 30)));
        assertEquals(Optional.of(DailyKind.MORNING), due(at("2026-03-03", 11, 59)));
        assertEquals(Optional.empty(), due(at("2026-03-03", 12, 0)));
        assertEquals(Optional.of(DailyKind.BEFORE_NEW_YORK), due(at("2026-03-03", 16, 0)));
        assertEquals(Optional.empty(), due(at("2026-03-03", 17, 0)));
        assertEquals(Optional.of(DailyKind.EVENING), due(at("2026-03-03", 23, 30)));
        assertEquals(Optional.empty(), due(at("2026-03-04", 0, 30)));
        assertEquals(Optional.of(DailyKind.WEEK), due(at("2026-03-07", 10, 0)));
        assertEquals(Optional.of(DailyKind.WEEK), due(at("2026-03-08", 18, 0)));
        assertEquals(Optional.empty(), due(at("2026-03-09", 0, 5)));
    }

    @Test
    void aReportThatIsThereIsNotWrittenAgain() {
        assertEquals(Optional.empty(), schedule.due(at("2026-03-03", 8, 0), on, due -> due.kind() == DailyKind.MORNING && due.day().equals(LocalDate.parse("2026-03-03"))));
    }

    @Test
    void aReportCanBeLeftOutAndMoved() {
        DailySettings settings = on.withSlot(DailyKind.MORNING, new DailySettings.Slot(false, LocalTime.of(7, 30))).withSlot(DailyKind.EVENING, new DailySettings.Slot(true, LocalTime.of(21, 0)));
        assertEquals(Optional.empty(), schedule.due(at("2026-03-03", 8, 0), settings, due -> false));
        assertEquals(Optional.of(DailyKind.EVENING), schedule.due(at("2026-03-03", 21, 0), settings, due -> false).map(DailySchedule.Due::kind));
    }

    @Test
    void holidaysHaveNoReports() {
        assertFalse(schedule.belongsTo(DailyKind.MORNING, LocalDate.parse("2026-12-25")));
        assertFalse(schedule.belongsTo(DailyKind.BEFORE_NEW_YORK, LocalDate.parse("2026-11-26")));
        // Frankfurt trades while New York celebrates.
        assertTrue(schedule.belongsTo(DailyKind.MORNING, LocalDate.parse("2026-11-26")));
        assertFalse(schedule.belongsTo(DailyKind.WEEK, LocalDate.parse("2026-11-26")));
    }

    @Test
    void whileAnExchangeRestsTheMorningsReportStaysTheRightOne() {
        assertEquals(DailyKind.BEFORE_NEW_YORK, schedule.fitting(at("2026-03-03", 14, 0)));
        // New Year on a Friday: nothing opens in the afternoon, and nothing closes at night.
        for (int hour : new int[] {9, 14, 20}) assertEquals(DailyKind.MORNING, schedule.fitting(at("2027-01-01", hour, 0)), hour + " Uhr");
        // New York rests, Frankfurt trades and closes.
        assertEquals(DailyKind.MORNING, schedule.fitting(at("2027-01-18", 14, 0)));
        assertEquals(DailyKind.EVENING, schedule.fitting(at("2027-01-18", 20, 0)));
        assertEquals(DailyKind.WEEK, schedule.fitting(at("2026-12-26", 14, 0)));
    }

    @Test
    void theReportBeforeNewYorkMovesWithItsOpening() {
        assertEquals(at("2026-03-03", 15, 0), schedule.at(DailyKind.BEFORE_NEW_YORK, LocalDate.parse("2026-03-03"), LocalTime.of(15, 0)));
        assertEquals(at("2026-03-10", 14, 0), schedule.at(DailyKind.BEFORE_NEW_YORK, LocalDate.parse("2026-03-10"), LocalTime.of(15, 0)));
        assertEquals(at("2026-03-10", 7, 30), schedule.at(DailyKind.MORNING, LocalDate.parse("2026-03-10"), LocalTime.of(7, 30)));
    }

    @Test
    void theNextReportIsKnown() {
        assertEquals(new DailySchedule.Due(DailyKind.BEFORE_NEW_YORK, LocalDate.parse("2026-03-03"), at("2026-03-03", 15, 0)), schedule.next(at("2026-03-03", 9, 0), on).orElseThrow());
        assertEquals(DailyKind.WEEK, schedule.next(at("2026-03-06", 23, 0), on).orElseThrow().kind());
        assertEquals(LocalDate.parse("2026-03-09"), schedule.next(at("2026-03-07", 11, 0), on).orElseThrow().day());
    }
}
