package com.aresstack.aitrader.domain;

import java.util.Objects;

public final class WatchlistEntry {
    private final String instrumentName;
    private final Listing listing;

    public WatchlistEntry(String instrumentName, Listing listing) {
        this.instrumentName = Objects.requireNonNull(instrumentName, "instrumentName");
        this.listing = Objects.requireNonNull(listing, "listing");
    }

    public String instrumentName() { return instrumentName; }
    public Listing listing() { return listing; }
}
