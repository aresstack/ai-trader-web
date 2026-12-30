package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * What stands behind a warrant, a certificate or a knock-out product. Such a product moves because its underlying
 * does, and news and dates are about the underlying.
 */
@FunctionalInterface
public interface Underlyings {
    /**
     * @param instrument the underlying; null while only the terms are known
     * @param listing    where its price comes from; null when unknown
     * @param expiry     the last day of the product; null when it has none or it is not known
     * @param barrier    price of the underlying at which the product is knocked out; null for none
     */
    record Behind(Instrument instrument, Listing listing, LocalDate expiry, BigDecimal barrier) {
    }

    /** Empty for a share, and as long as nothing is known. Never waits; what is missing is fetched meanwhile. */
    Optional<Behind> of(Instrument security);

    /**
     * How the user's holding of a product stands, in one or two sentences: what the share has to do until the last day,
     * what a quiet day costs. Empty for a share, and as long as it is not known. Never waits either.
     */
    default Optional<String> situation(Instrument product) {
        return Optional.empty();
    }

    /** Knows nothing about any product. */
    static Underlyings none() {
        return security -> Optional.empty();
    }
}
