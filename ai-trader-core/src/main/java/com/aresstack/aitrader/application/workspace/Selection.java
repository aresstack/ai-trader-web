package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.Objects;
import java.util.Optional;

/**
 * Instrument chosen for a selection group, optionally narrowed to one listing.
 *
 * @param listing     may be null while listings are still being resolved
 * @param venueChosen this very listing is meant: the user picked it, or a chart window took it as the one that suits
 *                    charts. Otherwise it is only the usual one, and a linked chart may look for a better one
 */
public record Selection(Instrument instrument, Listing listing, boolean venueChosen) {
    public Selection {
        Objects.requireNonNull(instrument, "instrument");
        if (listing != null && !listing.instrumentId().equals(instrument.id())) {
            throw new IllegalArgumentException("Listing does not belong to the selected instrument.");
        }
    }

    public Selection(Instrument instrument, Listing listing) {
        this(instrument, listing, false);
    }

    public Optional<Listing> listingIfKnown() {
        return Optional.ofNullable(listing);
    }

    /** The same instrument at the venue the user picked. */
    public Selection withListing(Listing value) {
        return new Selection(instrument, value, true);
    }
}
