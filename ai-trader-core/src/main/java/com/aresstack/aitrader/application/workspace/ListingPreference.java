package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Optional;

/** Choose the listing to show when an instrument offers several venues. */
@FunctionalInterface
public interface ListingPreference {
    Optional<Listing> choose(List<Listing> listings);

    static ListingPreference first() {
        return listings -> listings.isEmpty() ? Optional.empty() : Optional.of(listings.get(0));
    }
}
