package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.util.Arrays;
import java.util.List;

/** How each market was doing on each day: the average daily move of its shares, judged by the same rule as the trend of a single one. */
final class MarketPhases {
    private static final int MARKETS = Situation.Market.values().length;

    private final int firstDay;
    /** Per market and day since {@link #firstDay} the ordinal of the phase; 0 where that cannot be told. */
    private final byte[][] phases;

    MarketPhases(List<ShareSignals> shares) {
        int first = Integer.MAX_VALUE;
        int last = Integer.MIN_VALUE;
        for (ShareSignals share : shares) {
            if (share.size() == 0) continue;
            first = Math.min(first, share.days()[0]);
            last = Math.max(last, share.days()[share.size() - 1]);
        }
        firstDay = first;
        int length = first > last ? 0 : last - first + 1;
        phases = new byte[MARKETS][length];
        double[][] sum = new double[MARKETS][length];
        int[][] count = new int[MARKETS][length];
        for (ShareSignals share : shares) {
            int market = Situation.Market.of(share.market()).ordinal();
            for (int i = 1; i < share.size(); i++) {
                double move = share.close()[i] / (double) share.close()[i - 1] - 1;
                int day = share.days()[i] - firstDay;
                // A single share must not lift the average of the market; moves like these are deals or mistakes.
                sum[market][day] += Math.max(-0.5, Math.min(0.5, move));
                count[market][day]++;
            }
        }
        for (int market = 0; market < MARKETS; market++) judge(sum[market], count[market], phases[market]);
    }

    private static void judge(double[] sum, int[] count, byte[] phases) {
        int traded = 0;
        int[] days = new int[count.length];
        double[] level = new double[count.length];
        double value = 100;
        for (int day = 0; day < count.length; day++) {
            if (count[day] == 0) continue;
            value *= 1 + sum[day] / count[day];
            days[traded] = day;
            level[traded++] = value;
        }
        // Same order: rising, mixed, falling like up, sideways, down.
        byte[] trend = TrendState.of(Arrays.copyOf(level, traded));
        for (int i = 0; i < traded; i++) phases[days[i]] = trend[i];
    }

    /**
     * The ordinal of the phase a market was in.
     *
     * @param market ordinal of the market
     * @param day    days since 1970-01-01
     * @return 0 where that cannot be told, as on a day none of its shares was traded
     */
    byte on(int market, int day) {
        int at = day - firstDay;
        return at < 0 || at >= phases[market].length ? 0 : phases[market][at];
    }
}
