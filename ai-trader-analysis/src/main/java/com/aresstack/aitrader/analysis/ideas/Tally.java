package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.ideas.TrackRecord;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * Adds up what became of one rule's signals in many securities.
 *
 * <p>The usual result is weighted with the number of cases per security, so rule and yardstick are about the same
 * shares. The uncertainty is taken over months, not over single cases: on a day the whole market turns, a rule
 * signals in fifty shares at once, and that is one observation rather than fifty.
 */
final class Tally {
    private int cases;
    private int hits;
    private int gains;
    private double sum;
    private double usual;
    private int compared;
    private int securities;
    private int from = Integer.MAX_VALUE;
    private int to = Integer.MIN_VALUE;
    /** Number of cases and sum of their results by month. */
    private final Map<Integer, double[]> months = new HashMap<>();
    private final Warrants warrants = new Warrants();

    /** The cases a warrant could be reckoned for in a security whose usual result with one is known, so both are about the same shares. */
    private static final class Warrants {
        private int cases, gains;
        private double sum, usual, usualGains;

        void add(Cases one) {
            if (Double.isNaN(one.usual().warrant())) return;
            for (float percent : one.warrants()) {
                if (Float.isNaN(percent)) continue;
                cases++;
                sum += percent;
                if (percent > 0) gains++;
                usual += one.usual().warrant();
                usualGains += one.usual().gains();
            }
        }

        WarrantOutcome outcome() {
            return cases == 0 ? null : new WarrantOutcome(cases, sum / cases, gains * 100.0 / cases, usual / cases, usualGains / cases);
        }
    }

    void add(Cases one) {
        if (one.count() == 0) return;
        securities++;
        cases += one.count();
        hits += one.hits();
        for (int i = 0; i < one.count(); i++) {
            double percent = one.results()[i];
            if (percent > 0) gains++;
            sum += percent;
            from = Math.min(from, one.days()[i]);
            to = Math.max(to, one.days()[i]);
            LocalDate day = LocalDate.ofEpochDay(one.days()[i]);
            double[] month = months.computeIfAbsent(day.getYear() * 12 + day.getMonthValue(), key -> new double[2]);
            month[0]++;
            month[1] += percent;
        }
        if (!Double.isNaN(one.usual().mean())) {
            usual += one.usual().mean() * one.count();
            compared += one.count();
        }
        warrants.add(one);
    }

    /** The count as an idea shows it; {@code null} without a single case. */
    TrackRecord record(String rule) {
        if (cases == 0) return null;
        double mean = sum / cases;
        return new TrackRecord(cases, hits, gains, mean, error(mean), compared == 0 ? null : usual / compared, 0, securities,
                LocalDate.ofEpochDay(from), LocalDate.ofEpochDay(to), rule, warrants.outcome());
    }

    private double error(double mean) {
        int groups = months.size();
        // One month says nothing about how much months differ; the whole mean is then in doubt.
        if (groups < 2) return Math.abs(mean);
        double squares = 0;
        for (double[] month : months.values()) squares += Math.pow(month[1] - month[0] * mean, 2);
        return Math.sqrt(squares * groups / (groups - 1)) / cases;
    }
}
