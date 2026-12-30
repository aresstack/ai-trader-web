package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * One listing in a watchlist.
 *
 * @param group      optional user-defined group such as a market or a strategy; empty when ungrouped
 * @param isin       optional identifier kept for display and to match index members; empty when unknown
 * @param wkn        optional German securities identifier kept for display; empty when unknown
 * @param since      day from which the value is watched; null until its first price is known
 * @param startPrice price of the listing on that day, in its currency; null until then
 */
public final class WatchlistEntry {
    private final String instrumentName;
    private final Listing listing;
    private final String group;
    private final String isin;
    private final String wkn;
    private final LocalDate since;
    private final BigDecimal startPrice;

    public WatchlistEntry(String instrumentName, Listing listing) {
        this(instrumentName, listing, "", "", "");
    }

    /** Without group and WKN, e.g. for members of an index watchlist matched by ISIN. */
    public WatchlistEntry(String instrumentName, Listing listing, String isin) {
        this(instrumentName, listing, "", isin, "");
    }

    public WatchlistEntry(String instrumentName, Listing listing, String group, String isin, String wkn) {
        this(instrumentName, listing, group, isin, wkn, null, null);
    }

    public WatchlistEntry(String instrumentName, Listing listing, String group, String isin, String wkn,
                          LocalDate since, BigDecimal startPrice) {
        this.instrumentName = Objects.requireNonNull(instrumentName, "instrumentName");
        this.listing = Objects.requireNonNull(listing, "listing");
        this.group = clean(group);
        this.isin = clean(isin);
        this.wkn = clean(wkn);
        // One without the other says nothing: both or none.
        boolean known = since != null && startPrice != null && startPrice.signum() > 0;
        this.since = known ? since : null;
        this.startPrice = known ? startPrice : null;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    public String instrumentName() { return instrumentName; }
    public Listing listing() { return listing; }
    public String group() { return group; }
    public String isin() { return isin; }
    public String wkn() { return wkn; }

    /** The day from which the change since then is counted; empty until the first price after the value was added. */
    public Optional<LocalDate> since() { return Optional.ofNullable(since); }

    /** The price on {@link #since()}, in the currency of the listing. */
    public Optional<BigDecimal> startPrice() { return Optional.ofNullable(startPrice); }

    public boolean grouped() { return !group.isEmpty(); }

    public WatchlistEntry withGroup(String value) {
        return new WatchlistEntry(instrumentName, listing, value, isin, wkn, since, startPrice);
    }

    public WatchlistEntry withIdentifiers(String newIsin, String newWkn) {
        return new WatchlistEntry(instrumentName, listing, group, newIsin, newWkn, since, startPrice);
    }

    /** Count the change of this value from here on. */
    public WatchlistEntry startingAt(LocalDate day, BigDecimal price) {
        return new WatchlistEntry(instrumentName, listing, group, isin, wkn, day, price);
    }
}
