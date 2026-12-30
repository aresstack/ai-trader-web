package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TradingVenue;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The market a group of securities is at home in. It decides which of a security's listings
 * carries the prices and, above all, the volume that market screens refer to: an American share
 * trades millions of units in New York and a few hundred at a German venue.
 *
 * @param id          stable id, also the folder of stored series
 * @param currency    trading currency of the home market
 * @param exchangeIds exchange ids of the home venues, best first; the other codes of a German exchange count as well
 * @param venueWords  lower-case words that mark a home venue in a listing's venue name
 * @param zone        time zone that decides which day a bar belongs to
 */
public record HomeMarket(String id, String label, String currency, List<String> exchangeIds, List<String> venueWords, ZoneId zone) {
    /** New York Stock Exchange, Nasdaq and NYSE American. */
    public static final HomeMarket US = new HomeMarket("us", "US-Börsen", "USD",
            List.of("NYSE", "NNM", "NASDAQ", "NAS", "AMEX", "NYS"), List.of("nyse", "nasdaq", "new york", "amex"),
            ZoneId.of("America/New_York"));
    /** Xetra; Frankfurt only for what Xetra does not trade. */
    public static final HomeMarket GERMANY = new HomeMarket("de", "Xetra", "EUR",
            List.of("XTR", "FRA"), List.of("xetra", "frankfurt"), ZoneId.of("Europe/Berlin"));

    public HomeMarket {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(zone, "zone");
        label = label == null ? id : label;
        currency = currency == null ? "" : currency;
        exchangeIds = List.copyOf(exchangeIds);
        venueWords = List.copyOf(venueWords);
    }

    /**
     * The home listing among a security's listings: a known home venue first, otherwise the first
     * listing in the home currency. Empty when the security is only listed abroad.
     */
    public Optional<Listing> choose(List<Listing> listings) {
        for (String exchange : exchangeIds) {
            for (Listing listing : listings) if (TradingVenue.same(listing.exchangeId(), exchange) && currencyFits(listing)) return Optional.of(listing);
        }
        for (Listing listing : listings) {
            String venue = listing.venue().toLowerCase(Locale.ROOT);
            if (currencyFits(listing) && venueWords.stream().anyMatch(venue::contains)) return Optional.of(listing);
        }
        if (currency.isEmpty()) return Optional.empty();
        return listings.stream().filter(listing -> currency.equalsIgnoreCase(listing.currency())).findFirst();
    }

    /**
     * Whether a home listing only stands in for the main venue, as Frankfurt does for Xetra: its prices will do, but hardly
     * anybody trades there. New York's exchanges are equals, none stands in for another.
     */
    public boolean standIn(Listing listing) {
        return !exchangeIds.isEmpty() && TradingVenue.of(exchangeIds.getFirst()).filter(main -> !TradingVenue.of(listing.exchangeId()).equals(Optional.of(main))).isPresent();
    }

    /** A venue that quotes in another currency is not the home venue, whatever it is called. */
    private boolean currencyFits(Listing listing) {
        return currency.isEmpty() || listing.currency().isBlank() || currency.equalsIgnoreCase(listing.currency());
    }
}
