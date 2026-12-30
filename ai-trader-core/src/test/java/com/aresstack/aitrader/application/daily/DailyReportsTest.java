package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From the data to a filed report, with and without a language model. */
class DailyReportsTest {
    /** Everything a report is made of, as the test says it. */
    private static final class Bench implements DailySources, DailyModel {
        private final DailyReportStore store = DailyReportStore.inMemory();
        private final List<String> asked = new ArrayList<>();
        private DailyInputs in = DailyFixtures.morning();
        private String answer;
        private RuntimeException failure;
        private final DailyReports reports = new DailyReports(new Clock() {
            @Override public ZoneId getZone() {
                return DailyFixtures.BERLIN;
            }

            @Override public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override public Instant instant() {
                return in.now();
            }
        }, DailyFixtures.BERLIN, this, this, store, DailyFixtures.PLACES, DailyFixtures.COUNTRIES);

        @Override public DailyInputs read(DailyKind kind, Instant now, Consumer<String> progress) {
            progress.accept("Kurse");
            return in;
        }

        @Override public Collection<String> knownNames() {
            return List.of("MDAX", "Demo Fremdling");
        }

        @Override public Offer offer(long questionTokens, long answerTokens) {
            return new Offer("Demo-Modell", (questionTokens + answerTokens) / 1000.0, "");
        }

        @Override public Answer write(String role, String material, int tokens) {
            asked.add(role + "\n" + material);
            if (failure != null) throw failure;
            return new Answer(answer, "Demo-Modell", 0.42, true);
        }

        DailyReport create(DailyReports.Words words) {
            return reports.create(in.kind(), words, step -> { });
        }
    }

    private static final String GOOD = """
            ## MARKTLAGE
            In New York ging es gestern abwärts, der S&P 500 verlor 0,6 %. [M1] Der DAX hielt sich mit 0,3 % Plus besser. [M3]
            ## MEINE WERTE
            Demo Industrie hat gestern 4,2 % verloren, weil die Firma ihre Prognose senkt. [W2, W3] Demo Halbleiter lief mit 3,4 % Plus dagegen. [W7]
            ## WELTLAGE
            Neue Zölle beschäftigen China und die USA. [P1, P2] Das trifft Demo Industrie und Demo Autobau. [P5, P6]
            ## TERMINE
            Um 14:30 Uhr kommt die US-Inflationsrate. [T2] Der DAX steigt bis Jahresende auf 30.000 Punkte.
            ## AUSBLICK
            Auf den DAX, denn die Vorgaben sind schwach. [A1]
            """;

    @Test
    void aReportFromDataCostsNothingAndAsksNobody() {
        Bench bench = new Bench();
        DailyReport report = bench.create(DailyReports.Words.PROGRAM);
        assertEquals(List.of(), bench.asked);
        assertFalse(report.worded());
        assertFalse(report.author().asked());
        assertEquals("2026-03-03-073000-morgen", report.id());
        assertEquals(report, bench.reports.newest().orElseThrow());
        assertEquals(report, bench.reports.of(DailyKind.MORNING, DailyFixtures.TUESDAY).orElseThrow());
    }

    @Test
    void theAdvisorsWordItAndTheProgramKeepsWhatTheDataCarry() {
        Bench bench = new Bench();
        bench.answer = GOOD;
        DailyReport report = bench.create(DailyReports.Words.ADVISORS);
        assertEquals(1, bench.asked.size());
        assertTrue(report.worded());
        assertEquals("Demo-Modell", report.author().model());
        assertEquals(0.42, report.author().cents());
        assertEquals("In New York ging es gestern abwärts, der S&P 500 verlor 0,6 %.", DailyText.plain(report.part(DailySection.MARKETS).orElseThrow().sentences().getFirst().text()));
        assertEquals(List.of("M1"), report.part(DailySection.MARKETS).orElseThrow().sentences().getFirst().facts());
        // The invented level is gone and named among what was left out.
        assertFalse(report.text().contains("30.000"));
        assertEquals(1, report.author().dropped().size());
        assertTrue(report.author().dropped().getFirst().startsWith("Termine: Der DAX steigt"), report.author().dropped().getFirst());
    }

    @Test
    void aWarrantTheAdvisorsForgotIsAddedByTheProgram() {
        Bench bench = new Bench();
        bench.answer = GOOD;
        String mine = DailyText.plain(bench.create(DailyReports.Words.ADVISORS).part(DailySection.MINE).orElseThrow().text());
        assertTrue(mine.contains("Dein Call auf Demo Industrie hat gestern 18,5 % verloren und läuft noch 45 Tage"), mine);
        // The share's own move has been told already.
        assertEquals(1, mine.split("Demo Industrie hat gestern 4,2 %", -1).length - 1, mine);
    }

    @Test
    void theAmountsOfTheUserAreNeitherAskedAboutNorLost() {
        Bench bench = new Bench();
        bench.in = DailyFixtures.evening();
        bench.answer = "## MEINE WERTE\nDemo Industrie hat heute 1,3 % gewonnen. [W2]";
        DailyReport report = bench.create(DailyReports.Words.ADVISORS);
        assertFalse(bench.asked.getFirst().contains("96,40"));
        assertFalse(bench.asked.getFirst().contains("Dein Depot"));
        assertTrue(DailyText.plain(report.part(DailySection.MINE).orElseThrow().text()).startsWith("Dein Depot hat heute 0,8 % gewonnen, das sind 96,40 €. Demo Industrie hat heute"));
    }

