package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * What a practice account remembers of an instrument it holds or has orders for, so the depot can
 * be shown and valued without a connection.
 *
 * @param listing        the venue it was last traded at; its bid values the position
 * @param price          the last known price; {@code null} before the first one
 * @param terms          contract terms of a product; {@code null} for a share or while unknown
 * @param termsReadAt    when the terms were last looked for; {@code null} when never
 * @param watchedUntil   until when the underlying was watched for a knock-out; {@code null} before the first look
 */
public record PracticeInstrument(Instrument instrument, Listing listing, Price price, DerivativeTerms terms, Instant termsReadAt,
                                 Instant watchedUntil) {
    /**
     * @param bid     price a sale would bring; the last price where the venue quotes no bid
     * @param last    last traded price; {@code null} when unknown
     * @param perEuro units of the listing currency per euro at that moment; {@code null} when unknown
     */
    public record Price(BigDecimal bid, BigDecimal last, Instant time, BigDecimal perEuro) {
        public Price {
            Objects.requireNonNull(bid, "bid");
        }
    }

    public PracticeInstrument {
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(listing, "listing");
    }

    public static PracticeInstrument of(Instrument instrument, Listing listing) {
        return new PracticeInstrument(instrument, listing, null, null, null, null);
    }

    public PracticeInstrument at(Listing venue) {
        return venue.id().equals(listing.id()) ? this
                : new PracticeInstrument(instrument, venue, null, terms, termsReadAt, watchedUntil);
    }

    public PracticeInstrument priced(Price value) {
        return new PracticeInstrument(instrument, listing, value, terms, termsReadAt, watchedUntil);
    }

    public PracticeInstrument withTerms(DerivativeTerms value, Instant readAt) {
        return new PracticeInstrument(instrument, listing, price, value, readAt, watchedUntil);
    }

    public PracticeInstrument watchedUntil(Instant until) {
        return new PracticeInstrument(instrument, listing, price, terms, termsReadAt, until);
    }

    /** Pieces times price gives the value only with this factor, e.g. 0.01 for a quotation in percent. */
    public BigDecimal factor() {
        BigDecimal factor = listing.priceFactor() == null ? instrument.priceFactor() : listing.priceFactor();
        return factor == null || factor.signum() <= 0 ? BigDecimal.ONE : factor;
    }

    /** The unit its prices are written in, e.g. "GBX" for pence, a hundredth of a pound. */
    public String currency() {
        String written = listing.currency().strip();
        return written.isEmpty() ? "EUR" : CurrencyUnit.of(written).map(CurrencyUnit::code).orElse(written);
    }
}
