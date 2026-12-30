package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * A handful of products out of many that leave a real choice: two of one kind with nearly the same level and nearly the
 * same end are one suggestion, not two.
 */
public final class VariedChoice {
    /** As a part of the level. */
    private static final double SAME_LEVEL = 0.03;
    /** In days. */
    private static final int SAME_END = 30;

    private VariedChoice() {
    }

    /** The first ones that differ from each other, in the order they came in; similar ones only fill up. */
    public static List<FittingProduct> of(List<FittingProduct> bestFirst, int most) {
        List<FittingProduct> chosen = new ArrayList<>();
        for (FittingProduct one : bestFirst) {
            if (chosen.size() < most && chosen.stream().noneMatch(other -> alike(one.answer().terms(), other.answer().terms()))) chosen.add(one);
        }
        bestFirst.stream().filter(one -> !chosen.contains(one)).limit(most - chosen.size()).toList().forEach(chosen::add);
        return bestFirst.stream().filter(chosen::contains).toList();
    }

    /** Whether somebody who looks at one of them learns nothing from the other. */
    public static boolean alike(DerivativeTerms one, DerivativeTerms other) {
        if (one.type() != other.type()) return false;
        BigDecimal level = level(one), otherLevel = level(other);
        boolean sameLevel = level == null || otherLevel == null || otherLevel.signum() == 0 || Math.abs(level.doubleValue() / otherLevel.doubleValue() - 1) < SAME_LEVEL;
        LocalDate end = one.valuationDate(), otherEnd = other.valuationDate();
        return sameLevel && (end == null || otherEnd == null ? end == otherEnd : Math.abs(ChronoUnit.DAYS.between(end, otherEnd)) < SAME_END);
    }

    /** The price of the underlying that tells products of one kind apart. */
    private static BigDecimal level(DerivativeTerms terms) {
        return terms.type().hasBarrier() ? terms.barrier() : terms.strike() == null ? terms.cap() : terms.strike();
    }
}
