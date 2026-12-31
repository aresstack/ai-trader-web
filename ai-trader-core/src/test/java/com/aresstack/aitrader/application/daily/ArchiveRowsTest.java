package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The list of reports as it is read from top to bottom. */
class ArchiveRowsTest {
    private static final LocalDate TUESDAY = DailyFixtures.TUESDAY, MONDAY = DailyFixtures.MONDAY;
    private final DailySchedule schedule = new DailySchedule(DailyFixtures.BERLIN);
    private DailySettings settings = DailySettings.standard();

    private static DailyReport report(DailyKind kind, LocalDate day, int hour, int minute, String... sentences) {
        List<DailySentence> said = Stream.of(sentences).map(text -> new DailySentence(text, List.of())).toList();
        return new DailyReport(day + "-" + kind.id() + "-" + hour + minute, kind, day, DailyFixtures.at(day, hour, minute),
                List.of(new DailyPart(DailySection.MARKETS, said, false)), List.of(), List.of(), List.of(), null, List.of());
    }

    /** The list in short words: "= Tag", "Bericht 07:30", "(Bericht ab 12:00)". */
    private List<String> read(String typed, Instant now, DailyReport... reports) {
        ArchiveSearch search = ArchiveSearch.of(typed, now.atZone(DailyFixtures.BERLIN).toLocalDate());
        DailyReportStore store = DailyReportStore.inMemory();
        List.of(reports).forEach(store::save);
        return ArchiveRows.of(store.list(search.query(50)), search, now, settings, schedule).stream().map(row -> switch (row) {
            case ArchiveRows.Day day -> "= " + day.title();
            case ArchiveRows.Filed filed -> filed.report().kind().label() + " " + filed.report().createdAt().atZone(DailyFixtures.BERLIN).toLocalTime()
                    + (filed.found() == null ? "" : ": " + filed.found().sentence());
            case ArchiveRows.Ahead ahead -> (ahead.possible() ? "[" : "(") + ahead.kind().label() + " " + ahead.when() + (ahead.possible() ? "]" : ")");
        }).toList();
    }

    @Test
    void theNewestDayIsOnTopAndTodayAlsoNamesWhatIsStillToCome() {
        assertEquals(List.of("= Heute", "(Vor New York ab 12:00)", "Morgen 07:30", "= Gestern", "Abend 22:15", "Morgen 07:31", "= Samstag, 28. Februar", "Woche 10:00"),
                read("", DailyFixtures.at(TUESDAY, 9, 0), report(DailyKind.MORNING, TUESDAY, 7, 30, "a"), report(DailyKind.MORNING, MONDAY, 7, 31, "b"),
                        report(DailyKind.EVENING, MONDAY, 22, 15, "c"), report(DailyKind.WEEK, MONDAY.minusDays(2), 10, 0, "d")));
    }

    @Test
    void theReportThatFitsTheMomentCanBeWrittenWithAClick() {
        assertEquals(List.of("= Heute", "(Abend ab 17:30)", "[Vor New York jetzt]", "Morgen 07:30"),
                read("", DailyFixtures.at(TUESDAY, 13, 0), report(DailyKind.MORNING, TUESDAY, 7, 30, "a")));
    }

    @Test
    void aReportThatComesByItselfSaysWhen() {
        settings = settings.withAutomatic(DailySettings.Automatic.DATA).withSlot(DailyKind.EVENING, new DailySettings.Slot(true, LocalTime.of(21, 40)));
        assertEquals(List.of("= Heute", "(Abend 21:40)", "[Vor New York jetzt]"), read("", DailyFixtures.at(TUESDAY, 13, 0)));
        settings = settings.withSlot(DailyKind.EVENING, new DailySettings.Slot(false, LocalTime.of(21, 40)));
        assertEquals(List.of("= Heute", "(Abend ab 17:30)", "[Vor New York jetzt]"), read("", DailyFixtures.at(TUESDAY, 13, 0)));
    }

    @Test
    void ofSeveralVersionsTheLatestStandsInTheList() {
        assertEquals(List.of("= Heute", "(Vor New York ab 12:00)", "Morgen 10:05"),
                read("", DailyFixtures.at(TUESDAY, 11, 0), report(DailyKind.MORNING, TUESDAY, 7, 30, "a"), report(DailyKind.MORNING, TUESDAY, 10, 5, "b")));
    }

    @Test
    void aSearchShowsTheSentenceItFoundAndNothingThatIsMissing() {
        DailyReport morning = report(DailyKind.MORNING, MONDAY, 7, 30, "Der Demo-US-Index stieg.", "Neue Zölle treffen Autowerte."), evening = report(DailyKind.EVENING, MONDAY, 22, 15, "Ein ruhiger Tag.");
        assertEquals(List.of("= Gestern", "Morgen 07:30: Neue Zölle treffen Autowerte."), read("zölle", DailyFixtures.at(TUESDAY, 9, 0), morning, evening));
        assertEquals(List.of("= Gestern", "Abend 22:15", "Morgen 07:30"), read("gestern", DailyFixtures.at(TUESDAY, 9, 0), morning, evening));
        assertEquals(List.of(), read("Kupfer", DailyFixtures.at(TUESDAY, 9, 0), morning, evening));
    }

    @Test
    void aDayWithoutTradingLacksNothing() {
        LocalDate sunday = MONDAY.minusDays(1), saturday = MONDAY.minusDays(2);
        assertEquals(List.of(), read("", DailyFixtures.at(sunday, 11, 0)));
        assertEquals(List.of("= Heute", "[Woche jetzt]"), read("", DailyFixtures.at(saturday, 9, 0)));
    }

    @Test
    void onAHolidayThereIsOneReportForTheWholeDay() {
        LocalDate newYear = LocalDate.of(2027, 1, 1), king = LocalDate.of(2027, 1, 18);
        assertEquals(List.of("= Heute", "[Morgen jetzt]"), read("", DailyFixtures.at(newYear, 14, 0)));
        assertEquals(List.of("= Heute", "Morgen 09:00"), read("", DailyFixtures.at(newYear, 20, 0), report(DailyKind.MORNING, newYear, 9, 0, "a")));
        // Only New York rests: Frankfurt still closes in the evening.
        assertEquals(List.of("= Heute", "(Abend ab 17:30)", "Morgen 07:30"), read("", DailyFixtures.at(king, 14, 0), report(DailyKind.MORNING, king, 7, 30, "a")));
    }

    @Test
    void anotherYearIsNamed() {
        assertEquals(List.of("= Heute", "(Vor New York ab 12:00)", "[Morgen jetzt]", "= Dienstag, 30. Dezember 2025", "Abend 22:15"),
                read("", DailyFixtures.at(TUESDAY, 8, 0), report(DailyKind.EVENING, LocalDate.of(2025, 12, 30), 22, 15, "a")));
    }
}
