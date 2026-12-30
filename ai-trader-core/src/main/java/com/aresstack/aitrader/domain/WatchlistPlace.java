package com.aresstack.aitrader.domain;

/**
 * A place on a watchlist.
 *
 * @param group  the group; empty for none
 * @param before the entry of that group in front of which something shall stand; null for behind the last one
 */
public record WatchlistPlace(String group, ListingId before) {
    /** Behind everything else, in no group. */
    public static final WatchlistPlace END = in("");

    public WatchlistPlace {
        group = group == null ? "" : group.trim();
    }

    /** Behind the last member of a group. */
    public static WatchlistPlace in(String group) {
        return new WatchlistPlace(group, null);
    }
}
