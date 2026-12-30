package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Chart patterns, candles, indicator signals and strategies, as far as they were worth something: only a signal after
 * which prices did measurably better than comparable shares is a reason, one after which they did worse is an objection,
 * and all the others say nothing. The figures are those of the window "Belege".
 */
public final class SignalSource implements IdeaSource {
    public static final String ID = "signal";
    /** A signal of the last closes can still be followed. */
    private static final int FRESH = 3;
    /** The half width of the range that holds the truth with 95 % certainty, in standard errors. */
    private static final double RANGE = 1.96;
    /** So many further signals are named, the others are counted. */
    private static final int MOST_NAMED = 3;

    private record Judged(SignalDay signal, EvidenceReport report) {
        Outcome outcome() {
            return report.headline();
        }

        double left() {
            return report.afterCosts(outcome());
        }
    }

    /**
     * What a measurement has to say to the ideas, to tell whether another one says anything new.
     *
     * @param cases   behind all signals together
     * @param signals those of the last closes
     */
    public record Reading(long cases, Set<SignalDay> signals) {
        public static Reading of(Evidence measured) {
            Set<SignalDay> signals = new LinkedHashSet<>();
            for (Situation.Market market : Situation.Market.values()) if (market != Situation.Market.ANY) signals.addAll(measured.signals(market, FRESH));
            return new Reading(measured.subjects().stream().flatMap(subject -> measured.report(subject.id(), Situation.ANY).stream())
                    .mapToLong(report -> report.headline().cases()).sum(), signals);
        }

        /** Whether the next one has other signals, or rests on half as many cases again. Fewer only move a rate a little and can wait. */
        public boolean outdatedBy(Reading next) {
            return !signals.equals(next.signals) || next.cases >= cases + Math.max(1, cases / 2);
        }
    }

    private final Supplier<Evidence> evidence;
    private volatile long cases;

    /** @param evidence asked anew for every run; {@link Evidence#none()} where nothing is measured */
    public SignalSource(Supplier<Evidence> evidence) {
        this.evidence = evidence;
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Gemessene Signale";
    }

    @Override public String description() {
        return "Chartmuster, Kerzen, Indikatoren und Strategien, nach denen Aktien früher messbar besser liefen als vergleichbare andere.";
    }

    @Override public long basis() {
        return cases;
    }

    @Override public Search begin(IdeaRun run) {
        Evidence measured = evidence.get();
        if (!measured.subjects().isEmpty() && !measured.status().hasResults()) {
            run.note().accept("Muster und Signale werden noch an früheren Kursen gemessen, sie fehlen dieses Mal.");
        }
        Reading reading = Reading.of(measured);
        cases = reading.cases();
        Map<String, List<SignalDay>> signals = new HashMap<>();
        for (SignalDay signal : reading.signals()) signals.computeIfAbsent(signal.isin(), key -> new ArrayList<>()).add(signal);
        List<Candidate> found = new ArrayList<>();
        return new Search() {
            @Override public void look(IdeaStock stock) {
                List<SignalDay> mine = signals.getOrDefault(stock.security().isin(), List.of());
                if (!mine.isEmpty()) judge(measured, stock, mine, run, found);
            }

            @Override public List<Candidate> finish() {
                return found;
            }
        };
    }

