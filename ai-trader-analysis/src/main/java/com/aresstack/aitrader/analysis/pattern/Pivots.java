package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Swing points for formations and trend, in the order their confirming candle closes.
 *
 * <p>Unlike {@link SwingPoints#highs}, equal prices do not hide a swing: a high counts when it
 * is above the {@code strength} candles before it and not below the {@code strength} candles
 * after it, so of several equal highs in a row the first one is the swing. Prices with few
 * decimals produce such ties all the time.
 */
final class Pivots {
    private Pivots() {
    }

    /** Swing highs and lows of the valid candles, ordered by {@code confirmedIndex}, highs first on a tie. */
    static List<SwingPoints.Swing> events(PatternSeries series, int strength) {
        List<SwingPoints.Swing> events = new ArrayList<>();
        for (int i = strength; i + strength < series.size(); i++) {
            if (!series.valid(i - strength, i + strength)) continue;
            boolean high = true;
            boolean low = true;
            for (int k = 1; k <= strength; k++) {
                high &= series.high(i) > series.high(i - k) && series.high(i) >= series.high(i + k);
                low &= series.low(i) < series.low(i - k) && series.low(i) <= series.low(i + k);
            }
            if (high) events.add(new SwingPoints.Swing(i, i + strength, series.high(i), true));
            if (low) events.add(new SwingPoints.Swing(i, i + strength, series.low(i), false));
        }
        events.sort(Comparator.comparingInt(SwingPoints.Swing::confirmedIndex).thenComparing(swing -> !swing.high()));
        return events;
    }

    /**
     * Add a newly confirmed swing to an alternating high-low sequence: of two highs in a row the
     * higher one stays, of two lows the lower one. False when the sequence did not change.
     */
    static boolean accept(List<SwingPoints.Swing> pivots, SwingPoints.Swing event) {
        if (pivots.isEmpty() || pivots.get(pivots.size() - 1).high() != event.high()) {
            pivots.add(event);
            return true;
        }
        SwingPoints.Swing last = pivots.get(pivots.size() - 1);
        boolean beyond = event.high() ? event.price() > last.price() : event.price() < last.price();
        if (beyond) pivots.set(pivots.size() - 1, event);
        return beyond;
    }
}
