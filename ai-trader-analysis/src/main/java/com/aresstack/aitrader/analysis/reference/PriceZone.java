package com.aresstack.aitrader.analysis.reference;

import java.time.LocalDate;

/**
 * A price band where the market turned repeatedly: a support below the current price or a
 * resistance above it. Zones rather than lines, because such limits are rarely exact.
 *
 * @param touches   how many swing points fell into the band
 * @param lastTouch date of the most recent swing point in the band
 */
public record PriceZone(Kind kind, double low, double high, int touches, LocalDate lastTouch) {
    public enum Kind { SUPPORT, RESISTANCE }

    public double middle() {
        return (low + high) / 2;
    }
}