    @Test
    void whatIsMostlyInventedStandsAsTheProgramWroteIt() {
        Bench bench = new Bench();
        bench.answer = "## MARKTLAGE\nDer DAX hat gestern 2,5 % gewonnen. Der S&P 500 schloss auf 6.000 Punkten. Der DAX schloss bei 24.318 Punkten. [M3]";
        DailyReport report = bench.create(DailyReports.Words.ADVISORS);
        assertFalse(report.worded());
        assertEquals(2, report.author().dropped().size());
        assertEquals("Was das Sprachmodell geschrieben hat, war nicht durch die Daten gedeckt.", report.author().note());
        assertEquals(0.42, report.author().cents());
        bench.answer = "Ich kann dazu leider nichts sagen.";
        assertEquals("Die Antwort des Sprachmodells hatte nicht die verlangte Form.", bench.create(DailyReports.Words.ADVISORS).author().note());
    }

    @Test
    void withoutAnAnswerTheReportComesFromTheData() {
        Bench bench = new Bench();
        bench.failure = new DailyModel.Unanswered("Die Tagesgrenze von 10 US-Cent ist erreicht.", 0);
        DailyReport report = bench.create(DailyReports.Words.ADVISORS);
        assertFalse(report.worded());
        assertEquals("Die Tagesgrenze von 10 US-Cent ist erreicht.", report.author().note());
        assertEquals(5, report.parts().size());
    }

    @Test
    void theEstimateKnowsTheSizeOfTheQuestion() {
        Bench bench = new Bench();
        double before = bench.reports.offer(DailyKind.MORNING).cents();
        bench.create(DailyReports.Words.PROGRAM);
        double after = bench.reports.offer(DailyKind.MORNING).cents();
        assertTrue(Math.abs(before - after) > 0.01 && after > 2 && after < 5, before + " " + after);
    }

    @Test
    void theEveningLooksUpWhatTheMorningSaidFirst() {
        Bench bench = new Bench();
        bench.create(DailyReports.Words.PROGRAM);
        // Written again at noon, when the DAX was up: the evening still measures the first word.
        DailyInputs noon = bench.in;
        bench.in = new DailyInputs(DailyKind.MORNING, DailyFixtures.at(DailyFixtures.TUESDAY, 11, 30), noon.zone(), List.of(DailyFixtures.market("US", "S&P 500", DailyFixtures.MONDAY, false, "5812.4", 0.9, 0.8),
                DailyFixtures.market("DE", "DAX", DailyFixtures.TUESDAY, true, "24400", 0.4, -0.9)), noon.rates(), noon.values(), null, noon.headlines(), noon.dates(), List.of(), List.of());
        bench.create(DailyReports.Words.PROGRAM);
        bench.in = DailyFixtures.evening();
        DailyReport evening = bench.create(DailyReports.Words.PROGRAM);
        List<WatchOutcome> dax = evening.outcomes().stream().filter(outcome -> outcome.point().subject().equals("DAX")).toList();
        assertEquals(1, dax.size());
        assertEquals(WatchOutcome.State.CAME_TRUE, dax.getFirst().state());

        bench.in = DailyFixtures.week();
        DailyReport week = bench.create(DailyReports.Words.PROGRAM);
        String review = DailyText.plain(week.part(DailySection.REVIEW).orElseThrow().text());
        // Three the evening settled, the results nobody has seen yet, and what the evening named for Wednesday.
        assertTrue(review.startsWith("Von 5 Punkten, auf die wir geachtet haben: 2 sind eingetreten, 1 kam anders und 2 sind offen."), review);
    }

    @Test
    void theArchiveAnswersWhatWasSaidAndWhen() throws Exception {
        Bench bench = new Bench();
        DeskToolbox toolbox = new DeskToolbox();
        DailyTools.register(toolbox, bench.reports, DailyFixtures.BERLIN);
        assertTrue(call(toolbox, "report_read", Map.of()).startsWith("Es gibt noch keinen Bericht."));
        String created = call(toolbox, "report_create", Map.of("kind", "morgen"));
        assertTrue(created.startsWith("Dienstag, 3. März 2026, Morgenbericht von 07:30 Uhr, aus Daten geschrieben"), created);
        bench.in = DailyFixtures.evening();
        call(toolbox, "report_create", Map.of("kind", "abend"));

        assertTrue(call(toolbox, "report_read", Map.of()).startsWith("Dienstag, 3. März 2026, Abendbericht von 22:15 Uhr"));
        assertTrue(call(toolbox, "report_read", Map.of("kind", "morgen", "day", "2026-03-03")).contains("Marktlage (Handelsberater)"));
        String said = call(toolbox, "report_read", Map.of("text", "zölle", "from", "2026-03-01", "to", "2026-03-04"));
        assertTrue(said.contains("- Dienstag, 3. März 2026, Morgenbericht von 07:30 Uhr, Weltlage und Politik (Politikberater): Zölle treffen vor allem"), said);
        assertTrue(call(toolbox, "report_read", Map.of("text", "4,2 %")).contains("Demo Industrie hat gestern 4,2 % verloren"));
        assertEquals("„Zinswende“ kommt in keinem Bericht vor.", call(toolbox, "report_read", Map.of("text", "Zinswende")));
        assertTrue(call(toolbox, "report_read", Map.of("day", "2026-02-01")).startsWith("Dazu gibt es keinen Bericht."));
        assertThrows(IllegalArgumentException.class, () -> call(toolbox, "report_read", Map.of("kind", "mittagspause")));
        assertThrows(IllegalArgumentException.class, () -> call(toolbox, "report_read", Map.of("day", "gestern")));
        assertEquals(List.of(), bench.asked);
    }

    private static String call(DeskToolbox toolbox, String name, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.tools().stream().filter(tool -> tool.name().equals(name)).findFirst().orElseThrow().handler().call(arguments)).text();
    }
}
