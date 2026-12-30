package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * What became of the same rule in the past: every earlier day on which it gave a signal, either followed to its
 * stop, its target or the end of the holding time, or looked at again after a fixed number of days. Computed from
 * daily prices, never estimated.
 *
 * @param cases      closed cases
 * @param hits       cases that reached the target before the stop; {@code null} for a fixed number of days
 * @param gains      cases that ended with a gain after costs; for a fixed number of days, cases that stood higher
 * @param mean       mean result per case after costs, in percent
 * @param error      standard error of that mean in percentage points: how far chance alone moves it
 * @param usual      mean result without the signal, after costs, in percent: the same shares bought on any day with a
 *                   stop and a target as far away, or comparable shares over the same days; {@code null} when not measured
 * @param days       trading days after which each case was looked at; 0 when it was followed to stop and target
 * @param securities how many securities the cases come from
 * @param rule       what was measured, in a few words, e.g. "Rücksetzer im Aufwärtstrend"
 * @param warrant    what a {@link TypicalWarrant} on the share had brought instead; {@code null} when not calculated
 */
public record TrackRecord(int cases, Integer hits, int gains, double mean, double error, Double usual, int days, int securities, LocalDate from,
                          LocalDate to, String rule, WarrantOutcome warrant) {
    /** Below this number of cases no rate is stated. */
    public static final int ENOUGH = 30;
    /** That many standard errors leave one chance in twenty for luck. */
    private static final double CLEAR = 1.96;

    public TrackRecord {
        if (cases < 0 || hits != null && (hits < 0 || hits > cases) || gains < 0 || gains > cases) throw new IllegalArgumentException("Impossible case numbers.");
        if (days < 0 || days == 0 && hits == null) throw new IllegalArgumentException("Either followed to the target or a number of days.");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        error = Double.isNaN(error) ? 0 : Math.abs(error);
        rule = rule == null ? "" : rule;
    }

    /** About the share only. */
    public TrackRecord(int cases, Integer hits, int gains, double mean, double error, Double usual, int days, int securities, LocalDate from, LocalDate to, String rule) {
        this(cases, hits, gains, mean, error, usual, days, securities, from, to, rule, null);
    }

    public boolean enough() {
        return cases >= ENOUGH;
    }

    /** What a warrant had brought, where there are enough cases for a statement about it. */
    public Optional<WarrantOutcome> withWarrant() {
        return enough() ? Optional.ofNullable(warrant).filter(one -> one.cases() >= ENOUGH) : Optional.empty();
    }

    /** Whether every case was followed until its stop or its target. */
    public boolean followed() {
        return days == 0;
    }

    /** Share of the cases that reached the target, in percent; 0 for a fixed number of days. */
    public double hitRate() {
        return cases == 0 || hits == null ? 0 : hits * 100.0 / cases;
    }

    /** Share of the cases that ended with a gain, in percent. */
    public double gainRate() {
        return cases == 0 ? 0 : gains * 100.0 / cases;
    }

    /** How much better the rule was than the usual, in percentage points; the plain mean when that is unknown. */
    public double advantage() {
        return usual == null ? mean : mean - usual;
    }

    /** Whether the rule made money and did so by more than chance explains. */
    public boolean proven() {
        return enough() && mean > 0 && advantage() > 0 && advantage() >= CLEAR * error;
    }

    /** Whether the rule lost money, and more than the usual by more than chance explains. */
    public boolean losing() {
        return enough() && mean < 0 && advantage() < 0 && -advantage() >= CLEAR * error;
    }

    /** How far the advantage, or the disadvantage, can be told from chance: 0 not at all, 1 clearly. */
    public double certainty() {
        if (!enough()) return 0;
        return error == 0 ? 1 : Math.min(1, Math.abs(advantage()) / (CLEAR * error));
    }
}
