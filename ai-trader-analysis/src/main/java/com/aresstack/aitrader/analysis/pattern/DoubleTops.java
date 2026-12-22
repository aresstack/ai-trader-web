package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.List;

/**
 * Double tops: two confirmed swing highs at about the same level with a clear low between them.
 * The formation exists from the close that confirms the second high; a later close below the low
 * between the highs breaks the neckline, a close clearly above the first high discards it.
 */
public final class DoubleTops {

    /**
     * @param strength     bars on each side of a swing high
     * @param toleranceAtr how far the second high may be from the first, in ATR
     * @param depthAtr     how far the low between them must lie below the lower high, in ATR
     * @param lookback     how many bars back the first high may lie
     * @param maxBarsAfter how long after its confirmation a formation is followed
     */
    public record Settings(int strength, double toleranceAtr, double depthAtr, int lookback, int maxBarsAfter) {
        public static Settings defaults() {
            return new Settings(2, 0.5, 1.0, 60, 40);
        }
    }

    /**
     * @param atr                ATR at the confirmation of the second high; all distances use it
     * @param confirmedIndex     bar that confirmed the second high; nothing is signalled earlier
     * @param necklineBreakIndex first bar at or after the confirmation that closed below the neckline; -1 for none
     * @param discardedIndex     bar that closed above the tolerance and ended the formation; -1 for none
     * @param expiredIndex       bar after which the formation is no longer followed; -1 while it is
     */
    public record Formation(SwingPoints.Swing first, SwingPoints.Swing second, int troughIndex, double neckline,
                            double atr, int confirmedIndex, int necklineBreakIndex, int discardedIndex, int expiredIndex) {
    }

    private DoubleTops() {
    }

    public static List<Formation> find(double[] high, double[] low, double[] close, double[] atr, Settings settings) {
        List<Formation> formations = new ArrayList<>();
        List<SwingPoints.Swing> swings = SwingPoints.highs(high, settings.strength());
        for (int s = 1; s < swings.size(); s++) {
            SwingPoints.Swing second = swings.get(s);
            int confirmed = second.confirmedIndex();
            double range = atr[confirmed];
            if (Double.isNaN(range) || range <= 0) continue;
            for (int f = s - 1; f >= 0; f--) {
                SwingPoints.Swing first = swings.get(f);
                if (second.index() - first.index() > settings.lookback()) break;
                Formation formation = match(first, second, low, close, range, settings);
                if (formation != null) {
                    formations.add(formation);
                    break;
                }
            }
        }
        return formations;
    }

    private static Formation match(SwingPoints.Swing first, SwingPoints.Swing second, double[] low, double[] close,
                                   double range, Settings settings) {
        double tolerance = settings.toleranceAtr() * range;
        if (Math.abs(second.price() - first.price()) > tolerance) return null;
        int trough = -1;
        for (int i = first.index() + 1; i < second.index(); i++) {
            if (trough < 0 || low[i] < low[trough]) trough = i;
        }
        if (trough < 0) return null;
        double neckline = low[trough];
        if (neckline > Math.min(first.price(), second.price()) - settings.depthAtr() * range) return null;
        int confirmed = second.confirmedIndex();
        // A close above the tolerance before the confirmation is a breakout, not a failed one.
        for (int i = first.index() + 1; i <= confirmed; i++) {
            if (close[i] > first.price() + tolerance) return null;
        }
        // The second attempt must have failed: back below the first high at its own close or at the confirmation.
        if (close[second.index()] >= first.price() && close[confirmed] >= first.price()) return null;
        int broken = -1;
        for (int i = second.index() + 1; i <= confirmed; i++) {
            if (close[i] < neckline) broken = confirmed;
        }
        int discarded = -1;
        int expired = -1;
        for (int i = confirmed + 1; i < close.length && broken < 0 && discarded < 0 && expired < 0; i++) {
            if (i - confirmed > settings.maxBarsAfter()) expired = i;
            else if (close[i] > first.price() + tolerance) discarded = i;
            else if (close[i] < neckline) broken = i;
        }
        return new Formation(first, second, trough, neckline, range, confirmed, broken, discarded, expired);
    }
}
