package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.SpanRisk;

import java.util.ArrayList;
import java.util.List;

/**
 * Measures fluctuation and beta over spans from a week to five years. The year is exactly what {@link VolatilityMeasure}
 * and {@link BetaMeasure} say, the other spans follow the same rules, so the figures can be compared with each other.
 */
public final class SpanMeasure {
    /** Trading days of a week, a month, a quarter, one, three and five years. */
    private static final int[] SPANS = {5, 20, 60, BetaMeasure.SESSIONS, 3 * BetaMeasure.SESSIONS, 5 * BetaMeasure.SESSIONS};
    /** Trading days that serve every span. */
    public static final int SESSIONS = SPANS[SPANS.length - 1];

    private SpanMeasure() {
    }

    /**
     * The spans the prices reach back for, the shortest first.
     *
     * @param index the index the security is compared with; null when there is none
     */
    public static List<SpanRisk> of(PriceHistory share, PriceHistory index) {
        double[] changes = VolatilityMeasure.changes(share);
        List<SpanRisk> spans = new ArrayList<>();
        for (int sessions : SPANS) {
            if (changes.length < sessions) break;
            // Holidays differ, so a short span may miss a day or two of the index.
            int enough = Math.min(BetaMeasure.ENOUGH, sessions * 3 / 4 + 1);
            spans.add(new SpanRisk(sessions, VolatilityMeasure.yearly(changes, changes.length - sessions, sessions),
                    index == null ? null : BetaMeasure.of(share, index, sessions, enough).orElse(null)));
        }
        return spans;
    }
}
