package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalSourceTest {
    private static final LocalDate YESTERDAY = IdeaFixtures.TODAY.minusDays(1);

    /** Measured by hand: what each signal was worth, and which ones a share gave. */
    private static final class Measured implements Evidence {
        private final Map<String, EvidenceReport> reports = new HashMap<>();
        private final List<SignalDay> days = new ArrayList<>();
        private EvidenceStatus status = new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 38, YESTERDAY, Instant.parse("2026-03-10T05:00:00Z"), "");

        Measured signal(String label, Verdict verdict, double mean, double usual, double range) {
            EvidenceSubject subject = new EvidenceSubject("pattern/" + label, EvidenceFamily.CHART_PATTERN, label, Expectation.HIGHER, "");
            double advantage = mean - usual;
            Outcome outcome = new Outcome(10, verdict == Verdict.TOO_FEW ? 7 : 214, 180, mean, mean, 54, usual, 52, advantage - range, advantage + range, usual, 60, advantage, verdict);
            reports.put(subject.id(), new EvidenceReport(subject, new Situation(Situation.Market.GERMANY, Situation.Trend.UP, Situation.Phase.ANY), 38,
                    LocalDate.of(2017, 3, 1), LocalDate.of(2023, 1, 2), LocalDate.of(2026, 3, 1), 0.5, List.of(outcome)));
            days.add(new SignalDay(SourceFixtures.GERMAN.isin(), "", Situation.Market.GERMANY, subject.id(), YESTERDAY));
            return this;
        }

        @Override public List<EvidenceSubject> subjects() {
            return reports.values().stream().map(EvidenceReport::subject).toList();
        }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            return Optional.ofNullable(reports.get(subjectId));
        }

        @Override public Situation situation(String isin) {
            return new Situation(Situation.Market.GERMANY, Situation.Trend.UP, Situation.Phase.RISING);
        }

        @Override public List<SignalDay> signals(String isin, int tradingDays) {
            return days;
        }

        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
            return market == Situation.Market.GERMANY ? days : List.of();
        }

        @Override public EvidenceStatus status() {
            return status;
        }

        @Override public Subscription observe(Runnable changed) {
            return () -> { };
        }
    }

    private static List<Candidate> find(Measured measured) {
        return SourceFixtures.find(new SignalSource(() -> measured), SourceFixtures.stock(SourceFixtures.GERMAN, 101), SourceFixtures.stock(SourceFixtures.AMERICAN, 101));
    }

    @Test void aSignalThatWasBetterThanUsualCarriesAnIdeaWithItsMeasurement() {
        List<Candidate> found = find(new Measured().signal("Doppelboden, Ausbruch", Verdict.BETTER, 1.9, 0.6, 0.8));
        assertEquals(1, found.size(), "die andere Aktie gab kein Signal");
        Candidate idea = found.getFirst();
        assertEquals(Candidate.Role.LEAD, idea.role());
        assertEquals(Horizon.DAYS, idea.horizon());
        assertNull(idea.levels(), "Stopp und Ziel kommen aus dem Kursverlauf");
        assertEquals("Signal „Doppelboden, Ausbruch“ vom 9. März: Danach blieben bisher im Mittel +1,4 %, sonst waren es +0,1 %.",
                idea.reasons().getFirst().text());
        assertEquals("214 frühere Fälle, jeweils nach zehn Handelstagen und nach Kosten, deutsche Aktien im Aufwärtstrend, 38 Werte, 03/2017 bis 03/2026. "
                + "Zum Vergleich ähnliche Aktien in derselben Zeit.", idea.reasons().getFirst().basis());
        assertEquals(19, idea.points(), "gezählt wird, was mit Sicherheit bleibt: 0,5 Punkte");

        TrackRecord record = idea.record();
        assertFalse(record.followed());
        assertTrue(record.proven());
        assertEquals(1.4, record.mean(), 1e-9, "nach Kosten");
        assertEquals(1.3, record.advantage(), 1e-9);
        assertEquals("54 % von 214 Fällen nach 10 Tagen höher, im Mittel +1,4 %", IdeaText.brief(record));
        assertEquals("Dieselbe Regel schlug von 03/2017 bis 03/2026 bei 38 Werten 214-mal an. Nach 10 Handelstagen standen 54 % höher, im Mittel blieben nach Kosten +1,4 %"
                + ", vergleichbare Werte brachten in derselben Zeit +0,1 %. Das ist ein messbarer Vorteil.", IdeaText.sentence(record));
    }

    /** The ideas of the first hours have to prove themselves again when the signals were measured on far more. */
    @Test void itTellsOnHowManyCasesItRests() {
        SignalSource source = new SignalSource(() -> new Measured().signal("Doppelboden", Verdict.BETTER, 1.9, 0.6, 0.8).signal("Hammer", Verdict.NO_DIFFERENCE, 0.7, 0.6, 0.5));
        assertEquals(0, source.basis(), "before the first run nothing was read");
        SourceFixtures.find(source, SourceFixtures.stock(SourceFixtures.GERMAN, 101));
        assertEquals(428, source.basis());
    }

    @Test void aMeasurementSaysWhetherItIsNews() {
        SignalSource.Reading first = SignalSource.Reading.of(new Measured().signal("Doppelboden", Verdict.BETTER, 1.9, 0.6, 0.8));
        assertEquals(214, first.cases());
        assertEquals(1, first.signals().size());
        assertFalse(first.outdatedBy(SignalSource.Reading.of(new Measured().signal("Doppelboden", Verdict.BETTER, 1.7, 0.6, 0.8))), "the same signal on as many cases");
        assertTrue(first.outdatedBy(SignalSource.Reading.of(new Measured().signal("Hammer", Verdict.BETTER, 1.9, 0.6, 0.8))));
        assertTrue(first.outdatedBy(new SignalSource.Reading(321, first.signals())));
        assertFalse(first.outdatedBy(new SignalSource.Reading(320, first.signals())));
        assertFalse(new SignalSource.Reading(0, first.signals()).outdatedBy(new SignalSource.Reading(0, first.signals())));
    }

    @Test void theSurestSignalComesFirst() {
        Candidate idea = find(new Measured().signal("Schwankt stark", Verdict.BETTER, 3.0, 0.5, 2.4).signal("Verlässlich", Verdict.BETTER, 1.6, 0.5, 0.2)).getFirst();
        assertEquals(2, idea.reasons().size());
        assertTrue(idea.reasons().getFirst().text().contains("„Verlässlich“"), idea.reasons().toString());
        assertEquals("Dazu kommt das Signal „Schwankt stark“, danach blieben im Mittel +2,5 %.", idea.reasons().getLast().text());
        assertEquals("Verlässlich", idea.record().rule());
    }

    @Test void manySignalsOfTheSameDaysAreOneMoreReason() {
        Candidate idea = find(new Measured().signal("Eins", Verdict.BETTER, 3.0, 0.5, 0.2).signal("Zwei", Verdict.BETTER, 2.9, 0.5, 0.3).signal("Drei", Verdict.BETTER, 2.8, 0.5, 0.4)
                .signal("Vier", Verdict.BETTER, 2.7, 0.5, 0.5).signal("Fünf", Verdict.BETTER, 2.6, 0.5, 0.6).signal("Sechs", Verdict.BETTER, 2.5, 0.5, 0.7)
                .signal("Schlecht", Verdict.WORSE, -1.2, 0.6, 0.6).signal("Schlechter", Verdict.WORSE, -2.2, 0.6, 0.6).signal("Auch schlecht", Verdict.WORSE, -1.1, 0.6, 0.6)).getFirst();
        assertEquals(2, idea.reasons().size(), idea.reasons().toString());
        assertEquals("Dazu kommen 5 weitere Signale dieser Tage, nach denen es meist besser lief als sonst: „Zwei“ (+2,4 %), „Drei“ (+2,3 %), „Vier“ (+2,2 %) und 2 weitere.",
                idea.reasons().getLast().text());
        assertTrue(idea.objections().getFirst().text().startsWith("Signal „Schlechter“ vom 9. März"), idea.objections().toString());
        assertEquals("Dazu kommen 2 weitere Signale dieser Tage, nach denen es meist schlechter lief als sonst: „Schlecht“ (−1,7 %), „Auch schlecht“ (−1,6 %).",
                idea.objections().getLast().text());
    }

    @Test void aSignalWithoutADifferenceSaysNothing() {
        assertEquals(List.of(), find(new Measured().signal("Hammer", Verdict.NO_DIFFERENCE, 0.7, 0.6, 0.5).signal("Selten", Verdict.TOO_FEW, 9, 0.6, 0.5)));
        assertEquals(List.of(), find(new Measured().signal("Frisst die Kosten auf", Verdict.BETTER, 0.4, 0.1, 0.1)), "nach Kosten bleibt nichts");
    }

    @Test void aSignalThatWasWorseThanUsualIsAnObjection() {
        Candidate warning = find(new Measured().signal("Schulter-Kopf-Schulter", Verdict.WORSE, -1.2, 0.6, 0.6)).getFirst();
        assertEquals(Candidate.Role.SUPPORT, warning.role());
        assertEquals(List.of(), warning.reasons());
        assertTrue(warning.objections().getFirst().text().contains("im Mittel −1,7 %, sonst waren es +0,1 %"), warning.objections().toString());
    }

    @Test void whileNothingIsMeasuredYetTheUserIsTold() {
        Measured measured = new Measured().signal("Hammer", Verdict.BETTER, 2, 0.5, 0.2);
        measured.status = new EvidenceStatus(EvidenceStatus.State.MEASURING, 12, 500, 0, null, null, "");
        measured.days.clear();
        List<String> notes = new ArrayList<>();
        assertEquals(List.of(), SourceFixtures.find(new SignalSource(() -> measured), notes, SourceFixtures.stock(SourceFixtures.GERMAN, 101)));
        assertEquals(List.of("Muster und Signale werden noch an früheren Kursen gemessen, sie fehlen dieses Mal."), notes);
        notes.clear();
        SourceFixtures.find(new SignalSource(Evidence::none), notes, SourceFixtures.stock(SourceFixtures.GERMAN, 101));
        assertEquals(List.of(), notes, "ohne den Dienst gibt es nichts anzukündigen");
    }
}
