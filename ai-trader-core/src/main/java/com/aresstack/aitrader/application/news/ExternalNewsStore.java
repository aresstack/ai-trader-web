package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Keeps the last valid list per listing, with the first observation of every item. */
public interface ExternalNewsStore {
    /**
     * @param fetchedAt when the list was read from the source
     */
    record Listing(Instant fetchedAt, List<ExternalNewsItem> items) {
        public Listing {
            items = List.copyOf(items);
        }
    }

    /** @param key listing key, e.g. {@code "finviz/market"} or {@code "finviz/company/DEMO"} */
    Optional<Listing> read(String key);

    void write(String key, Listing listing);

    /** Forgets everything when the application closes; for tests and for running without a data folder. */
    static ExternalNewsStore inMemory() {
        java.util.Map<String, Listing> values = new java.util.concurrent.ConcurrentHashMap<>();
        return new ExternalNewsStore() {
            @Override public Optional<Listing> read(String key) { return Optional.ofNullable(values.get(key)); }
            @Override public void write(String key, Listing listing) { values.put(key, listing); }
        };
    }
}
