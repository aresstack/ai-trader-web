package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** What the lists that fill themselves have in common when they put their entries together. */
final class Entries {
    private Entries() {
    }

    /** Every listing once, the first one stays. */
    static List<WatchlistEntry> each(Stream<WatchlistEntry> entries) {
        Map<ListingId, WatchlistEntry> all = new LinkedHashMap<>();
        entries.forEach(entry -> all.putIfAbsent(entry.listing().id(), entry));
        return List.copyOf(all.values());
    }

    /** What the user has put on lists of his own, every security once and without its group; the members of an index are not his choice. */
    static List<WatchlistEntry> own(List<Watchlist> lists) {
        Map<String, WatchlistEntry> all = new LinkedHashMap<>();
        for (Watchlist list : lists) {
            if (list.index().isPresent()) continue;
            for (WatchlistEntry entry : list.entries()) all.putIfAbsent(Watched.key(entry), entry.grouped() ? entry.withGroup("") : entry);
        }
        return List.copyOf(all.values());
    }
}
