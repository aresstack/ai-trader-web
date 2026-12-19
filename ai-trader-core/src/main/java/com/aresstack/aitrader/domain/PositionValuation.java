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
 */
public record PositionValuation(AccountPosition position, String currency, Instrument instrument,
                                Listing listing, BigDecimal lastPrice, Instant priceTime,
                                String priceQuality, PriceStatus priceStatus, BigDecimal costBasis,
                                BigDecimal marketValue, ValueSource valueSource,
                                BigDecimal unrealisedProfit, BigDecimal unrealisedProfitPercent) {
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
