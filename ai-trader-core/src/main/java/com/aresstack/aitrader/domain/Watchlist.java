package com.aresstack.aitrader.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class Watchlist {
    private final String id;
    private final String name;
    private final List<WatchlistEntry> entries;
    private final IndexWatchlistLink index;

    public Watchlist(String id, String name, List<WatchlistEntry> entries) {
        this(id, name, entries, null);
    }

    /** @param index link to the index the list mirrors; null for a manual watchlist */
    public Watchlist(String id, String name, List<WatchlistEntry> entries, IndexWatchlistLink index) {
        this.index = index;
        this.id = requireText(id, "id");
        this.name = requireText(name, "name");
        this.entries = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(entries, "entries")));
        for (int i = 0; i < this.entries.size(); i++) {
            Objects.requireNonNull(this.entries.get(i), "entry");
            for (int j = 0; j < i; j++) {
                if (this.entries.get(i).listing().id().equals(this.entries.get(j).listing().id())) {
                    throw new IllegalArgumentException("Listing already exists in watchlist.");
                }
            }
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException(field + " is required.");
        return value.trim();
    }

    public String id() { return id; }
    public String name() { return name; }
    public List<WatchlistEntry> entries() { return entries; }

    /** The index this list mirrors; empty for a manual watchlist. */
    public Optional<IndexWatchlistLink> index() { return Optional.ofNullable(index); }

    public Watchlist withIndex(IndexWatchlistLink link) { return new Watchlist(id, name, entries, link); }

    public Watchlist withEntries(List<WatchlistEntry> updated) { return new Watchlist(id, name, updated, index); }

    public Watchlist rename(String newName) { return new Watchlist(id, newName, entries, index); }

    public Watchlist add(WatchlistEntry entry) {
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.add(entry);
        return new Watchlist(id, name, updated, index);
    }

    public Watchlist remove(ListingId listingId) {
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.removeIf(entry -> entry.listing().id().equals(listingId));
        return new Watchlist(id, name, updated, index);
    }

    public Watchlist move(int from, int to) {
        if (from < 0 || from >= entries.size() || to < 0 || to >= entries.size()) {
            throw new IndexOutOfBoundsException("Invalid watchlist position.");
        }
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.add(to, updated.remove(from));
        return new Watchlist(id, name, updated, index);
    }

    /** Where a security stands here; the venue does not matter, listed with another one it is there all the same. */
    public List<WatchlistEntry> entriesOf(String instrumentId, String isin) {
        return entries.stream().filter(entry -> entry.listing().instrumentId().equals(instrumentId)
                || !entry.isin().isEmpty() && isin != null && entry.isin().equalsIgnoreCase(isin.trim())).toList();
    }

    /** User-defined groups in display order: the order in which they first appear. */
    public List<String> groups() {
        Set<String> groups = new LinkedHashSet<>();
        for (WatchlistEntry entry : entries) if (entry.grouped()) groups.add(entry.group());
        return List.copyOf(groups);
    }

    /**
     * Move one entry past its neighbour inside the same group, so grouped and flat views agree.
     * Returns this list unchanged when the entry is already first or last in its group.
     */
    public Watchlist moveWithinGroup(ListingId listingId, int offset) {
        int from = indexOf(listingId);
        if (from < 0 || offset == 0) return this;
        String group = entries.get(from).group();
        int step = offset < 0 ? -1 : 1;
        int to = from;
        for (int i = from + step; i >= 0 && i < entries.size(); i += step) {
            if (entries.get(i).group().equals(group)) {
                to = i;
                break;
            }
        }
        if (to == from) return this;
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        Collections.swap(updated, from, to);
        return new Watchlist(id, name, updated, index);
    }

    /**
     * Assign entries to a group; an empty group removes the assignment. Moved entries follow the
     * existing members of the target group, and groups keep their order even when their first
     * member leaves; a new group is placed last.
     */
    public Watchlist regroup(Collection<ListingId> listingIds, String group) {
        Set<ListingId> ids = Set.copyOf(listingIds);
        return place(entries.stream().filter(entry -> ids.contains(entry.listing().id())).toList(), WatchlistPlace.in(group));
    }

    /**
     * Put entries at a place, in the given order. Those that stand on the list already move there, others join it. Groups keep
     * their order even when their first member leaves; a new group is placed last.
     */
    public Watchlist place(List<WatchlistEntry> placed, WatchlistPlace place) {
        if (placed.isEmpty()) return this;
        String target = place.group();
        Set<ListingId> ids = new HashSet<>();
        for (WatchlistEntry entry : placed) ids.add(entry.listing().id());
        List<String> order = new ArrayList<>(groups());
        if (!target.isEmpty() && !order.contains(target)) order.add(target);
        List<WatchlistEntry> others = new ArrayList<>(), members = new ArrayList<>();
        int at = -1;
        boolean reached = false;
        for (WatchlistEntry entry : entries) {
            boolean member = entry.group().equals(target);
            reached |= member && entry.listing().id().equals(place.before());
            if (ids.contains(entry.listing().id())) continue;
            // An entry that moves itself marks no place, but the next one behind it that stays does.
            if (member && reached && at < 0) at = members.size();
            (member ? members : others).add(entry);
        }
        members.addAll(at < 0 ? members.size() : at, placed.stream().map(entry -> entry.group().equals(target) ? entry : entry.withGroup(target)).toList());
        others.addAll(members);
        List<WatchlistEntry> updated = new ArrayList<>();
        for (String section : order) {
            for (WatchlistEntry entry : others) if (entry.group().equals(section)) updated.add(entry);
        }
        for (WatchlistEntry entry : others) if (!entry.grouped()) updated.add(entry);
        return updated.equals(entries) ? this : new Watchlist(id, name, updated, index);
    }

    /** Rename a group in place; renaming onto an existing group merges both, an empty name dissolves it. */
    public Watchlist renameGroup(String group, String newName) {
        String target = newName == null ? "" : newName.trim();
        if (!target.isEmpty() && !groups().contains(target)) {
            List<WatchlistEntry> renamed = new ArrayList<>();
            for (WatchlistEntry entry : entries) renamed.add(entry.group().equals(group) ? entry.withGroup(target) : entry);
            return new Watchlist(id, name, renamed, index);
        }
        List<ListingId> members = entries.stream().filter(entry -> entry.group().equals(group))
                .map(entry -> entry.listing().id()).toList();
        return regroup(members, target);
    }

    /** Move a whole group before or after its neighbour; ungrouped entries follow the groups. */
    public Watchlist moveGroup(String group, int offset) {
        List<String> order = new ArrayList<>(groups());
        int from = order.indexOf(group);
        int to = from + Integer.signum(offset);
        if (from < 0 || offset == 0 || to < 0 || to >= order.size()) return this;
        Collections.swap(order, from, to);
        List<WatchlistEntry> updated = new ArrayList<>();
        for (String section : order) {
            for (WatchlistEntry entry : entries) if (entry.group().equals(section)) updated.add(entry);
        }
        for (WatchlistEntry entry : entries) if (!entry.grouped()) updated.add(entry);
        return new Watchlist(id, name, updated, index);
    }

    private int indexOf(ListingId listingId) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).listing().id().equals(listingId)) return i;
        return -1;
    }

    @Override public String toString() { return name; }
}
