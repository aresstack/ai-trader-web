package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.product.ProductLink;

import java.time.Instant;
import java.time.ZoneId;

/**
 * What a list of venues says beside a name, so that the right one is found without trying them all: how much is traded there today,
 * for a warrant how far bid and ask lie apart, or why there is no good price.
 *
 * @param words  a few words, e.g. "49.567 Stück", "Spanne 2 Cent", "geschlossen"
 * @param usable whether there is a price to go by
 */
public record VenueMark(String words, boolean usable) {
    public static VenueMark of(VenueQuote quote, ProductLink link, Instant now, ZoneId zone) {
        KnownPrice price = KnownPrice.of(quote, link, now, zone);
        if (quote.freshness() == Freshness.WAITING) return new VenueMark(price.remark(), true);
        boolean usable = price.price().isPresent() && (price.freshness() == Freshness.CURRENT || price.freshness() == Freshness.DELAYED);
        String words = VenueOffers.session(link.instrument(), quote, now).closed() ? "geschlossen" : !price.remark().isEmpty() ? price.remark()
                : price.pieces().map(pieces -> QuoteText.volume(pieces) + " Stück").orElseGet(() -> sides(quote, price.direct()));
        return new VenueMark(words, usable);
    }

    /** How far bid and ask lie apart, or which of them is missing. */
    private static String sides(VenueQuote quote, boolean direct) {
        if (quote.spread().isPresent()) return "Spanne " + QuoteText.gap(quote.spread().get(), quote.currency());
        return quote.bid().isPresent() ? direct ? "kauft nur zurück" : "kein Verkäufer" : quote.ask().isPresent() ? "kein Käufer" : "";
    }
}
