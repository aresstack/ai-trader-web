package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceTest {
    private static final EvidenceSubject HAMMER = new EvidenceSubject(EvidenceIds.pattern("hammer"), EvidenceFamily.CANDLE_PATTERN,
            "Hammer", Expectation.HIGHER, "");
    private static final Situation NARROW = new Situation(Situation.Market.GERMANY, Situation.Trend.UP, Situation.Phase.FALLING);

    private final Map<Situation, EvidenceReport> reports = new HashMap<>();
    private final Evidence evidence = new Evidence() {
        @Override public List<EvidenceSubject> subjects() { return List.of(HAMMER); }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            return HAMMER.id().equals(subjectId) ? Optional.ofNullable(reports.get(situation)) : Optional.empty();
        }

        @Override public Situation situation(String isin) { return Situation.ANY; }
        @Override public List<SignalDay> signals(String isin, int tradingDays) { return List.of(); }
        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) { return List.of(); }
        @Override public EvidenceStatus status() { return EvidenceStatus.NOTHING; }
        @Override public Subscription observe(Runnable changed) { return () -> { }; }
    };

    private void measured(Situation situation, int cases, Verdict verdict) {
        reports.put(situation, new EvidenceReport(HAMMER, situation, 40, LocalDate.of(2017, 1, 2), LocalDate.of(2023, 1, 2),
                LocalDate.of(2026, 12, 29), 0.7, List.of(new Outcome(10, cases, cases, 1, 1, 55, 0.5, 52, 0, 1, 0, 1, 0, verdict))));
    }

    @Test
    void theNextWiderSituationAnswersWhenTheExactOneHasTooFewCases() {
        measured(NARROW, 4, Verdict.TOO_FEW);
        measured(new Situation(Situation.Market.GERMANY, Situation.Trend.UP, Situation.Phase.ANY), 11, Verdict.TOO_FEW);
        measured(new Situation(Situation.Market.ANY, Situation.Trend.UP, Situation.Phase.ANY), 300, Verdict.NO_DIFFERENCE);
        measured(Situation.ANY, 900, Verdict.BETTER);
        EvidenceReport found = evidence.closest(HAMMER.id(), NARROW).orElseThrow();
        assertEquals(new Situation(Situation.Market.ANY, Situation.Trend.UP, Situation.Phase.ANY), found.situation());
        assertEquals(300, found.headline().cases());
    }

    @Test
    void withTooFewCasesEverywhereTheWidestIsReturnedSoThatTheNumberCanBeShown() {
        measured(NARROW, 1, Verdict.TOO_FEW);
        measured(Situation.ANY, 7, Verdict.TOO_FEW);
        assertEquals(7, evidence.closest(HAMMER.id(), NARROW).orElseThrow().headline().cases());
        assertTrue(evidence.closest("pattern/unknown", NARROW).isEmpty());
    }

    @Test
    void wideningEndsAtEverythingAndRepeatsNothing() {
        List<Situation> steps = NARROW.widening();
        assertEquals(NARROW, steps.get(0));
        assertEquals(Situation.ANY, steps.get(steps.size() - 1));
        assertEquals(steps.size(), steps.stream().distinct().count());
        assertEquals(List.of(Situation.ANY), Situation.ANY.widening());
        assertEquals("deutsche Aktien im Aufwärtstrend bei fallendem Gesamtmarkt", NARROW.text());
    }

    @Test
    void theStandInAnswersEverythingWithNothing() {
        Evidence none = Evidence.none();
        assertTrue(none.subjects().isEmpty());
        assertTrue(none.closest(HAMMER.id(), NARROW).isEmpty());
        assertEquals(Situation.ANY, none.situation("DEMO00000001"));
        assertFalse(none.status().hasResults());
        none.observe(() -> { }).close();
    }
}
