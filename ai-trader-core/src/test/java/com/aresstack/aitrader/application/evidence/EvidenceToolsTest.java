package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceToolsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    private static final Situation DOWN = new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.FALLING);

    private final List<EvidenceSubject> subjects = List.of(
            subject("pullback/day-loss-3", EvidenceFamily.PULLBACK, "Tagesverlust von mindestens 3 %", Expectation.HIGHER),
            subject("pullback/day-loss-5", EvidenceFamily.PULLBACK, "Tagesverlust von mindestens 5 %", Expectation.HIGHER),
            subject("pattern/double-bottom", EvidenceFamily.CHART_PATTERN, "Doppelboden erkannt", Expectation.HIGHER),
            subject("pattern/double-bottom/breakout", EvidenceFamily.CHART_PATTERN, "Doppelboden bestätigt", Expectation.HIGHER),
            subject("pattern/hammer", EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER),
            subject("pattern/inverted-hammer", EvidenceFamily.CANDLE_PATTERN, "Umgekehrter Hammer", Expectation.HIGHER),
            subject("indicator/rsi/down", EvidenceFamily.INDICATOR, "RSI fällt unter 30 (überverkauft)", Expectation.HIGHER),
            subject("indicator/sma-50/up", EvidenceFamily.INDICATOR, "Kurs steigt über den 50-Tage-Durchschnitt", Expectation.HIGHER));
    private final Map<String, EvidenceReport> reports = new HashMap<>();
    private final List<SignalDay> signals = new ArrayList<>();
    private final DeskToolbox toolbox = new DeskToolbox();
    private boolean paused, current = true;

    EvidenceToolsTest() {
        add("pattern/hammer", Situation.ANY, 1.1, 0.6, Verdict.NO_DIFFERENCE);
        add("pullback/day-loss-5", Situation.ANY, 2.4, 0.5, Verdict.BETTER);
        add("pullback/day-loss-5", DOWN, 3.9, 0.5, Verdict.TOO_FEW);
        add("indicator/rsi/down", Situation.ANY, -0.9, 0.5, Verdict.WORSE);
        signals.add(new SignalDay("DEMO1", "Beispiel Eins", Situation.Market.US, "pattern/hammer", TODAY));
        signals.add(new SignalDay("DEMO1", "Beispiel Eins", Situation.Market.US, "pullback/day-loss-5", TODAY.minusDays(1)));
        EvidenceTools.register(toolbox, evidence(), new ShareReading.Reader() {
            @Override public ShareReading read(String security, int days) {
                if (!security.equals("DEMO1")) throw new IllegalArgumentException("Zu „" + security + "“ finde ich keine Aktie.");
                return new ShareReading("DEMO1", "Beispiel Eins", DOWN, TODAY, signals);
            }

            @Override public PastCases past(String security, String subjectId, Situation situation, int days) {
                return !subjectId.equals("pattern/hammer") ? PastCases.none(days) : new PastCases(days, 7, 5, 2, 52, 47, List.of(
                        caseOf("DEMO1", 0, days, null, null), caseOf("DEMO1", 4, days, -1.26, null), caseOf("DEMO1", days, days, 4.2, 31.4)));
            }
        });
    }

    private static PastCase caseOf(String isin, int passed, int days, Double move, Double warrant) {
        return new PastCase(isin, "Beispiel " + (isin.equals("DEMO1") ? "Eins" : "Zwei"), Situation.Market.US, TODAY.minusDays(passed), Math.min(passed, days), move, warrant, List.of(10.0, 11.0), 0);
    }

    private static EvidenceSubject subject(String id, EvidenceFamily family, String label, Expectation expectation) {
        return new EvidenceSubject(id, family, label, expectation, "Eine Regel.");
    }

    private void add(String id, Situation situation, double mean, double usual, Verdict verdict) {
        EvidenceSubject subject = subjects.stream().filter(one -> one.id().equals(id)).findFirst().orElseThrow();
        List<Outcome> outcomes = new ArrayList<>();
        for (int days : new int[] {1, 5, 10, 20, 60}) {
            Outcome share = new Outcome(days, 214, 180, mean, mean, 54, usual, 52, mean - usual - 0.4, mean - usual + 0.4, 0.4, 70, 0.4, verdict);
            outcomes.add(id.startsWith("pullback/") ? share.with(new WarrantOutcome(210, 5 * mean - 4.2, 47, 5 * usual - 4.2, 41)) : share);
        }
        reports.put(id + situation, new EvidenceReport(subject, situation, 512, TODAY.minusYears(9), TODAY.minusYears(3), TODAY, 0.7, outcomes));
    }

    private Evidence evidence() {
        return new Evidence() {
            @Override public List<EvidenceSubject> subjects() {
                return subjects;
            }

            @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
                return Optional.ofNullable(reports.get(subjectId + situation));
            }

            @Override public Situation situation(String isin) {
                return DOWN;
            }

            @Override public List<SignalDay> signals(String isin, int tradingDays) {
                return signals;
            }

            @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
                return market == Situation.Market.GERMANY ? List.of() : signals;
            }

            @Override public PastCases past(String subjectId, Situation situation, String isin, int days) {
                assertEquals("", isin, "a single share is asked of the reader, who also knows the ones that are not measured");
                return subjectId.equals("pattern/hammer") && current ? new PastCases(days, 30, 16, 14, Double.NaN, Double.NaN,
                        IntStream.range(0, 30).mapToObj(i -> caseOf("DEMO2", days + i, days, 1.0 + i, -3.0)).toList()) : PastCases.none(days);
            }

            @Override public boolean current() {
                return current;
            }

            @Override public EvidenceStatus status() {
                return new EvidenceStatus(paused ? EvidenceStatus.State.PAUSED : EvidenceStatus.State.READY, 0, 0, 512, TODAY,
                        Instant.parse("2026-12-30T04:00:00Z"), "");
            }

            @Override public void pause() {
                paused = true;
            }

            @Override public void resume() {
                paused = false;
            }

            @Override public Subscription observe(Runnable changed) {
                return () -> { };
            }
        };
    }

    private String call(String tool, Map<String, Object> arguments) throws Exception {
        return ((com.aresstack.aitrader.application.tools.DeskToolResult.Text) toolbox.find(tool).orElseThrow().handler().call(arguments)).text();
    }

    private List<String> find(String text) {
        return EvidenceSearch.find(subjects, text).stream().map(EvidenceSubject::id).toList();
    }

    @Test void aSignalIsFoundByWhatPeopleCallIt() {
        assertEquals(List.of("pattern/hammer"), find("hammer"));
        assertEquals(List.of("indicator/rsi/down"), find("RSI unter 30"));
        assertEquals(List.of("pullback/day-loss-5"), find("5 % Tagesverlust"));
        assertEquals(List.of("pattern/double-bottom", "pattern/double-bottom/breakout"), find("double bottom"));
        assertEquals(List.of("pattern/double-bottom/breakout"), find("bestätigter Doppelboden"));
        assertEquals(List.of("pattern/inverted-hammer"), find("umgekehrter hammer"));
        assertEquals(List.of(), find("Kopf-Schulter"));
        assertEquals(List.of(), find(""));
    }

    @Test void theAnswerNamesCasesTheUsualFigureAndTheLimits() throws Exception {
        String answer = call("evidence_ask", Map.of("signal", "Hammer"));
        assertTrue(answer.contains("nach 10 Handelstagen: 214 Fälle an 180 Tagen"), answer);
        assertTrue(answer.contains("vergleichbare Aktien +0,6 %"), answer);
        assertTrue(answer.contains("Nicht wegen dieses Signals"), answer);
        assertTrue(answer.contains(EvidenceText.LIMITS), answer);
        assertFalse(answer.contains("nächstweitere"), answer);
    }

    @Test void aShareIsAnsweredForTheSituationItIsIn() throws Exception {
        String answer = call("evidence_ask", Map.of("signal", "Tagesverlust 5", "security", "DEMO1"));
        assertTrue(answer.startsWith("Beispiel Eins ist gerade: US-Aktien im Abwärtstrend bei fallendem Gesamtmarkt."), answer);
        // Too few cases in exactly this situation, so the wider one answers and says so.
        assertTrue(answer.contains("daher die nächstweitere"), answer);
        assertTrue(answer.contains("In der Vergangenheit ja."), answer);
    }

    @Test void whoTradesWarrantsReadsWhatOneHadBroughtAndHowThatWasReckoned() throws Exception {
        String answer = call("evidence_ask", Map.of("signal", "Tagesverlust 5"));
        assertTrue(answer.contains("Mit einem Optionsschein waren es nach zehn Handelstagen im Mittel +8 %, 47 % der Käufe endeten mit Gewinn, sonst 41 %."), answer);
        assertTrue(answer.contains("| mit Optionsschein im Mittel +8 %, sonst −2 %, Gewinn in 47 %, sonst 41 %"), answer);
        assertEquals(answer.indexOf(EvidenceText.WARRANT), answer.lastIndexOf(EvidenceText.WARRANT));
        assertTrue(answer.contains(EvidenceText.WARRANT), answer);
        assertTrue(call("evidence_ranking", Map.of()).contains(EvidenceText.WARRANT));
        assertFalse(call("evidence_ask", Map.of("signal", "Hammer")).contains("Optionsschein"), "nothing was reckoned there");
    }

    @Test void singleCasesAreToldForOneShareAndForAllOfThem() throws Exception {
        String share = call("evidence_cases", Map.of("signal", "Hammer", "security", "DEMO1", "trend", "down"));
        assertTrue(share.startsWith("Beispiel Eins (DEMO1) im Abwärtstrend\nHammer (steigende Kurse) [pattern/hammer]: 3 Fälle. "
                + "Nach 10 Tagen stand der Kurs in 5 von 7 Fällen höher, üblich wären 4.\n"
                + "  29.12.2026: vom neuesten Handelstag\n  25.12.2026: bisher −1,3 % nach 4 von 10 Tagen\n  19.12.2026: +4,2 %, mit einem Optionsschein +31 %\n"), share);
        String all = call("evidence_cases", Map.of("signal", "Hammer", "days", 5));
        assertTrue(all.startsWith("alle gemessenen Aktien\nHammer (steigende Kurse) [pattern/hammer]: die neuesten Fälle, jeweils nach fünf Handelstagen:\n"), all);
        assertTrue(all.contains("  24.12.2026 Beispiel Zwei (DEMO2): +1,0 %, mit einem Optionsschein −3 %\n"), all);
        assertTrue(all.contains("  und 5 ältere\n"), all);
        assertTrue(call("evidence_cases", Map.of("signal", "Tagesverlust 5")).contains("kein Fall gefunden."));
        current = false;
        assertTrue(call("evidence_cases", Map.of("signal", "Hammer")).contains("neu gemessen"));
        assertThrows(IllegalArgumentException.class, () -> call("evidence_cases", Map.of("signal", "Hammer", "days", 7)));
    }

    @Test void anUnclearNameIsAskedBack() {
        IllegalArgumentException unclear = assertThrows(IllegalArgumentException.class, () -> call("evidence_ask", Map.of("signal", "Hammerschlag Doppelboden")));
        assertTrue(unclear.getMessage().contains("Ähnlich sind"), unclear.getMessage());
        assertThrows(IllegalArgumentException.class, () -> call("evidence_ask", Map.of("signal", "xyz")));
        assertThrows(IllegalArgumentException.class, () -> call("evidence_ask", Map.of("signal", "Hammer", "market", "mars")));
    }

    @Test void theRankingShowsOnlyWhatIsMeasurableAndCountsTheRest() throws Exception {
        String answer = call("evidence_ranking", Map.of());
        assertTrue(answer.contains("8 Signale geprüft, 1 mit messbarem Vorteil, 1 mit messbarem Nachteil, 1 ohne messbaren Unterschied, 5 mit zu wenigen Fällen"), answer);
        assertTrue(answer.indexOf("Tagesverlust von mindestens 5 %") < answer.indexOf("RSI fällt unter 30"), answer);
        assertFalse(answer.contains("Hammer"), answer);
        assertThrows(IllegalArgumentException.class, () -> call("evidence_ranking", Map.of("days", 7)));
        assertTrue(call("evidence_ranking", Map.of("family", "indicator")).contains("2 Signale geprüft"));
    }

    @Test void theSignalsOfAShareStartWithTheMeasurableOnes() throws Exception {
        String answer = call("evidence_share", Map.of("security", "DEMO1"));
        assertTrue(answer.contains("2 Signale, davon 1 mit messbarem Unterschied"), answer);
        assertTrue(answer.indexOf("Tagesverlust") < answer.indexOf("Hammer"), answer);
        assertThrows(IllegalArgumentException.class, () -> call("evidence_share", Map.of("security", "Unbekannt")));
    }

    @Test void theSharesWithASignalAreListed() throws Exception {
        String answer = call("evidence_found", Map.of("signal", "Hammer", "market", "us"));
        assertTrue(answer.contains("Hammer, US-Aktien: 1 Treffer"), answer);
        assertTrue(answer.contains("29.12.2026 Beispiel Eins (DEMO1)"), answer);
        assertTrue(call("evidence_found", Map.of("signal", "Hammer", "market", "de")).contains("keine Aktie"));
    }

    @Test void theStateIsReadable() throws Exception {
        assertTrue(call("evidence_status", Map.of()).startsWith("Stand der Messung: Gemessen. Ergebnisse vom "));
    }

    @Test void anAdvisorStopsTheMeasurementAndLetsItGoOn() throws Exception {
        assertTrue(call("evidence_pause", Map.of()).startsWith("Stand der Messung: Angehalten."));
        assertTrue(paused);
        assertTrue(call("evidence_pause", Map.of("resume", true)).startsWith("Stand der Messung: Gemessen."));
        assertFalse(paused);
    }
}
