package com.aresstack.aitrader.application.venue;

import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TradingVenue;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.util.List;

/**
 * What a list of venues lacks, in words: a venue the broker names but tells nothing about, and the issuer of a warrant when the
 * broker does not name him at all. Said instead of left out, so that nobody looks for it or takes another price for his.
 */
public final class VenueGaps {
    private VenueGaps() {
    }

    /** One line each, e.g. "Stuttgart: gerade keine Angaben"; empty when nothing is missing. */
    public static List<String> of(Instrument instrument, List<Listing> venues) {
        if (instrument == null || venues.isEmpty()) return List.of();
        List<String> silent = instrument.exchangeIds().stream().filter(code -> venues.stream().noneMatch(venue -> venue.exchangeId().equals(code)))
                .map(code -> TradingVenue.nameOf(code) + ": gerade keine Angaben").toList();
        if (!silent.isEmpty()) return silent;
        return ProductKinds.issued(instrument) && venues.stream().noneMatch(venue -> DirectTrading.at(venue, instrument.issuer()))
                ? List.of("Emittent: Deine Bank liefert keinen Kurs") : List.of();
    }
}
