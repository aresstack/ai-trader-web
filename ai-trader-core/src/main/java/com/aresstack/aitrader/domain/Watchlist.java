package com.aresstack.aitrader.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class Watchlist {
    private final String id;
    private final String name;
    private final List<WatchlistEntry> entries;

    public Watchlist(String id, String name, List<WatchlistEntry> entries) {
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

    public Watchlist rename(String newName) { return new Watchlist(id, newName, entries); }

    public Watchlist add(WatchlistEntry entry) {
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.add(entry);
        return new Watchlist(id, name, updated);
    }

    public Watchlist remove(ListingId listingId) {
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.removeIf(entry -> entry.listing().id().equals(listingId));
        return new Watchlist(id, name, updated);
    }

    public Watchlist move(int from, int to) {
        if (from < 0 || from >= entries.size() || to < 0 || to >= entries.size()) {
            throw new IndexOutOfBoundsException("Invalid watchlist position.");
        }
        List<WatchlistEntry> updated = new ArrayList<>(entries);
        updated.add(to, updated.remove(from));
        return new Watchlist(id, name, updated);
    }

    @Override public String toString() { return name; }
}
