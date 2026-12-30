package com.aresstack.aitrader.domain.ideas;

import java.time.LocalDate;
import java.util.Objects;

/**
 * What became of the same rule in the past: every earlier day on which it gave a signal, followed to its stop,
 * its target or the end of the holding time. Computed from daily prices, never estimated.
 *
 * @param cases       closed cases
 * @param hits        cases that reached the target before the stop
 * @param gains       cases that ended with a gain, after costs
 * @param mean        mean result per case after costs, in percent
 * @param usual       mean result of buying the same shares on any day and holding as long, after costs, in percent; {@code null} when not measured
 * @param securities  how many securities the cases come from
 * @param rule        what was measured, in a few words, e.g. "Rücksetzer im Aufwärtstrend"
 */
public record TrackRecord(int cases, int hits, int gains, double mean, Double usual, int securities, LocalDate from, LocalDate to, String rule) {
    /** Below this number of cases no rate is stated. */
    public static final int ENOUGH = 30;

    public TrackRecord {
        if (cases < 0 || hits < 0 || hits > cases || gains < 0 || gains > cases) throw new IllegalArgumentException("Impossible case numbers.");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        rule = rule == null ? "" : rule;
    }

    public boolean enough() {
        return cases >= ENOUGH;
    }

    /** Share of the cases that reached the target, in percent. */
    public double hitRate() {
        return cases == 0 ? 0 : hits * 100.0 / cases;
    }

    /** Share of the cases that ended with a gain, in percent. */
    public double gainRate() {
        return cases == 0 ? 0 : gains * 100.0 / cases;
    }

    /** How much better the rule was than buying on any day, in percentage points; the plain mean when that is unknown. */
    public double advantage() {
        return usual == null ? mean : mean - usual;
    }
}
