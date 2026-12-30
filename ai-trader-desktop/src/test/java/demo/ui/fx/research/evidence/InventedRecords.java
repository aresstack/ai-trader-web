package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** A handful of signals with invented track records, and shares that show them. */
final class InventedRecords implements Evidence {
    static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    static final Situation AMERICA = new Situation(Situation.Market.US, null, null);

    private final List<EvidenceSubject> subjects = new ArrayList<>();
    private final Map<String, EvidenceReport> reports = new HashMap<>();
    final List<SignalDay> signals = new ArrayList<>();
    final Map<String, Situation> situations = new HashMap<>();
    final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    Situation.Phase phase = Situation.Phase.FALLING;
    EvidenceStatus status = new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 512, TODAY, Instant.parse("2026-12-30T05:00:00Z"), "");

    InventedRecords subject(String id, EvidenceFamily family, String label, Expectation expectation) {
        subjects.add(new EvidenceSubject(id, family, label, expectation, "So ist „" + label + "“ hier festgelegt."));
        return this;
    }

    /**
     * What came of a signal after every number of days.
     *
     * @param advantage points above the usual move after ten days; the longer the more
     * @param warrant   what a warrant had made of it after ten days in percent
     */
    InventedRecords record(String id, Situation situation, int cases, Verdict verdict, double advantage, double warrant) {
        List<Outcome> outcomes = new ArrayList<>();
        for (int days : EvidenceReport.HOLDING_DAYS) {
            double share = Math.sqrt(days / 10.0), usual = 0.6 * share, more = advantage * share;
            Outcome outcome = new Outcome(days, cases, cases, usual + more, usual + more, 52 + 2 * more, usual, 52, more - 0.4, more + 0.4, 0.5, cases / 3, more,
                    cases < Outcome.FEWEST_CASES ? Verdict.TOO_FEW : days == 1 ? Verdict.NO_DIFFERENCE : verdict);
            outcomes.add(outcome.with(new WarrantOutcome(cases, warrant * share, 44, -2 * share, 41)));
        }
        reports.put(id + situation, new EvidenceReport(subject(id).orElseThrow(), situation, 512, LocalDate.of(2016, 12, 1), LocalDate.of(2023, 8, 1), TODAY, 0.7, outcomes));
        return this;
    }

    InventedRecords shows(String isin, String name, String signal, LocalDate day) {
        signals.add(new SignalDay(isin, name, Situation.Market.US, signal, day));
        return this;
    }

    void state(EvidenceStatus next) {
        status = next;
        listeners.forEach(Runnable::run);
    }

    @Override public void pause() {
        state(new EvidenceStatus(EvidenceStatus.State.PAUSED, status.done(), status.total(), status.securities(), status.newestDay(), status.measuredAt(), "Die Messung ist angehalten."));
    }

    @Override public void resume() {
        state(new EvidenceStatus(EvidenceStatus.State.MEASURING, status.done(), status.total(), status.securities(), status.newestDay(), status.measuredAt(), ""));
    }

    @Override public List<EvidenceSubject> subjects() {
        return List.copyOf(subjects);
    }

    @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
        return Optional.ofNullable(reports.get(subjectId + situation));
    }

    @Override public Situation situation(String isin) {
        return situations.getOrDefault(isin, Situation.ANY);
    }

    @Override public Situation.Phase phase(Situation.Market market) {
        return phase;
    }

    @Override public List<SignalDay> signals(String isin, int tradingDays) {
        return within(tradingDays).filter(signal -> signal.isin().equals(isin)).toList();
    }

    @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
        return within(tradingDays).filter(signal -> market == Situation.Market.ANY || signal.market() == market).toList();
    }

    /** Trading days are counted without holidays, which is good enough for a few of them. */
    private java.util.stream.Stream<SignalDay> within(int tradingDays) {
        LocalDate first = TODAY;
        for (int left = tradingDays - 1; left > 0; ) {
            first = first.minusDays(1);
            if (first.getDayOfWeek().getValue() < 6) left--;
        }
        LocalDate from = first;
        return signals.stream().filter(signal -> !signal.day().isBefore(from)).sorted((one, other) -> other.day().compareTo(one.day()));
    }

    @Override public EvidenceStatus status() {
        return status;
    }

    @Override public Subscription observe(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }
}
