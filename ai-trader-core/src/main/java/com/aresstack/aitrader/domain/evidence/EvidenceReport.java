package com.aresstack.aitrader.domain.evidence;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The measured track record of one signal in one situation.
 *
 * @param securities number of shares the measurement covers
 * @param from       first measured day
 * @param checkFrom  first day of the later period that only checks what the earlier one showed
 * @param to         last measured day
 * @param costs      assumed costs of buying and selling together, in percent of the amount
 * @param outcomes   one per number of trading days, shortest first
 */
public record EvidenceReport(EvidenceSubject subject, Situation situation, int securities, LocalDate from, LocalDate checkFrom,
                             LocalDate to, double costs, List<Outcome> outcomes) {
    /** After so many trading days it is looked what became of the price, shortest first. */
    public static final List<Integer> HOLDING_DAYS = List.of(1, 5, 10, 20, 60);
    /** The number of trading days a single figure refers to when only one fits. */
    public static final int HEADLINE_DAYS = 10;

    public EvidenceReport {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(situation, "situation");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(checkFrom, "checkFrom");
        Objects.requireNonNull(to, "to");
        outcomes = outcomes.stream().sorted(Comparator.comparingInt(Outcome::days)).toList();
        if (outcomes.isEmpty()) throw new IllegalArgumentException("a report needs at least one outcome");
    }

    public Optional<Outcome> after(int days) {
        return outcomes.stream().filter(outcome -> outcome.days() == days).findFirst();
    }

    /** The outcome after {@link #HEADLINE_DAYS} trading days, or the first one when that was not measured. */
    public Outcome headline() {
        return after(HEADLINE_DAYS).orElse(outcomes.get(0));
    }

    /** What was left on average after buying and selling. */
    public double afterCosts(Outcome outcome) {
        return outcome.mean() - costs;
    }
}
