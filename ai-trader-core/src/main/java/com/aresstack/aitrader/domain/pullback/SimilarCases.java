package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What became of earlier falls of the same size and kind, next to what the same stocks usually did.
 *
 * @param count    number of cases
 * @param stocks   number of stocks they come from
 * @param from     the oldest case; null without any
 * @param to       the newest case; null without any
 * @param basis    in words what was compared, e.g. "Rückgang um 6 bis 12 % in einer Woche, allein, unter dem 200-Tage-Schnitt"
 * @param outcomes per horizon, the shortest first
 * @param recovery how long it took until the loss was made up; null while too few cases are old enough
 */
public record SimilarCases(int count, int stocks, LocalDate from, LocalDate to, String basis, List<Outcome> outcomes, Recovery recovery) {
    /** Below this many cases there is nothing to say. */
    public static final int ENOUGH = 20;
    /** Trading days after which one looks. */
    public static final List<Integer> HORIZONS = List.of(5, 20, 60);

    /**
     * How the cases stood after some trading days. All changes in percent, bought at the opening
     * after the fall.
     *
     * @param count       cases that are old enough for this horizon
     * @param higher      share of cases with a higher price, 0 to 1
     * @param mean        average change
     * @param median      change of the case in the middle
     * @param worst       change of the worst case
     * @param usualMean   average change of the same stocks over any such stretch
     * @param usualHigher share of any such stretch that ended higher, 0 to 1
     */
    public record Outcome(int sessions, int count, double higher, double mean, double median, double worst, double usualMean, double usualHigher) {
        /** What the cases did better than usual, in percentage points. */
        public double edge() {
            return mean - usualMean;
        }
    }

    /**
     * How long it took until a stock stood again where it had stood before the fall. Whoever buys a
     * product with an end needs to know this: it has to live longer than the recovery takes.
     *
     * @param count    cases that are at least {@link #WITHIN} trading days old
     * @param share    share of them that made up the loss within that time, 0 to 1
     * @param sessions trading days after which half of all of them had made it up; 0 when less than half ever did
     */
    public record Recovery(int count, double share, int sessions) {
        /** Trading days of a year; a loss that takes longer to make up counts as not made up. */
        public static final int WITHIN = 250;
        private static final int MONTH = 21;
        /** The rule of thumb the whole application teaches: a warrant should live three times as long as it is held. */
        private static final int TIMES = 3;

        public boolean enough() {
            return count >= ENOUGH;
        }

        /**
         * How many months a warrant should still have when it is bought for the recovery: three times as long as
         * half of the cases needed, because its time value melts fastest at the end. Empty when less than half recovered.
         */
        public Optional<Integer> months() {
            return !enough() || sessions <= 0 ? Optional.empty() : Optional.of(Math.max(2, (int) Math.ceil((double) TIMES * sessions / MONTH)));
        }
    }

    public SimilarCases {
        basis = basis == null ? "" : basis;
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
    }

    public SimilarCases(int count, int stocks, LocalDate from, LocalDate to, String basis, List<Outcome> outcomes) {
        this(count, stocks, from, to, basis, outcomes, null);
    }

    public static SimilarCases none(String basis) {
        return new SimilarCases(0, 0, null, null, basis, List.of());
    }

    public boolean enough() {
        return count >= ENOUGH;
    }

    public Optional<Outcome> after(int sessions) {
        return outcomes.stream().filter(outcome -> outcome.sessions() == sessions).findFirst();
    }
}
