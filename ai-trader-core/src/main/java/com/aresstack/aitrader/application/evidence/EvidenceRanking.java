package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * All measured signals side by side, in one situation and after one number of trading days: first those after which the
 * price did measurably better than usual, then those after which it did worse, then the many that showed no difference, and
 * at the end those with too few cases.
 *
 * <p>Better and worse are ordered by the part of the difference that is certain and not by the average, which would put
 * rare signals with a few lucky cases at the top. Among the others there is nothing to rank; they keep the order of the
 * catalogue.
 *
 * @param rows every signal of the wanted kinds, each once
 */
public record EvidenceRanking(Situation situation, int days, List<Row> rows) {
    /**
     * One signal and what came of it.
     *
     * @param report  empty when the signal did not occur in this situation, or nothing is measured yet
     * @param outcome the one after the wanted number of days
     */
    public record Row(EvidenceSubject subject, Optional<EvidenceReport> report, Optional<Outcome> outcome) {
        public Row {
            Objects.requireNonNull(subject, "subject");
            if (report.isEmpty() && outcome.isPresent()) throw new IllegalArgumentException("an outcome belongs to a report");
        }

        public Verdict verdict() {
            return outcome.map(Outcome::verdict).orElse(Verdict.TOO_FEW);
        }

        public int cases() {
            return outcome.map(Outcome::cases).orElse(0);
        }

        /** Whether the price did something else than usual, for better or worse, and the check confirmed it. */
        public boolean measurable() {
            return verdict() == Verdict.BETTER || verdict() == Verdict.WORSE;
        }

        /** The part of a measurable difference that is certain, in points; 0 for all others. */
        private double certain() {
            return switch (verdict()) {
                case BETTER -> outcome.orElseThrow().low();
                case WORSE -> -outcome.orElseThrow().high();
                case NO_DIFFERENCE, TOO_FEW -> 0;
            };
        }
    }

    public EvidenceRanking {
        rows = List.copyOf(rows);
    }

    /** @param families the kinds of signal that are wanted; none means all */
    public static EvidenceRanking of(Evidence evidence, Situation situation, int days, Set<EvidenceFamily> families) {
        return of(evidence, situation, days, families, subject -> true, subject -> evidence.report(subject.id(), situation));
    }

    /**
     * Only these signals, e.g. what one share shows at the moment, each measured in the situation or, where it has too few
     * cases there, in the next wider one that has enough. The report of a row says which one that is.
     */
    public static EvidenceRanking given(Evidence evidence, Set<String> given, Situation situation, int days, Set<EvidenceFamily> families) {
        return of(evidence, situation, days, families, subject -> given.contains(subject.id()), subject -> evidence.closest(subject.id(), situation));
    }

    private static EvidenceRanking of(Evidence evidence, Situation situation, int days, Set<EvidenceFamily> families, Predicate<EvidenceSubject> wanted,
                                      Function<EvidenceSubject, Optional<EvidenceReport>> record) {
        List<Row> rows = new ArrayList<>();
        for (EvidenceSubject subject : evidence.subjects()) {
            if (!families.isEmpty() && !families.contains(subject.family()) || !wanted.test(subject)) continue;
            Optional<EvidenceReport> report = record.apply(subject);
            rows.add(new Row(subject, report, report.flatMap(found -> found.after(days))));
        }
        // The sort is stable: what is equal keeps the order of the catalogue.
        rows.sort(Comparator.comparing(Row::verdict).thenComparing(Comparator.comparingDouble(Row::certain).reversed()));
        return new EvidenceRanking(situation, days, rows);
    }

    public List<Row> rows(Verdict verdict) {
        return rows.stream().filter(row -> row.verdict() == verdict).toList();
    }

    public int count(Verdict verdict) {
        return rows(verdict).size();
    }
}
