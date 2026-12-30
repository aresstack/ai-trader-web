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
 * @param error       standard error of that mean in percentage points: how far chance alone moves it
 * @param usual       mean result of buying the same shares on any day with a stop and a target as far away, after costs,
 *                    in percent; {@code null} when not measured
 * @param securities  how many securities the cases come from
 * @param rule        what was measured, in a few words, e.g. "Rücksetzer im Aufwärtstrend"
 */
public record TrackRecord(int cases, int hits, int gains, double mean, double error, Double usual, int securities, LocalDate from, LocalDate to, String rule) {
    /** Below this number of cases no rate is stated. */
    public static final int ENOUGH = 30;

    public TrackRecord {
        if (cases < 0 || hits < 0 || hits > cases || gains < 0 || gains > cases) throw new IllegalArgumentException("Impossible case numbers.");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        error = Double.isNaN(error) ? 0 : Math.abs(error);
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

    /** Whether the rule made money and did so by more than chance explains. */
    public boolean proven() {
        return proven(2);
    }

    /** @param errors by how many standard errors the rule has to beat the usual; more when many rules were tried */
    public boolean proven(double errors) {
        return enough() && mean > 0 && advantage() > 0 && advantage() >= errors * error;
    }

    /** How far the advantage, or the disadvantage, can be told from chance: 0 not at all, 1 clearly. */
    public double certainty() {
        if (!enough()) return 0;
        return error == 0 ? 1 : Math.min(1, Math.abs(advantage()) / (2 * error));
    }
}
