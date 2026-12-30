package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductLink;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Whether somebody makes prices for a security at one venue right now, and what makes its spread wider: for the windows
 * that show a single venue. An exchange has hours. A warrant is quoted by its issuer alone, who may pause or only take back.
 *
 * @param direct  the price is made by the house the trade is with, the issuer or a partner of the bank, not at an exchange
 * @param quoting whether both prices hold now
 * @param words   one sentence, e.g. "Der Emittent stellt gerade Kurse, bis 22:00."; empty when there is nothing worth saying
 * @param hint    that the home exchange is closed and what this does to the spread; empty when it does nothing
 */
public record VenueNow(boolean direct, boolean quoting, String words, String hint) {

    /** That an exchange is closed and when it opens, e.g. "Geschlossen, öffnet morgen um 09:00."; empty while it trades or nobody knows its hours. */
    public static Optional<String> closed(Instrument instrument, Listing listing, Instant now, ZoneId zone) {
        VenueSession session = VenueSession.at(instrument, listing, now);
        return session.closed() ? Optional.of(closed(VenueText.opens(session, now, zone))) : Optional.empty();
    }

    private static String closed(Optional<String> opens) {
        return "Geschlossen" + opens.map(when -> ", öffnet " + when).orElse("") + ".";
    }

    /**
     * @param quote what the venue has sent, see {@link VenueQuote#of}
     * @param link  the security and, for a product, what it follows
     */
    public static VenueNow of(VenueQuote quote, ProductLink link, SpreadMemory memory, Instant now, ZoneId zone) {
        String issuer = VenueOffers.Order.of(link, OrderDraft.Side.BUY, BigDecimal.ONE).issuer();
        boolean direct = VenueOffers.direct(quote.listing(), issuer);
        String house = link.product() ? "Der Emittent" : quote.listing().venue();
        if (quote.freshness() == Freshness.WAITING) return new VenueNow(direct, false, "", "");
        VenueSession session = VenueOffers.session(link.instrument(), quote, now);
        boolean bid = quote.bid().isPresent(), ask = quote.ask().isPresent();
        if (session.closed()) {
            Optional<String> opens = VenueText.opens(session, now, zone);
            return new VenueNow(direct, false, direct ? opens.map(when -> house + " stellt erst " + when + " wieder Kurse.").orElse(house + " stellt gerade keine Kurse.")
                    : closed(opens), "");
        }
        if (!quote.freshness().usable() || !bid && !ask) {
            return new VenueNow(direct, false, direct ? house + " stellt gerade keine Kurse." : quote.freshness().usable() ? "Gerade will hier niemand kaufen oder verkaufen."
                    : "Gerade kommen hier keine neuen Kurse.", "");
        }
        if (!bid || !ask) {
            return new VenueNow(direct, false, direct ? house + (bid ? " kauft gerade nur zurück." : " verkauft gerade nur.")
                    : bid ? "Gerade bietet hier niemand etwas an." : "Gerade will hier niemand kaufen.", "");
        }
        String until = session.changes().map(end -> QuoteText.session(session, now, zone)).orElse("");
        String words = direct ? house + " stellt gerade Kurse" + (until.isEmpty() ? "." : ", " + until + ".") : until.isEmpty() ? "" : "Geöffnet " + until + ".";
        if (quote.freshness() == Freshness.DELAYED) words = "Die Kurse kommen verzögert an.";
        return new VenueNow(direct, true, words, HomeExchange.of(link, List.of(quote.listing()), now)
                .flatMap(home -> VenueText.withoutHome(home, quote, memory, now, zone)).orElse(""));
    }
}
