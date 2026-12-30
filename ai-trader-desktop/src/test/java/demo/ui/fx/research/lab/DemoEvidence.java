package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** A finished measurement with invented figures: two signals on German shares, one of them given yesterday by one share. */
final class DemoEvidence implements Evidence {
    private static final EvidenceSubject HAMMER = new EvidenceSubject(EvidenceIds.pattern("hammer"), EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER, "Langer Docht nach unten.");
    private static final EvidenceSubject DOJI = new EvidenceSubject(EvidenceIds.pattern("doji"), EvidenceFamily.CANDLE_PATTERN, "Doji", Expectation.OPEN, "");
    private static final Situation MEASURED = new Situation(Situation.Market.GERMANY, Situation.Trend.ANY, Situation.Phase.ANY);

    private final String isin;
    private final LocalDate today;
    boolean done = true;

    DemoEvidence(String isin, LocalDate today) {
        this.isin = isin;
        this.today = today;
    }

    @Override public List<EvidenceSubject> subjects() {
        return List.of(HAMMER, DOJI);
    }

    @Override public Optional<EvidenceReport> report(String subject, Situation situation) {
        if (!situation.equals(MEASURED)) return Optional.empty();
        return Optional.of(subject.equals(HAMMER.id())
                ? new EvidenceReport(HAMMER, situation, 40, today.minusYears(10), today.minusYears(3), today.minusDays(1), 0.7,
                        List.of(outcome(10, 214, 1.1, 0.6, Verdict.BETTER), outcome(5, 214, 0.4, 0.3, Verdict.NO_DIFFERENCE)))
                : new EvidenceReport(DOJI, situation, 40, today.minusYears(10), today.minusYears(3), today.minusDays(1), 0.7,
                        List.of(outcome(10, 900, 0.5, 0.5, Verdict.NO_DIFFERENCE))));
    }

    private static Outcome outcome(int days, int cases, double mean, double usual, Verdict verdict) {
        return new Outcome(days, cases, cases / 2, mean, mean, 54, usual, 52, mean - usual - 0.3, mean - usual + 0.3, usual, cases / 3, mean - usual, verdict);
    }

    @Override public Situation situation(String share) {
        return share.equals(isin) ? new Situation(Situation.Market.GERMANY, Situation.Trend.UP, Situation.Phase.MIXED) : Situation.ANY;
    }

    @Override public List<SignalDay> signals(String share, int days) {
        return share.equals(isin) ? List.of(new SignalDay(isin, "Demo Bank AG", Situation.Market.GERMANY, HAMMER.id(), today.minusDays(1))) : List.of();
    }

    @Override public List<SignalDay> signals(Situation.Market market, int days) {
        return signals(isin, days);
    }

    @Override public EvidenceStatus status() {
        return done ? new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 40, today.minusDays(1), Instant.EPOCH, "")
                : new EvidenceStatus(EvidenceStatus.State.MEASURING, 3, 40, 0, null, null, "");
    }

    @Override public Subscription observe(Runnable changed) {
        return () -> { };
    }
}
