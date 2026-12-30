package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the user has looked at last. While the list is on screen its values keep their places: whoever goes through them one
 * after the other must not see each one jump to the top.
 */
public final class RecentList extends SharedList {
    private final RecentlyViewed viewed;
    /** The order on screen; empty while no window shows the list. */
    private List<ListingId> order = List.of();

    public RecentList(RecentlyViewed viewed) {
        super("recent", "Zuletzt angesehen", "Die Werte, die du dir zuletzt angesehen hast, egal in welchem Fenster.");
        this.viewed = viewed;
    }

    @Override public synchronized List<WatchlistEntry> entries() {
        List<WatchlistEntry> latest = viewed.latest();
        if (order.isEmpty()) return latest;
        Map<ListingId, WatchlistEntry> known = latest.stream().collect(Collectors.toMap(entry -> entry.listing().id(), Function.identity(), (one, other) -> one));
        List<WatchlistEntry> shown = new ArrayList<>(latest.stream().filter(entry -> !order.contains(entry.listing().id())).toList());
        for (ListingId id : order) if (known.containsKey(id)) shown.add(known.get(id));
        order = shown.stream().map(entry -> entry.listing().id()).toList();
        return List.copyOf(shown);
    }

    @Override public String nothing() {
        return "Hier stehen bald die Werte, die du dir angesehen hast.";
    }

    @Override public String brief() {
        return "Zuletzt";
    }

    @Override public Order order() {
        return Order.GIVEN;
    }

    @Override List<Subscription> begin() {
        synchronized (this) {
            order = viewed.latest().stream().map(entry -> entry.listing().id()).toList();
        }
        return List.of(viewed.onChange(this::changed), () -> {
            synchronized (this) {
                order = List.of();
            }
        });
    }
}
