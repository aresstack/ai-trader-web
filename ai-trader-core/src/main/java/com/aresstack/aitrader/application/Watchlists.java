package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Shared, thread-safe access to the user's watchlists for explorer, panels and commands.
 *
 * <p>Changes are persisted synchronously on the calling thread; callers run off the UI thread.
 */
public final class Watchlists {
    public static final String DEFAULT_NAME = "Meine Watchlist";

    private final WatchlistStore store;
    private final List<Consumer<List<Watchlist>>> observers = new CopyOnWriteArrayList<>();
    private List<Watchlist> lists;
    private volatile Supplier<Optional<Watchlist>> meant = Optional::empty;

    public Watchlists(WatchlistStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    /** @param list knows which list is meant when a value is added without naming one, e.g. the user's standard list */
    public void meant(Supplier<Optional<Watchlist>> list) {
        meant = Objects.requireNonNull(list, "list");
    }

    public synchronized List<Watchlist> all() {
        if (lists == null) reload();
        return lists;
    }

    public synchronized void reload() {
        List<Watchlist> loaded = new ArrayList<>(store.load());
        if (loaded.isEmpty()) {
            loaded.add(new Watchlist(UUID.randomUUID().toString(), DEFAULT_NAME, List.of()));
            store.save(loaded);
        }
        lists = List.copyOf(loaded);
    }

    public Subscription observe(Consumer<List<Watchlist>> observer) {
        observers.add(observer);
        return () -> observers.remove(observer);
    }

    public synchronized Optional<Watchlist> find(String watchlistId) {
        return all().stream().filter(list -> list.id().equals(watchlistId)).findFirst();
    }

    /** The first entry of the first list that has any: what the program starts with. */
    public synchronized Optional<WatchlistEntry> firstEntry() {
        return all().stream().flatMap(list -> list.entries().stream()).findFirst();
    }

    /** Resolve the target list: the given id; when none is given the list that is meant, or the user's first one. */
    public synchronized Watchlist target(String watchlistId) {
        if (watchlistId == null || watchlistId.isBlank()) {
            return meant.get().or(() -> all().stream().filter(list -> list.index().isEmpty()).findFirst()).orElseGet(() -> all().get(0));
        }
        return find(watchlistId).orElseThrow(() -> new IllegalArgumentException("Watchlist nicht gefunden."));
    }

    public synchronized Watchlist create(String name) {
        Watchlist created = new Watchlist(UUID.randomUUID().toString(), name, List.of());
        List<Watchlist> updated = new ArrayList<>(all());
        updated.add(created);
        commit(updated);
        return created;
    }

    /** Add a prepared list at the given position (clamped), e.g. an index watchlist. */
    public synchronized Watchlist insert(Watchlist list, int position) {
        List<Watchlist> updated = new ArrayList<>(all());
        if (updated.stream().anyMatch(existing -> existing.id().equals(list.id()))) {
            throw new IllegalArgumentException("Watchlist existiert bereits.");
        }
        updated.add(Math.max(0, Math.min(position, updated.size())), list);
        commit(updated);
        return list;
    }

    public synchronized Watchlist add(String watchlistId, WatchlistEntry entry) {
        return add(watchlistId, entry, null);
    }

    /** @param place where it shall stand; null for behind everything else */
    public synchronized Watchlist add(String watchlistId, WatchlistEntry entry, WatchlistPlace place) {
        // Lists that mirror an index are no place for a value of the user's own.
        boolean unnamed = watchlistId == null || watchlistId.isBlank();
        if (unnamed && all().stream().noneMatch(list -> list.index().isEmpty())) create(DEFAULT_NAME);
        Watchlist target = target(watchlistId);
        if (target.entries().stream().anyMatch(existing -> existing.listing().id().equals(entry.listing().id()))) {
            throw new IllegalArgumentException("Dieser Handelsplatz steht bereits in der Watchlist.");
        }
        return replace(place == null ? target.add(entry) : target.place(List.of(entry), place));
    }

    /**
     * Add many values in one go, each behind the others of the group it carries. What stands on the list already, on whatever
     * venue, stays as it is.
     *
     * @param name what the list shall be called when there is none with this id yet; else null
     */
    public synchronized Watchlist addAll(String watchlistId, String name, List<WatchlistEntry> entries) {
        Optional<Watchlist> there = find(Objects.requireNonNull(watchlistId, "watchlistId"));
        Watchlist list = there.orElseGet(() -> new Watchlist(watchlistId, name, List.of()));
        if (list.index().isPresent()) throw new IllegalArgumentException("„" + list.name() + "“ folgt dem Index und nimmt keine eigenen Werte auf.");
        Watchlist full = list;
        for (WatchlistEntry entry : entries) {
            if (full.entriesOf(entry.listing().instrumentId(), entry.isin()).isEmpty()) full = full.place(List.of(entry), WatchlistPlace.in(entry.group()));
        }
        if (there.isEmpty()) return insert(full, Integer.MAX_VALUE);
        return full == list ? list : replace(full);
    }

    /**
     * Put entries of a list somewhere else: at another place of the same list, or on another one. They keep what they carry, such
     * as the day since which they are watched. A value that stands on the other list already, on whatever venue, only leaves the
     * first one; with a place named, the entry that is there goes to it.
     *
     * @param ids   in the order in which they shall stand
     * @param place null for behind everything else
     * @return the list they went to
     */
    public synchronized Watchlist move(String fromId, String toId, List<ListingId> ids, WatchlistPlace place) {
        Watchlist from = target(Objects.requireNonNull(fromId, "fromId")), to = target(Objects.requireNonNull(toId, "toId"));
        List<WatchlistEntry> moved = ids.stream().flatMap(id -> from.entries().stream().filter(entry -> entry.listing().id().equals(id))).toList();
        WatchlistPlace at = place == null ? WatchlistPlace.END : place;
        if (from.id().equals(to.id())) return update(from.id(), list -> list.place(moved, at));
        // They follow their index: a value that leaves one would come back, one that joins would be lost.
        for (Watchlist list : List.of(from, to)) {
            if (list.index().isPresent()) throw new IllegalArgumentException("„" + list.name() + "“ folgt dem Index, seine Werte lassen sich nicht verschieben.");
        }
        List<WatchlistEntry> joining = moved.stream().flatMap(entry -> {
            List<WatchlistEntry> there = to.entriesOf(entry.listing().instrumentId(), entry.isin());
            return there.isEmpty() ? Stream.of(entry) : place == null ? Stream.<WatchlistEntry>empty() : there.stream();
        }).distinct().toList();
        Watchlist left = from.withEntries(from.entries().stream().filter(entry -> !moved.contains(entry)).toList()), joined = to.place(joining, at);
        commit(all().stream().map(list -> list.id().equals(left.id()) ? left : list.id().equals(joined.id()) ? joined : list).toList());
        return joined;
    }

    public synchronized Watchlist remove(String watchlistId, ListingId listingId) {
        return replace(target(watchlistId).remove(listingId));
    }

    public synchronized Watchlist replace(Watchlist updated) {
        List<Watchlist> lists = new ArrayList<>(all());
        int index = -1;
        for (int i = 0; i < lists.size(); i++) if (lists.get(i).id().equals(updated.id())) index = i;
        if (index < 0) throw new IllegalArgumentException("Watchlist nicht gefunden.");
        lists.set(index, updated);
        commit(lists);
        return updated;
    }

    /**
     * Change one list based on its current state, e.g. regroup or reorder entries. Working on the
     * stored list instead of a UI copy keeps concurrent changes from overwriting each other.
     */
    public synchronized Watchlist update(String watchlistId, UnaryOperator<Watchlist> change) {
        Watchlist current = target(watchlistId);
        Watchlist updated = Objects.requireNonNull(change.apply(current), "updated");
        if (!updated.id().equals(current.id())) throw new IllegalArgumentException("Watchlist id must not change.");
        return updated == current ? current : replace(updated);
    }

    /**
     * Store master data found later for entries of one instrument that were saved without it,
     * e.g. older entries without ISIN. Known values are kept; nothing is saved when nothing changes.
     *
     * @return whether any entry was completed
     */
    public synchronized boolean completeMasterData(String instrumentId, String isin, String wkn) {
        if (instrumentId == null || instrumentId.isBlank()) return false;
        String newIsin = isin == null ? "" : isin.strip();
        String newWkn = wkn == null ? "" : wkn.strip();
        if (newIsin.isEmpty() && newWkn.isEmpty()) return false;
        List<Watchlist> updated = new ArrayList<>();
        boolean changed = false;
        for (Watchlist list : all()) {
            List<WatchlistEntry> entries = new ArrayList<>();
            boolean listChanged = false;
            for (WatchlistEntry entry : list.entries()) {
                boolean missing = (entry.isin().isEmpty() && !newIsin.isEmpty()) || (entry.wkn().isEmpty() && !newWkn.isEmpty());
                if (missing && instrumentId.equals(entry.listing().instrumentId())) {
                    entries.add(entry.withIdentifiers(entry.isin().isEmpty() ? newIsin : entry.isin(),
                            entry.wkn().isEmpty() ? newWkn : entry.wkn()));
                    listChanged = true;
                } else {
                    entries.add(entry);
                }
            }
            updated.add(listChanged ? list.withEntries(entries) : list);
            changed |= listChanged;
        }
        if (changed) commit(updated);
        return changed;
    }

    /**
     * Remember the first price of values that have none yet, so a list can say how they did since they were added.
     * Everything is saved in one go. Index watchlists follow their index, not the user: their members get none.
     *
     * @param prices the latest price per listing
     * @return whether any entry was changed
     */
    public synchronized boolean startWatching(Map<ListingId, BigDecimal> prices, LocalDate day) {
        if (prices.isEmpty()) return false;
        List<Watchlist> updated = new ArrayList<>();
        boolean changed = false;
        for (Watchlist list : all()) {
            List<WatchlistEntry> entries = new ArrayList<>();
            boolean listChanged = false;
            for (WatchlistEntry entry : list.entries()) {
                BigDecimal price = list.index().isPresent() || entry.since().isPresent() ? null : prices.get(entry.listing().id());
                boolean start = price != null && price.signum() > 0;
                entries.add(start ? entry.startingAt(day, price) : entry);
                listChanged |= start;
            }
            updated.add(listChanged ? list.withEntries(entries) : list);
            changed |= listChanged;
        }
        if (changed) commit(updated);
        return changed;
    }

    public synchronized void delete(String watchlistId) {
        List<Watchlist> updated = new ArrayList<>(all());
        updated.removeIf(list -> list.id().equals(watchlistId));
        if (updated.isEmpty()) updated.add(new Watchlist(UUID.randomUUID().toString(), DEFAULT_NAME, List.of()));
        commit(updated);
    }

    private void commit(List<Watchlist> updated) {
        store.save(updated);
        lists = List.copyOf(updated);
        for (Consumer<List<Watchlist>> observer : observers) observer.accept(lists);
    }
}
