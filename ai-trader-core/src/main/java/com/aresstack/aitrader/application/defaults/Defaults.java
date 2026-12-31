package com.aresstack.aitrader.application.defaults;

import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.application.venue.LiquidVenues;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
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
    private final LiquidVenues liquid;

    public Defaults(SelectionPolicyStore store, SelectionPolicy fallback) {
        this(store, fallback, null);
    }

    /** @param liquid compares the venues where the user has decided nothing; null for the rules alone */
    public Defaults(SelectionPolicyStore store, SelectionPolicy fallback, LiquidVenues liquid) {
        this.liquid = liquid;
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

    /**
     * The venue for a security the user opens: what he has decided, else the best one of all. Asks the venues, so call it from
     * a worker; {@link #choose} never asks and is meant for whole lists.
     */
    public Optional<Listing> chooseOpened(Instrument instrument, List<Listing> listings) {
        return policy.get().decided(instrument, listings).or(() -> liquid(instrument, listings)).or(() -> choose(instrument, listings));
    }

    /**
     * The venue an order begins with: what the user has decided, else the best one among those in euros, because there he pays
     * no exchange of currency. Asks the venues, so call it from a worker.
     */
    public Optional<Listing> chooseForOrder(Instrument instrument, List<Listing> listings) {
        List<Listing> euro = listings.stream().filter(listing -> "EUR".equalsIgnoreCase(listing.currency())).toList();
        return policy.get().decided(instrument, listings).or(() -> chooseOpened(instrument, euro.isEmpty() ? listings : euro));
    }

    /**
     * The venue a chart preselects in its dropdown for a newly opened instrument: what the user has decided, else the one with
     * the most trading in any currency. Empty when the setting is off or nothing is known. Asks the venues, so call it from a worker.
     */
    public Optional<Listing> preselectChartListing(Instrument instrument, List<Listing> available) {
        if (!policy.get().preselectChartVenue()) return Optional.empty();
        return policy.get().chartListing(instrument, available).or(() -> liquid(instrument, available));
    }

    private Optional<Listing> liquid(Instrument instrument, List<Listing> listings) {
        return liquid == null || instrument == null ? Optional.empty() : liquid.best(instrument, listings).map(Choice::listing);
    }

    /** What the comparison of the venues has brought for a security today, without asking anybody. */
    public List<Choice> compared(Instrument instrument) {
        return liquid == null ? List.of() : liquid.known(instrument);
    }

    /** Remember a manual venue choice; no-op when the policy disables remembering. */
    public void rememberManualChoice(String instrumentId, String exchangeId) {
        SelectionPolicy current = policy.get();
        SelectionPolicy updated = current.remember(instrumentId, exchangeId);
        if (updated != current) update(updated);
    }
}
