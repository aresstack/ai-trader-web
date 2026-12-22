package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe holder of the current {@link SelectionPolicy}; persists changes through the store
 * and exposes the market-data venue choice as a {@link ListingPreference}.
 */
public final class Defaults implements ListingPreference {
    private final SelectionPolicyStore store;
    private final AtomicReference<SelectionPolicy> policy = new AtomicReference<>();

    public Defaults(SelectionPolicyStore store, SelectionPolicy fallback) {
        this.store = Objects.requireNonNull(store, "store");
        SelectionPolicy loaded;
        try {
            loaded = store.load().orElse(fallback);
        } catch (RuntimeException failure) {
            loaded = fallback;
        }
        policy.set(Objects.requireNonNull(loaded, "fallback"));
    }

    public SelectionPolicy policy() {
        return policy.get();
    }

    public void update(SelectionPolicy updated) {
        policy.set(Objects.requireNonNull(updated, "updated"));
        store.save(updated);
    }

    @Override public Optional<Listing> choose(Instrument instrument, List<Listing> listings) {
        return policy.get().chooseListing(instrument, listings, ListingRule.Purpose.MARKET_DATA, null);
    }

    public Optional<Listing> choose(Instrument instrument, List<Listing> listings, ListingRule.Purpose purpose,
                                    String perspectiveId) {
        return policy.get().chooseListing(instrument, listings, purpose, perspectiveId);
    }

    /** The venue a chart preselects in its dropdown for a newly opened instrument, if the setting is on. */
    public Optional<Listing> preselectChartListing(List<Listing> available) {
        return policy.get().chartListing(available);
    }

    /** Remember a manual venue choice; no-op when the policy disables remembering. */
    public void rememberManualChoice(String instrumentId, String exchangeId) {
        SelectionPolicy current = policy.get();
        SelectionPolicy updated = current.remember(instrumentId, exchangeId);
        if (updated != current) update(updated);
    }
}
