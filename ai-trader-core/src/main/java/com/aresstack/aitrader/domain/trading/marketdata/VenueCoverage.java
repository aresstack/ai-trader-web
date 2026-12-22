package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.time.Duration;
import java.util.Objects;

/**
 * What the current access delivers for one listing, read from the quote itself: real time,
 * delayed or nothing. This is an observation of the running session, not a statement about
 * booked data packages.
 *
 * @param quality    quality of the better of bid and ask, or of the last trade when no side is quoted
 * @param knownDelay delay the feed states; {@code null} when it states none
 * @param twoSided   whether both bid and ask are current
 */
public record VenueCoverage(Listing listing, DataQuality quality, Duration knownDelay, boolean twoSided, String note) {
    public VenueCoverage {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(quality, "quality");
        note = note == null ? "" : note;
    }

    public boolean realtime() {
        return quality == DataQuality.LIVE;
    }
}
