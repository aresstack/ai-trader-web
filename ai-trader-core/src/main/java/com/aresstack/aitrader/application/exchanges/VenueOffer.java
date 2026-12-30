package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.OrderValue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What one order would cost or bring at one venue.
 *
 * @param quote    the venue with what its own ticker delivered
 * @param direct   the trade is made with the issuer or a trading partner, not at an exchange
 * @param session  whether the venue trades now
 * @param price    the side of the quote the order meets: the ask for a purchase, the bid for a sale
 * @param value    what the order comes to; empty without a price
 * @param standing how far the price can be had
 * @param rank     1 for the best venue; 0 for one that cannot be compared
 * @param behind   how much more the order costs here than at the best venue, or how much less it brings; empty for a
 *                 venue whose price stands differently, e.g. that of a closed exchange beside an open one
 */
public record VenueOffer(VenueQuote quote, boolean direct, VenueSession session, Optional<Quote> price, Optional<OrderValue> value,
                         Standing standing, int rank, Optional<Money> behind) {
    /** How far a venue's price can be had, best first. */
    public enum Standing {
        /** The venue trades, its price is current and nothing says that it does not hold for the whole order. */
        NOW,
        /** The price is current, but the venue shows fewer pieces than the order needs. */
        PARTLY,
        /** The venue trades, but its prices arrive some minutes late: the real one may be another. */
        DELAYED,
        /** The venue is closed or has not sent a price for a while: this is the last one. */
        BEFORE,
        /** No price for this side. */
        NONE
    }

    public VenueOffer {
        Objects.requireNonNull(quote, "quote");
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(standing, "standing");
        price = price == null ? Optional.empty() : price;
        value = value == null ? Optional.empty() : value;
        behind = behind == null ? Optional.empty() : behind;
    }

    public Listing listing() {
        return quote.listing();
    }

    /** Pieces the venue shows at this price; empty when it does not say. */
    public Optional<BigDecimal> pieces() {
        return price.map(Quote::size).filter(size -> size.signum() > 0);
    }

    /** When the price was made; the newest time of the quote when this side has none of its own. */
    public Optional<Instant> priceTime() {
        return price.map(Quote::time).or(quote::quoteTime);
    }

    VenueOffer ranked(int place, Optional<Money> difference) {
        return new VenueOffer(quote, direct, session, price, value, standing, place, difference);
    }
}
