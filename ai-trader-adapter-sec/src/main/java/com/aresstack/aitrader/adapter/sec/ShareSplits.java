package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.adapter.sec.SecFacts.Fact;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The share splits of a company. A split shows when a later report restates the average number of shares of the same
 * period by a whole factor; everything filed before the first report that does so still counts the old number of shares.
 */
final class ShareSplits {
    /** A change by this factor after one report and not later than another. */
    private record Split(LocalDate after, LocalDate until, BigDecimal factor) {
        boolean meets(Split other) {
            return after.isBefore(other.until) && other.after.isBefore(until);
        }

        Split within(Split other) {
            return new Split(after.isAfter(other.after) ? after : other.after, until.isBefore(other.until) ? until : other.until, factor);
        }
    }

    private static final double[] PARTS = {1.5, 2, 3, 4, 5, 6, 7, 8, 10, 12, 15, 16, 20, 25, 30, 40, 50, 100};

    private final List<Split> splits = new ArrayList<>();

    /** Reads the restatements of one tag for the number of shares; false when there are none. */
    boolean read(List<Fact> averages) {
        Map<String, List<Fact>> perPeriod = new HashMap<>();
        for (Fact fact : averages) {
            if (fact.start() != null && fact.value().signum() > 0) perPeriod.computeIfAbsent(fact.start() + "/" + fact.end(), key -> new ArrayList<>()).add(fact);
        }
        List<Split> restated = new ArrayList<>();
        for (List<Fact> stated : perPeriod.values()) {
            stated.sort(Comparator.comparing(Fact::filed));
            for (int index = 1; index < stated.size(); index++) {
                Fact before = stated.get(index - 1);
                Fact after = stated.get(index);
                BigDecimal factor = factor(after.value().doubleValue() / before.value().doubleValue());
                if (factor != null && factor.compareTo(BigDecimal.ONE) != 0) restated.add(new Split(before.filed(), after.filed(), factor));
            }
        }
        // Two splits between two reports show as one large factor, so the small ones are found first.
        restated.sort(Comparator.comparing((Split split) -> Math.abs(Math.log(split.factor().doubleValue()))).thenComparing(Split::until));
        List<Split> explained = new ArrayList<>();
        for (Split seen : restated) {
            explain(seen, explained);
            explained.add(seen);
        }
        return !splits.isEmpty();
    }

    private void explain(Split seen, List<Split> explained) {
        BigDecimal rest = seen.factor();
        for (int index = 0; index < splits.size() && rest.compareTo(BigDecimal.ONE) != 0; index++) {
            Split known = splits.get(index);
            BigDecimal left = known.meets(seen) ? factor(rest.doubleValue() / known.factor().doubleValue()) : null;
            if (left == null) continue;
            splits.set(index, known.within(seen));
            rest = left;
        }
        if (rest.compareTo(BigDecimal.ONE) == 0) return;
        Split added = new Split(seen.after(), seen.until(), rest);
        // It cannot lie within a span that another split explains in full.
        for (Split other : explained) {
            if (!added.meets(other)) continue;
            if (other.after().isAfter(added.after())) added = new Split(added.after(), other.after(), rest);
            else if (other.until().isBefore(added.until())) added = new Split(other.until(), added.until(), rest);
        }
        splits.add(added);
    }

    /** How many of today's shares one share of a report filed on that day has become. */
    BigDecimal since(LocalDate filed) {
        BigDecimal factor = BigDecimal.ONE;
        for (Split split : splits) if (filed.isBefore(split.until())) factor = factor.multiply(split.factor());
        return factor;
    }

    /** 10 for ten new shares per old one, 0.1 the other way round; null for an ordinary correction. */
    private static BigDecimal factor(double ratio) {
        if (Math.abs(ratio - 1) < 0.015) return BigDecimal.ONE;
        for (double part : PARTS) {
            if (Math.abs(ratio / part - 1) < 0.015) return BigDecimal.valueOf(part);
            if (Math.abs(ratio * part - 1) < 0.015) return BigDecimal.ONE.divide(BigDecimal.valueOf(part), MathContext.DECIMAL64);
        }
        return null;
    }
}
