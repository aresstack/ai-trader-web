package com.aresstack.aitrader.adapter.warehouse;

import com.aresstack.aitrader.application.daily.DailyReportStore.Query;
import com.aresstack.aitrader.domain.briefing.daily.DailyAuthor;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The archive of the daily reports on disk: what was said is there again, word for word, and is found. */
class H2DailyReportsTest {
    private static final LocalDate DAY = LocalDate.of(2026, 3, 3);

    @TempDir Path folder;

    private static DailyReport report(String id, DailyKind kind, LocalDate day, String sentence) {
        DailyFact price = DailyFact.of(DailySection.MINE, "Demo Autobau", "Demo Autobau hat 1,2\u00A0% verloren.", 40).withId("W1").named(List.of("Demo Autobau AG"))
                .withFigures("58,10\u00A0€", -1.2).from("Demo-Broker", day.atTime(17, 35).toInstant(java.time.ZoneOffset.UTC), "").shownIn(new DailyPlace(DailyPlace.Window.CHART, "DE000DEMO042"));
        DailyFact date = DailyFact.of(DailySection.DATES, "ifo-Index", "Um 10:00 Uhr kommt der ifo-Index.", 20).withId("T1").on(day.plusDays(1), LocalTime.of(10, 0)).kept();
        WatchPoint point = new WatchPoint(WatchPoint.Kind.HOLDS_ABOVE, "Demo Autobau", null, "DE000DEMO042", new BigDecimal("55.10"), "Hält Demo Autobau die 55,10\u00A0€?", "ein stabiler Tag", day, LocalTime.of(22, 0));
        return new DailyReport(id, kind, day, day.atTime(6, 30, 0, 123_456_000).toInstant(java.time.ZoneOffset.UTC),
                List.of(new DailyPart(DailySection.MARKETS, List.of(new DailySentence(sentence, List.of())), true), new DailyPart(DailySection.MINE, List.of(new DailySentence(price.statement(), List.of("W1"))), false)),
                List.of(price, date), List.of(point), List.of(new WatchOutcome(point, WatchOutcome.State.CAME_TRUE, "Demo Autobau blieb über 55,10\u00A0€.")),
                new DailyAuthor("demo/modell", 0.42, false, List.of("Ein Satz. (Zahl ohne Beleg)"), ""), List.of("Der Stand des DAX fehlt."));
    }

    @Test void aReportIsThereAgainAfterARestart() {
        DailyReport written = report("a", DailyKind.MORNING, DAY, "Die Börsen starten ruhig.");
        try (H2DailyReports store = H2DailyReports.open(folder)) {
            store.save(written);
        }
        try (H2DailyReports store = H2DailyReports.open(folder)) {
            assertEquals(written, store.find("a").orElseThrow());
            assertEquals(List.of(written), store.list(Query.newest(5)));
            assertTrue(store.find("b").isEmpty());
        }
    }

    @Test void reportsAreFoundByWordsDaysAndKind() {
        try (H2DailyReports store = H2DailyReports.inMemory("reports-search")) {
            store.save(report("1", DailyKind.MORNING, DAY, "Neue ZÖLLE belasten die 50%-Marke der Autobauer."));
            store.save(report("2", DailyKind.EVENING, DAY, "Öl wird teurer."));
            store.save(report("3", DailyKind.MORNING, DAY.plusDays(1), "Zölle\u00A0sind heute kein Thema."));
            assertEquals(List.of("3", "1"), ids(store.list(new Query("zölle", null, null, null, 10))));
            assertEquals(List.of("1"), ids(store.list(new Query("Autobauer  Zölle", null, null, null, 10))), "alle Wörter, in jeder Reihenfolge");
            assertEquals(List.of("1"), ids(store.list(new Query("50%", null, null, null, 10))));
            assertEquals(List.of(), ids(store.list(new Query("5_%", null, null, null, 10))), "Zeichen einer Datenbankabfrage sind gewöhnliche Zeichen");
            assertEquals(List.of("2"), ids(store.list(new Query("", DAY, DAY, DailyKind.EVENING, 10))));
            assertEquals(List.of("3"), ids(store.list(new Query("", DAY.plusDays(1), null, null, 10))));
            assertEquals(1, store.list(Query.newest(1)).size());
        }
    }

    /** A report gives up on a slow source by interrupting it, and that source may be reading here. */
    @Test void aReaderThatIsCalledOffLeavesTheArchiveUsable() {
        try (H2DailyReports store = H2DailyReports.open(folder)) {
            for (int i = 0; i < 60; i++) store.save(report("r" + i, DailyKind.MORNING, DAY.plusDays(i), "Bericht " + i + ". " + "Die Börsen starten ruhig. ".repeat(200)));
        }
        try (H2DailyReports store = H2DailyReports.open(folder)) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(60, store.list(Query.newest(100)).size());
            } finally {
                assertTrue(Thread.interrupted(), "whoever called the reader off is still heard");
            }
            store.save(report("next", DailyKind.EVENING, DAY.plusDays(60), "Und weiter geht es."));
            assertEquals("next", store.list(Query.newest(1)).get(0).id());
        }
    }

    @Test void aCopyIsMadeWhileItIsOpen() throws Exception {
        try (H2DailyReports store = H2DailyReports.open(folder.resolve("it's open"))) {
            String empty = store.fingerprint();
            store.save(report("a", DailyKind.WEEK, DAY, "Eine ruhige Woche."));
            assertNotEquals(empty, store.fingerprint());
            store.copyTo(Files.createDirectories(folder.resolve("other")).resolve(H2DailyReports.FILE));
        }
        try (H2DailyReports copy = H2DailyReports.open(folder.resolve("other"))) {
            assertEquals(List.of("a"), ids(copy.list(Query.newest(5))));
        }
    }

    private static List<String> ids(List<DailyReport> reports) {
        return reports.stream().map(DailyReport::id).toList();
    }
}
