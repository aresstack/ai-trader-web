package com.aresstack.aitrader.application.evidence;

import java.util.Map;
import java.util.Objects;

/**
 * What the measurement keeps of one share once its history is worked through: the finished trading
 * days, the two prices an outcome needs, the trend the share was in and the days that gave a
 * signal. Everything is indexed by trading day, oldest first. The arrays are handed over as they
 * are and must not be changed.
 *
 * @param market  id of the home market
 * @param stamp   fingerprint of the prices, to see whether a share has to be worked through again
 * @param days    the trading days as days since 1970-01-01
 * @param trend   per day the ordinal of {@code Situation.Trend}; 0 where the history is too short to tell
 * @param signals per id of a measured signal the indices of the days whose close gave it, ascending
 */
public record ShareSignals(String isin, String name, String market, long stamp, int[] days, float[] open, float[] close,
                           byte[] trend, Map<String, int[]> signals) {
    public ShareSignals {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(market, "market");
        name = name == null || name.isBlank() ? isin : name.strip();
        if (open.length != days.length || close.length != days.length || trend.length != days.length) {
            throw new IllegalArgumentException("Every day needs both prices and a trend.");
        }
        signals = Map.copyOf(signals);
    }

    public int size() {
        return days.length;
    }

    /** Distinguishes the shares of a store: the same security may be at home in two markets. */
    public String key() {
        return key(market, isin);
    }

    public static String key(String market, String isin) {
        return market + "/" + isin;
    }
}
