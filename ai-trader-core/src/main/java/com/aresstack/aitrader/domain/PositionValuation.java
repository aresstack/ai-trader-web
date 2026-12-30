package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One depot position joined with instrument details and a current quote.
 *
 * <p>Amounts in {@code currency} (the portfolio currency) are never mixed with the quote, which
 * stays in the listing currency. {@code valueSource} says whether the position value is the
 * broker's figure or was calculated here; a calculated figure is never shown as a broker value.
 *
 * @param instrument          resolved instrument details; null while unknown
 * @param listing             listing of the quote; null while unknown
 * @param lastPrice           last price in the listing currency; null without a quote
 * @param priceTime           time of the last price; null when the provider does not report it
 * @param priceQuality        provider quality code of the quote, e.g. realtime or delayed
 * @param priceStatus         whether the quote is current, stale or missing
 * @param costBasis           average cost × quantity × price factor; null when not derivable
 * @param marketValue         position value in {@code currency}; null when unknown
 * @param valueSource         origin of {@code marketValue}
 * @param unrealisedProfit    marketValue − costBasis; null when either is missing
 * @param unrealisedProfitPercent unrealisedProfit relative to the cost basis, in percent
 * @param bid                 bid of the listing; null without one
 * @param ask                 ask of the listing; null without one
 * @param basis               which price the broker's value corresponds to; null when not derivable
 */
public record PositionValuation(AccountPosition position, String currency, Instrument instrument,
                                Listing listing, BigDecimal lastPrice, Instant priceTime,
                                String priceQuality, PriceStatus priceStatus, BigDecimal costBasis,
                                BigDecimal marketValue, ValueSource valueSource,
                                BigDecimal unrealisedProfit, BigDecimal unrealisedProfitPercent,
                                BigDecimal bid, BigDecimal ask, Basis basis) {
    public PositionValuation {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(priceStatus, "priceStatus");
        Objects.requireNonNull(valueSource, "valueSource");
        priceQuality = priceQuality == null ? "" : priceQuality;
    }

    /** Freshness of the quote that accompanies a position. */
    public enum PriceStatus { CURRENT, STALE, MISSING }

    /** Where the position value comes from. */
    public enum ValueSource { BROKER, CALCULATED, NONE }

    /** A price of the quote that a broker value can correspond to. */
    public enum BasisPrice { BID, MID, ASK, LAST }

    /**
     * The price per unit behind the broker's value, and which prices of the quote give that value
     * to the cent, converted into the portfolio currency where the quote is in another one. The broker does not say how it values; this is read from the figures. An empty
     * set means that no price of the shown listing fits, e.g. another venue or an older price.
     *
     * @param unitPrice broker value ÷ (quantity × price factor)
     * @param matches   prices of the quote that reproduce the broker value
     * @param atBid     position value at the bid; null without a bid
     * @param atMid     position value at the middle of bid and ask; null without both
     * @param atAsk     position value at the ask; null without an ask
     */
    public record Basis(BigDecimal unitPrice, java.util.Set<BasisPrice> matches,
                        BigDecimal atBid, BigDecimal atMid, BigDecimal atAsk) {
        public Basis {
            Objects.requireNonNull(unitPrice, "unitPrice");
            matches = matches == null ? java.util.Set.of() : java.util.Collections.unmodifiableSet(
                    new java.util.LinkedHashSet<>(matches));
        }
    }

    public Optional<Basis> basisIfKnown() { return Optional.ofNullable(basis); }

    public Optional<Instrument> instrumentIfKnown() { return Optional.ofNullable(instrument); }

    /** Name for display: the instrument name, otherwise the broker's instrument id. */
    public String displayName() {
        if (instrument != null && instrument.name() != null && !instrument.name().isBlank()) return instrument.name();
        return position.instrumentId() == null ? "" : position.instrumentId();
    }

    /** Currency of {@link #lastPrice()}: the listing currency when known. */
    public String priceCurrency() {
        return listing == null ? "" : listing.currency();
    }
}
