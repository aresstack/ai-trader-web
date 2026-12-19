package com.aresstack.aitrader.domain.depth;

import com.aresstack.aitrader.domain.Listing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Normalised market order book of exactly one listing. Applies snapshots and incremental
 * changes and produces sorted, accumulated views.
 *
 * <p>Changes before the first snapshot and after an interruption are rejected, so stale and
 * fresh lines never mix. A new listing needs a new book. Not thread-safe.
 */
public final class MarketDepthBook {
    private final Listing listing;
    private final Map<BookSide, List<BookEntry>> sides = new EnumMap<>(BookSide.class);
    private DepthStatus status = DepthStatus.PENDING;
    private String quality;
    private Optional<Instant> receivedAt = Optional.empty();

    public MarketDepthBook(Listing listing) {
        this.listing = Objects.requireNonNull(listing, "listing");
        for (BookSide side : BookSide.values()) sides.put(side, new ArrayList<>());
    }

    public Listing listing() {
        return listing;
    }

    public MarketDepth apply(MarketDepthUpdate update) {
        Objects.requireNonNull(update, "update");
        switch (update) {
            case MarketDepthUpdate.Snapshot snapshot -> {
                replace(BookSide.BID, snapshot.bids());
                replace(BookSide.ASK, snapshot.asks());
                status = DepthStatus.AVAILABLE;
                quality = snapshot.quality();
            }
            case MarketDepthUpdate.Changes changes -> {
                if (status != DepthStatus.AVAILABLE) {
                    throw new IllegalStateException("Markttiefe-Änderung ohne gültigen Snapshot.");
                }
                changes.changes().forEach(this::change);
            }
            case MarketDepthUpdate.NotProvided notProvided -> {
                clear();
                status = DepthStatus.NOT_PROVIDED;
                quality = notProvided.quality();
            }
        }
        receivedAt = Optional.of(update.receivedAt());
        return view();
    }

    /** Feed lost: discard every line; only a new snapshot makes the book available again. */
    public MarketDepth interrupt() {
        clear();
        status = DepthStatus.INTERRUPTED;
        return view();
    }

    public MarketDepth view() {
        if (status != DepthStatus.AVAILABLE) {
            return new MarketDepth(listing, status, List.of(), List.of(), quality, receivedAt);
        }
        return new MarketDepth(listing, status,
                BookDepthCalculator.rows(BookSide.BID, sides.get(BookSide.BID)),
                BookDepthCalculator.rows(BookSide.ASK, sides.get(BookSide.ASK)), quality, receivedAt);
    }

    private void replace(BookSide side, List<BookEntry> entries) {
        for (BookEntry entry : entries) requireSide(side, entry);
        List<BookEntry> lines = sides.get(side);
        lines.clear();
        lines.addAll(entries);
    }

    private void change(MarketDepthChange change) {
        switch (change) {
            case MarketDepthChange.Upsert upsert -> {
                BookEntry entry = upsert.entry();
                List<BookEntry> lines = sides.get(entry.side());
                BookEntry.Key key = entry.key();
                lines.removeIf(line -> line.key().equals(key));
                lines.add(entry);
            }
            case MarketDepthChange.Remove remove -> {
                BookEntry.Key key = remove.key();
                sides.get(key.side()).removeIf(line -> line.key().equals(key));
            }
            case MarketDepthChange.Clear clear -> sides.get(clear.side()).clear();
        }
    }

    private void clear() {
        sides.values().forEach(List::clear);
    }

    private static void requireSide(BookSide side, BookEntry entry) {
        if (entry.side() != side) throw new IllegalArgumentException("Entry belongs to the other book side.");
    }
}
