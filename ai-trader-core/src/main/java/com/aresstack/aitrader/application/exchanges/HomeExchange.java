package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.world.MarketCentre;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The exchange on which the price of a security is made, and whether it trades: New York for an American share, Xetra for
 * a German one, and for a product the exchange of what it follows. While it is closed nobody can hedge there, so everybody
 * who still quotes the security elsewhere quotes it further apart.
 *
 * @param name how people call it, e.g. "New York"
 */
public record HomeExchange(String name, VenueSession session) {
    /** Countries whose exchange keeps the hours of Paris. */
    private static final Map<String, String> LIKE_PARIS = Map.of("NL", "Amsterdam", "BE", "Brüssel", "PT", "Lissabon", "IT", "Mailand", "ES", "Madrid",
            "AT", "Wien");

    private static final class Centres {
        static final List<MarketCentre> ALL = MarketCentres.major();

        static TradingCalendar calendar(String id) {
            return ALL.stream().filter(found -> found.id().equals(id)).findFirst().orElseThrow().calendar();
        }
    }

    /**
     * @param security a share or an index; for a product the security behind it
     * @param venues   the venues known for it, for a security whose ISIN does not name its country
     */
    public static Optional<HomeExchange> of(Instrument security, Collection<Listing> venues, Instant now) {
        String isin = security.isin().strip().toUpperCase(Locale.ROOT);
        String country = isin.length() == 12 ? isin.substring(0, 2) : "";
        if (country.equals("DE")) return Optional.of(xetra(now));
        Optional<MarketCentre> centre = country.isEmpty() ? Optional.empty()
                : Centres.ALL.stream().filter(found -> found.countryCode().equals(country)).findFirst();
        if (centre.isPresent()) return centre.map(found -> new HomeExchange(found.city(), VenueSession.at(found.calendar(), now)));
        // Many large companies sit in the Netherlands, Ireland or on an island and trade in New York all the same.
        if (venues.stream().anyMatch(HomeExchange::american)) {
            return Optional.of(new HomeExchange("New York", VenueSession.at(Centres.calendar("newyork"), now)));
        }
        if (LIKE_PARIS.containsKey(country)) {
            return Optional.of(new HomeExchange(LIKE_PARIS.get(country), VenueSession.at(Centres.calendar("paris"), now)));
        }
        return venues.stream().anyMatch(VenueSession::xetra) ? Optional.of(xetra(now)) : Optional.empty();
    }

    /**
     * The exchange that moves a security: for a product the one of what it follows. Empty while that is not known, because
     * then nothing can be said about when the product is quoted closely.
     *
     * @param venues the venues of the security itself
     */
    public static Optional<HomeExchange> of(ProductLink link, Collection<Listing> venues, Instant now) {
        if (!link.product()) return of(link.subject(), venues, now);
        return link.known() ? of(link.subject(), link.listing().stream().toList(), now) : Optional.empty();
    }

    private static HomeExchange xetra(Instant now) {
        return new HomeExchange("Xetra", VenueSession.at(VenueCalendars.of("ETR"), now));
    }

    static boolean american(Listing listing) {
        String venue = listing.venue().toLowerCase(Locale.ROOT);
        return HomeMarket.US.exchangeIds().contains(listing.exchangeId().strip().toUpperCase(Locale.ROOT))
                || HomeMarket.US.venueWords().stream().anyMatch(venue::contains);
    }

    /** Whether this is the home exchange itself. */
    public boolean is(Listing listing) {
        return name.equals("Xetra") ? VenueSession.xetra(listing) : name.equals("New York") && american(listing);
    }

    public boolean closed() {
        return session.closed();
    }
}
