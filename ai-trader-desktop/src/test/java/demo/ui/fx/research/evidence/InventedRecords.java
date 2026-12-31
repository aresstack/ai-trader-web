package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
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
    /** @param ago trading days since the signal */
    private record Happened(String isin, String name, int ago) {
    }

    static final LocalDate TODAY = LocalDate.of(2026, 12, 29);
    static final Situation AMERICA = new Situation(Situation.Market.US, null, null);

    private final List<EvidenceSubject> subjects = new ArrayList<>();
    private final Map<String, EvidenceReport> reports = new HashMap<>();
    final List<SignalDay> signals = new ArrayList<>();
    final Map<String, Situation> situations = new HashMap<>();
    final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** What has been asked about single cases. */
    final List<String> asked = new CopyOnWriteArrayList<>();
    private final Map<String, List<Happened>> cases = new HashMap<>();
    /** Older cases of all shares that are counted, but not told. */
    int more;
    volatile boolean current = true;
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

    /** What became of the signal at a share that gave it so many trading days ago; days are counted without holidays. */
    InventedRecords happened(String isin, String name, String signal, int ago) {
        cases.computeIfAbsent(signal, none -> new ArrayList<>()).add(new Happened(isin, name, ago));
        return this;
    }

    private static PastCase of(Happened one, int days) {
        LocalDate day = TODAY;
        for (int left = one.ago(); left > 0; ) {
            day = day.minusDays(1);
            if (day.getDayOfWeek().getValue() < 6) left--;
        }
        int passed = Math.min(one.ago(), days);
        double move = one.ago() % 2 == 0 ? 0.4 * passed : -0.3 * passed;
        List<Double> closes = new ArrayList<>();
        for (int i = 0; i <= 20; i++) closes.add(110.0 - i * 0.5 + i % 3);
        for (int i = 1; i <= passed; i++) closes.add(closes.get(20) * (1 + move / 100 * i / passed));
        return new PastCase(one.isin(), one.name(), Situation.Market.US, day, passed, passed == 0 ? null : move, passed < days ? null : move * 9, closes, 20);
    }

    /** As the measurement tells it: of one share every case, of all of them the finished ones, the newest first. */
    @Override public PastCases past(String subjectId, Situation situation, String isin, int days) {
        asked.add(subjectId + " " + situation.text() + " " + isin + " " + days);
        if (!current) return PastCases.none(days);
        List<PastCase> found = cases.getOrDefault(subjectId, List.of()).stream().filter(one -> isin.isEmpty() ? one.ago() >= days : one.isin().equals(isin))
                .sorted(java.util.Comparator.comparingInt(Happened::ago)).map(one -> of(one, days)).toList();
        List<PastCase> finished = found.stream().filter(one -> one.passed() == days).toList();
        int higher = (int) finished.stream().filter(one -> one.move() > 0).count();
        return new PastCases(days, finished.size() + (isin.isEmpty() ? more : 0), higher, finished.size() - higher, isin.isEmpty() ? Double.NaN : 52, isin.isEmpty() ? Double.NaN : 47, found);
    }

    @Override public boolean current() {
        return current;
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
