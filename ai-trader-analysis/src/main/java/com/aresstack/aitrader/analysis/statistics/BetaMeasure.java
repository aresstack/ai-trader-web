package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.MarketBeta;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Measures how strongly a share follows an index. The rules are those of the pullback radar, so that the same share has
 * the same beta wherever it is shown: the last 250 trading days, no single day of the share counted with more than ten
 * percent, and the slope pulled a third of the way towards 1.
 */
public final class BetaMeasure {
    /** Trading days it is measured on. */
    public static final int SESSIONS = 250;
    /** Fewer common days say too little. */
    static final int ENOUGH = 60;
    /** A single jump of a share must not decide how it follows the market. */
    private static final double CLIP = 0.1;
    private static final double MOST = 3;
    private static final double OWN = 0.67;

    private BetaMeasure() {
    }

    /** Empty with too few common days, or when the index did not move at all. */
    public static Optional<MarketBeta> of(PriceHistory share, PriceHistory index) {
        return of(share, index, SESSIONS, ENOUGH);
    }

    /**
     * The same over another span.
     *
     * @param sessions trading days of the share it is measured on
     * @param enough   empty with fewer common days than this
     */
    static Optional<MarketBeta> of(PriceHistory share, PriceHistory index, int sessions, int enough) {
        double sumX = 0, sumY = 0, sumXX = 0, sumYY = 0, sumXY = 0;
        int count = 0, before = -1, newest = 0;
        int from = Math.max(0, share.size() - 1 - sessions);
        for (int i = 0, at = -1; i < share.size(); i++) {
            while (at + 1 < index.size() && index.day(at + 1) <= share.day(i)) at++;
            if (i > from && before >= 0 && at != before) {
                double x = index.close(at) / index.close(before) - 1;
                double y = Math.max(-CLIP, Math.min(CLIP, share.close(i) / share.close(i - 1) - 1));
                sumX += x;
                sumY += y;
                sumXX += x * x;
                sumYY += y * y;
                sumXY += x * y;
                count++;
                newest = share.day(i);
            }
            before = at;
        }
        if (count < enough) return Optional.empty();
        double spreadX = sumXX - sumX * sumX / count, spreadY = sumYY - sumY * sumY / count, both = sumXY - sumX * sumY / count;
        if (!(spreadX > 0)) return Optional.empty();
        double beta = Math.max(0, Math.min(MOST, 1 - OWN + OWN * both / spreadX));
        double correlation = spreadY > 0 ? Math.max(-1, Math.min(1, both / Math.sqrt(spreadX * spreadY))) : 0;
        return Optional.of(new MarketBeta(share.isin(), index.name(), beta, correlation, count, LocalDate.ofEpochDay(newest)));
    }
}
