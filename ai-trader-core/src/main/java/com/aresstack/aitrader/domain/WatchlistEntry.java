package com.aresstack.aitrader.domain;

import java.util.Objects;

/**
 * One listing in a watchlist.
 *
 * @param group optional user-defined group such as a market or a strategy; empty when ungrouped
 * @param isin  optional identifier kept for display and to match index members; empty when unknown
 * @param wkn   optional German securities identifier kept for display; empty when unknown
 */
public final class WatchlistEntry {
    private final String instrumentName;
    private final Listing listing;
    private final String group;
    private final String isin;
    private final String wkn;

    public WatchlistEntry(String instrumentName, Listing listing) {
        this(instrumentName, listing, "", "", "");
    }

    /** Without group and WKN, e.g. for members of an index watchlist matched by ISIN. */
    public WatchlistEntry(String instrumentName, Listing listing, String isin) {
        this(instrumentName, listing, "", isin, "");
    }

    public WatchlistEntry(String instrumentName, Listing listing, String group, String isin, String wkn) {
        this.instrumentName = Objects.requireNonNull(instrumentName, "instrumentName");
        this.listing = Objects.requireNonNull(listing, "listing");
        this.group = clean(group);
        this.isin = clean(isin);
        this.wkn = clean(wkn);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    public String instrumentName() { return instrumentName; }
    public Listing listing() { return listing; }
    public String group() { return group; }
    public String isin() { return isin; }
    public String wkn() { return wkn; }

    public boolean grouped() { return !group.isEmpty(); }

    public WatchlistEntry withGroup(String value) {
        return new WatchlistEntry(instrumentName, listing, value, isin, wkn);
    }
}