    private static void judge(Evidence measured, IdeaStock stock, List<SignalDay> signals, IdeaRun run, List<Candidate> found) {
        Situation situation = measured.situation(stock.security().isin());
        Map<String, SignalDay> newest = new LinkedHashMap<>();
        for (SignalDay signal : signals) newest.merge(signal.subject(), signal, (one, other) -> other.day().isAfter(one.day()) ? other : one);
        List<Judged> better = new ArrayList<>(), worse = new ArrayList<>();
        for (SignalDay signal : newest.values()) {
            EvidenceReport report = measured.closest(signal.subject(), situation).orElse(null);
            if (report == null) continue;
            Judged judged = new Judged(signal, report);
            if (judged.outcome().verdict() == Verdict.BETTER && judged.left() > 0) better.add(judged);
            else if (judged.outcome().verdict() == Verdict.WORSE) worse.add(judged);
        }
        if (better.isEmpty() && worse.isEmpty()) return;
        LocalDate today = MarketDays.today(stock.security().market(), run.now());
        // What remains of the advantage with 95 % certainty decides, not the nicest mean.
        better.sort(Comparator.comparingDouble((Judged one) -> one.outcome().low()).reversed());
        Candidate.Builder idea = better.isEmpty() ? Candidate.support(ID, stock.security(), IdeaDirection.RISING)
                : Candidate.lead(ID, stock.security(), IdeaDirection.RISING, Horizon.DAYS).measured(record(better.getFirst().report()));
        worse.sort(Comparator.comparingDouble((Judged one) -> one.outcome().high()));
        told(better, today, true).forEach(idea::because);
        told(worse, today, false).forEach(idea::but);
        found.add(idea.build());
    }

    /**
     * The strongest signal with its figures, and all the others in one sentence: signals of the same days mostly describe the
     * same move, so that together they are one more reason and not several.
     */
    private static List<IdeaReason> told(List<Judged> signals, LocalDate today, boolean better) {
        if (signals.isEmpty()) return List.of();
        Judged first = signals.getFirst();
        TrackRecord record = record(first.report());
        IdeaReason strongest = reason(first, "Signal „" + label(first) + "“ vom " + IdeaText.day(first.signal().day(), today) + ": Danach blieben bisher im Mittel "
                + IdeaText.percent(record.mean()) + ", sonst waren es " + IdeaText.percent(record.usual()) + ".", basis(first), better);
        List<Judged> more = signals.subList(1, signals.size());
        if (more.isEmpty()) return List.of(strongest);
        Judged second = more.getFirst();
        if (more.size() == 1) {
            return List.of(strongest, reason(second, "Dazu kommt das Signal „" + label(second) + "“, danach blieben im Mittel " + IdeaText.percent(second.left()) + ".",
                    basis(second), better));
        }
        int unnamed = more.size() - MOST_NAMED;
        String names = String.join(", ", more.stream().limit(MOST_NAMED).map(one -> "„" + label(one) + "“ (" + IdeaText.percent(one.left()) + ")").toList())
                + (unnamed < 1 ? "" : unnamed == 1 ? " und ein weiteres" : " und " + unnamed + " weitere");
        return List.of(strongest, reason(second, "Dazu kommen " + more.size() + " weitere Signale dieser Tage, nach denen es meist " + (better ? "besser" : "schlechter")
                + " lief als sonst: " + names + ".", "In Klammern, was danach im Mittel blieb. „" + label(second) + "“: " + basis(second), better));
    }

    /** A signal counts by what is left of its advantage, or of its disadvantage, with 95 % certainty. */
    private static IdeaReason reason(Judged one, String text, String basis, boolean better) {
        int points = better ? 14 + (int) Math.round(Math.min(12, one.outcome().low() * 10)) : 5 + (int) Math.round(Math.min(5, -one.outcome().high() * 5));
        return new IdeaReason(ID, ReasonOrigin.CHART, text, basis, points);
    }

    private static String label(Judged one) {
        return one.report().subject().label();
    }

    private static String basis(Judged one) {
        return IdeaText.number(one.outcome().cases(), 0) + " frühere Fälle, jeweils nach " + EvidenceText.tradingDays(one.outcome().days()) + " und nach Kosten, "
                + EvidenceText.basis(one.report()) + ". Zum Vergleich ähnliche Aktien in derselben Zeit.";
    }

    /** The measurement in the form every idea carries. */
    static TrackRecord record(EvidenceReport report) {
        Outcome outcome = report.headline();
        return new TrackRecord(outcome.cases(), null, (int) Math.round(outcome.cases() * outcome.higher() / 100), report.afterCosts(outcome),
                (outcome.high() - outcome.low()) / (2 * RANGE), outcome.usualMean() - report.costs(), outcome.days(), report.securities(), report.from(),
                report.to(), report.subject().label(), outcome.warrantIfEnough().orElse(null));
    }
}
