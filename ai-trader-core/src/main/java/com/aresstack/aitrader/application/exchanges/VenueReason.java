package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.defaults.ListingRule;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TradingVenue;
import com.aresstack.aitrader.domain.product.ProductKinds;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Why a security is shown at this venue and not at another one: the user chose it, the settings prefer it, or the program picked
 * it by its own rules.
 *
 * @param words    one sentence, e.g. "Du hast diesen Handelsplatz gewählt."
 * @param settings whether the settings decide about it, so that this is the place to change it
 */
public record VenueReason(String words, boolean settings) {
    private static final VenueReason CAME = new VenueReason("Er war für diesen Wert schon eingestellt, zum Beispiel in der Watchlist.", false);
    private static final String ISSUER = "Hier stellt der Emittent selbst den Kurs.";
    /** "Bei Aktien …" */
    private static final Map<String, String> KINDS = Map.of("Aktie", "Aktien", "Fonds", "Fonds", "ETF", "ETFs", "Optionsschein", "Optionsscheinen", "Zertifikat", "Zertifikaten",
            "Anleihe", "Anleihen", "Index", "Indizes");

    /**
     * @param policy what the user and the program have decided so far; null when that is not known
     * @param venues every venue of the security
     */
    public static VenueReason of(SelectionPolicy policy, Instrument instrument, List<Listing> venues, Listing shown) {
        return of(policy, instrument, venues, shown, List.of());
    }

    /** @param compared what the comparison of the venues has brought, see {@code LiquidVenues} */
    public static VenueReason of(SelectionPolicy policy, Instrument instrument, List<Listing> venues, Listing shown, List<Choice> compared) {
        if (venues.size() == 1 && venues.getFirst().id().equals(shown.id())) return new VenueReason("Nur hier gibt es einen Kurs dafür.", false);
        if (policy == null) return CAME;
        if (TradingVenue.same(policy.remembered().get(instrument.id()), shown.exchangeId())) return new VenueReason("Du hast diesen Handelsplatz gewählt.", false);
        String preferred = policy.preferredExchange();
        if (!preferred.isEmpty() && TradingVenue.same(preferred, shown.exchangeId())) return new VenueReason("Das ist dein bevorzugter Handelsplatz.", true);
        Optional<Choice> choice = compared.stream().filter(found -> found.listing().id().equals(shown.id())).findFirst();
        if (choice.isPresent()) return new VenueReason(words(choice.get(), venues), true);
        if (is(policy.chooseListing(instrument, venues, ListingRule.Purpose.MARKET_DATA, null), shown)) {
            // The preferred one comes first; that another one was taken means that the security is not traded there.
            String instead = preferred.isEmpty() ? "" : "An deinem bevorzugten Platz " + TradingVenue.nameOf(preferred) + " gibt es ihn nicht. ";
            return new VenueReason(instead + byRule(policy, instrument, shown), true);
        }
        if (is(policy.chartListing(instrument, venues), shown)) return new VenueReason("Der Chart beginnt nach deinen Einstellungen hier, und dieses Fenster folgt ihm.", true);
        return CAME;
    }

    private static boolean is(Optional<Listing> chosen, Listing shown) {
        return chosen.filter(listing -> listing.id().equals(shown.id())).isPresent();
    }

    private static String words(Choice choice, List<Listing> venues) {
        return switch (choice.basis()) {
            case ISSUER -> ISSUER;
            case SPREAD -> "Hier liegen Geld und Brief am engsten beieinander.";
            // The one an order begins with; the chart may stand in New York at the same time.
            case VOLUME -> choice.listing().currency().equals("EUR") && venues.stream().anyMatch(venue -> !venue.currency().equals("EUR"))
                    ? "Von den Plätzen in Euro wird hier am meisten gehandelt." : "Hier wird am meisten gehandelt.";
        };
    }

    private static String byRule(SelectionPolicy policy, Instrument instrument, Listing shown) {
        if (ProductKinds.issued(instrument) && DirectTrading.at(shown, instrument.issuer())) return ISSUER;
        boolean kind = policy.rules().stream().anyMatch(rule -> !rule.instrumentType().isEmpty() && rule.instrumentType().equalsIgnoreCase(instrument.type())
                && TradingVenue.same(rule.exchangeId(), shown.exchangeId()));
        String among = kind && KINDS.containsKey(instrument.type()) ? "Bei " + KINDS.get(instrument.type()) + " nimmt" : "Hier nimmt";
        return kind || TradingVenue.same(policy.globalExchange(), shown.exchangeId()) ? among + " das Programm " + shown.venue() + ", solange du nichts anderes wählst."
                : "Diesen Platz nennt deine Bank zuerst.";
    }
}
