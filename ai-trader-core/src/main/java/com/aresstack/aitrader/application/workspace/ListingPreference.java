package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Optional;

/** Choose the listing to show when an instrument offers several venues. */
@FunctionalInterface
public interface ListingPreference {
    Optional<Listing> choose(Instrument instrument, List<Listing> listings);

    static ListingPreference first() {
        return (instrument, listings) -> listings.isEmpty() ? Optional.empty() : Optional.of(listings.get(0));
    }

    /** Prefer one exchange id, otherwise the first listing. */
    static ListingPreference exchange(String exchangeId) {
        return (instrument, listings) -> listings.stream()
                .filter(listing -> listing.exchangeId().equalsIgnoreCase(exchangeId)).findFirst()
                .or(() -> listings.isEmpty() ? Optional.empty() : Optional.of(listings.get(0)));
    }
}
