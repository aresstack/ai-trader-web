package com.aresstack.aitrader.domain;

import java.util.Objects;

/**
 * One listing in a watchlist.
 *
 * @param isin instrument ISIN when known, empty otherwise; index watchlists match members by it
 */
public final class WatchlistEntry {
    private final String instrumentName;
    private final Listing listing;
    private final String isin;

    public WatchlistEntry(String instrumentName, Listing listing) {
        this(instrumentName, listing, "");
    }

    public WatchlistEntry(String instrumentName, Listing listing, String isin) {
        this.instrumentName = Objects.requireNonNull(instrumentName, "instrumentName");
        this.listing = Objects.requireNonNull(listing, "listing");
        this.isin = isin == null ? "" : isin.strip();
    }

    public String instrumentName() { return instrumentName; }
    public Listing listing() { return listing; }
    public String isin() { return isin; }
}
