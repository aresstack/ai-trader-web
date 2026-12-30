package com.aresstack.aitrader.domain.pullback;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A reason with its evidence. Without a report it is not a reason but a guess, so there is always at
 * least one, except for the two that follow from the prices themselves: market and sector.
 *
 * @param sentence what happened in half a sentence, in German; empty when only the headline says it
 * @param reports  the evidence, the best first
 * @param strength 0 to 1: how well time, subject and kind fit the fall; only for ordering
 */
public record PullbackCause(CauseKind kind, String sentence, List<CauseReport> reports, double strength) {
    public PullbackCause {
        Objects.requireNonNull(kind, "kind");
        sentence = sentence == null ? "" : sentence.strip();
        reports = reports == null ? List.of() : List.copyOf(reports);
        strength = Math.max(0, Math.min(1, strength));
        if (reports.isEmpty() && kind != CauseKind.MARKET && kind != CauseKind.SECTOR && kind != CauseKind.SPLIT) {
            throw new IllegalArgumentException("A reason needs a report: " + kind);
        }
    }

    public Optional<CauseReport> report() {
        return reports.stream().findFirst();
    }

    /** What to say about it in one line: the own half sentence, otherwise the headline as it was published. */
    public String text() {
        if (!sentence.isEmpty()) return sentence;
        return report().map(CauseReport::headline).orElse(kind.label());
    }
}
