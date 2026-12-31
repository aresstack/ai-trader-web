package com.aresstack.aitrader.application.venue;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * At which venue a security is best looked at when nobody has chosen one. No venue is preferred by its name: what counts is what
 * is known about each of them.
 *
 * <ol>
 * <li>A warrant or a certificate: its issuer, who quotes it all day but counts no trades. While he quotes nothing and somebody
 * else does, that one.</li>
 * <li>Everything else: where most was traded, over the same days for all.</li>
 * <li>Where nobody counts trades: where bid and ask lie closest together.</li>
 * </ol>
 *
 * Empty when nothing is known that would tell them apart.
 */
public final class VenueRanking {
    /** What decided. */
    public enum Basis { ISSUER, VOLUME, SPREAD }

    public record Choice(Listing listing, Basis basis) {
    }

    /**
     * What is known about a venue.
     *
     * @param direct trading with the issuer or another bank instead of at an exchange
     * @param traded pieces traded during the days compared; null when nobody knows
     * @param bid    what is offered for it now; null when nobody buys or the price is old
     * @param ask    what it costs now; null when nobody sells or the price is old
     */
    public record Facts(Listing listing, boolean direct, BigDecimal traded, BigDecimal bid, BigDecimal ask) {
        private boolean quoted() {
            return positive(bid) && positive(ask) && ask.compareTo(bid) >= 0;
        }

        /** Part of the price that lies between bid and ask, so that prices in different currencies compare. */
        private BigDecimal gap() {
            return ask.subtract(bid).divide(ask.add(bid), MathContext.DECIMAL64);
        }
    }

    private VenueRanking() {
    }

    /** @param product whether a bank has issued it on another security */
    public static Optional<Choice> best(boolean product, List<Facts> venues) {
        if (product && venues.stream().anyMatch(Facts::direct)) {
            // An issuer who only buys back still says what a sale brings.
            Optional<Facts> issuer = closest(venues, Facts::direct).or(() -> venues.stream().filter(venue -> venue.direct() && positive(venue.bid())).findFirst());
            if (issuer.isPresent()) return choice(issuer, Basis.ISSUER);
            Optional<Facts> other = closest(venues, venue -> !venue.direct());
            return other.isPresent() ? choice(other, Basis.SPREAD) : choice(venues.stream().filter(Facts::direct).findFirst(), Basis.ISSUER);
        }
        // max takes the last of equals, but the first one is what the broker names first.
        Optional<Facts> busiest = venues.stream().filter(venue -> !venue.direct() && positive(venue.traded()))
                .reduce((best, next) -> next.traded().compareTo(best.traded()) > 0 ? next : best);
        return busiest.isPresent() ? choice(busiest, Basis.VOLUME) : choice(closest(venues, venue -> true), Basis.SPREAD);
    }

    private static Optional<Facts> closest(List<Facts> venues, Predicate<Facts> among) {
        return venues.stream().filter(among).filter(Facts::quoted).min(Comparator.comparing(Facts::gap));
    }

    private static Optional<Choice> choice(Optional<Facts> venue, Basis basis) {
        return venue.map(found -> new Choice(found.listing(), basis));
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }
}
