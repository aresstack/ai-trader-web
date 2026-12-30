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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceRankingTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    private static final Situation DOWN = new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.ANY);

    private final List<EvidenceSubject> subjects = new ArrayList<>();
    private final Map<String, EvidenceReport> reports = new HashMap<>();
    private final List<SignalDay> signals = new ArrayList<>();
    private final Map<String, Situation> situations = new HashMap<>();
    private final Evidence evidence = new Evidence() {
        @Override public List<EvidenceSubject> subjects() { return subjects; }
        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) { return Optional.ofNullable(reports.get(subjectId + situation)); }
        @Override public Situation situation(String isin) { return situations.getOrDefault(isin, Situation.ANY); }
        @Override public List<SignalDay> signals(String isin, int tradingDays) { return List.of(); }
        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) { return signals; }
        @Override public EvidenceStatus status() { return EvidenceStatus.NOTHING; }
        @Override public Subscription observe(Runnable changed) { return () -> { }; }
    };

    /** @param low lower end of the certain range; the upper one is a point above it */
    private void signal(String id, EvidenceFamily family, Verdict verdict, double mean, double low) {
        EvidenceSubject subject = new EvidenceSubject(id, family, id, Expectation.HIGHER, "");
        subjects.add(subject);
        reports.put(id + Situation.ANY, new EvidenceReport(subject, Situation.ANY, 512, TODAY.minusYears(9), TODAY.minusYears(3), TODAY, 0.7,
                List.of(new Outcome(10, 214, 180, mean, mean, 54, 0.5, 52, low, low + 1, 0.4, 70, 0.4, verdict),
                        new Outcome(20, 200, 170, mean, mean, 54, 0.5, 52, low, low + 1, 0.4, 70, 0.4, Verdict.NO_DIFFERENCE))));
    }

    private List<String> order(int days, EvidenceFamily... families) {
        return EvidenceRanking.of(evidence, Situation.ANY, days, Set.of(families)).rows().stream().map(row -> row.subject().id()).toList();
    }

    @Test void whatIsCertainlyBetterComesFirstAndNotTheLuckyAverage() {
        signal("nothing special", EvidenceFamily.CHART_PATTERN, Verdict.NO_DIFFERENCE, 9, -2);
        signal("few lucky cases", EvidenceFamily.CHART_PATTERN, Verdict.BETTER, 6, 0.1);
        signal("a little worse", EvidenceFamily.INDICATOR, Verdict.WORSE, -0.4, -1.3);
        signal("too few", EvidenceFamily.CHART_PATTERN, Verdict.TOO_FEW, 12, 8);
        signal("much worse", EvidenceFamily.INDICATOR, Verdict.WORSE, -3, -3.5);
        signal("reliable", EvidenceFamily.PULLBACK, Verdict.BETTER, 2, 1.2);
        signal("nothing special either", EvidenceFamily.INDICATOR, Verdict.NO_DIFFERENCE, 20, -1);
        assertEquals(List.of("reliable", "few lucky cases", "much worse", "a little worse", "nothing special", "nothing special either", "too few"), order(10));
        assertEquals(List.of("much worse", "a little worse", "nothing special either"), order(10, EvidenceFamily.INDICATOR));
        // After twenty days nothing is measurable, so there is nothing to rank and the catalogue's order stays.
        assertEquals(subjects.stream().map(EvidenceSubject::id).toList(), order(20));

        EvidenceRanking ranking = EvidenceRanking.of(evidence, Situation.ANY, 10, Set.of());
        assertEquals(List.of(2, 2, 2, 1), List.of(ranking.count(Verdict.BETTER), ranking.count(Verdict.WORSE), ranking.count(Verdict.NO_DIFFERENCE), ranking.count(Verdict.TOO_FEW)));
        assertTrue(ranking.rows().getFirst().measurable());
        assertFalse(ranking.rows().getLast().measurable());
    }

    @Test void aSignalThatDidNotOccurInTheSituationIsStillInTheList() {
        signal("hammer", EvidenceFamily.CANDLE_PATTERN, Verdict.BETTER, 2, 1);
        EvidenceRanking ranking = EvidenceRanking.of(evidence, DOWN, 10, Set.of());
        EvidenceRanking.Row row = ranking.rows().getFirst();
        assertTrue(row.report().isEmpty() && row.outcome().isEmpty());
        assertEquals(Verdict.TOO_FEW, row.verdict());
        assertEquals(0, row.cases());
    }

    @Test void ofTheGivenSignalsEachIsMeasuredWhereItHasEnoughCases() {
        signal("hammer", EvidenceFamily.CANDLE_PATTERN, Verdict.BETTER, 2, 1);
        signal("gap", EvidenceFamily.CHART_PATTERN, Verdict.WORSE, -2, -3);
        signal("cross", EvidenceFamily.INDICATOR, Verdict.BETTER, 3, 2);
        EvidenceRanking ranking = EvidenceRanking.given(evidence, Set.of("gap", "hammer", "unknown"), DOWN, 10, Set.of());
        assertEquals(List.of("hammer", "gap"), ranking.rows().stream().map(row -> row.subject().id()).toList());
        // Nothing is measured in the situation itself, so the report of the next wider one is taken and says so.
        assertEquals(Situation.ANY, ranking.rows().getFirst().report().orElseThrow().situation());
        assertEquals(DOWN, ranking.situation());
        assertEquals(List.of("gap"), EvidenceRanking.given(evidence, Set.of("gap", "hammer"), DOWN, 10, Set.of(EvidenceFamily.CHART_PATTERN)).rows().stream()
                .map(row -> row.subject().id()).toList());
        assertTrue(EvidenceRanking.given(evidence, Set.of(), DOWN, 10, Set.of()).rows().isEmpty(), "none given is none listed");
    }

    @Test void onlySharesThatAreInTheSituationNowCountAsShowingTheSignal() {
        situations.put("DEMO1", new Situation(Situation.Market.US, Situation.Trend.DOWN, Situation.Phase.RISING));
        situations.put("DEMO2", new Situation(Situation.Market.US, Situation.Trend.UP, Situation.Phase.RISING));
        signals.add(new SignalDay("DEMO1", "Beispiel Eins", Situation.Market.US, "hammer", TODAY));
        signals.add(new SignalDay("DEMO2", "Beispiel Zwei", Situation.Market.US, "hammer", TODAY));
        signals.add(new SignalDay("DEMO1", "Beispiel Eins", Situation.Market.US, "hammer", TODAY.minusDays(1)));
        signals.add(new SignalDay("DEMO1", "Beispiel Eins", Situation.Market.US, "gap", TODAY.minusDays(1)));

        assertEquals(List.of("DEMO1", "DEMO2"), evidence.showing("hammer", Situation.ANY, 3).stream().map(SignalDay::isin).toList(), "each share once");
        assertEquals(TODAY, evidence.showing("hammer", Situation.ANY, 3).getFirst().day(), "with its newest day");
        assertEquals(List.of("DEMO1"), evidence.showing("hammer", DOWN, 3).stream().map(SignalDay::isin).toList());
        assertEquals(Set.of("hammer", "gap"), evidence.showing(DOWN, 3).keySet());
        assertTrue(evidence.showing("hammer", new Situation(null, null, Situation.Phase.FALLING), 3).isEmpty(), "nobody is in a falling market now");
        assertTrue(evidence.showing("unknown", Situation.ANY, 3).isEmpty());
        assertEquals(Situation.Phase.ANY, evidence.phase(Situation.Market.US), "nobody has measured it");
    }
}
