package com.aresstack.aitrader.domain.pullback;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.Objects;

/**
 * A stock that has fallen.
 *
 * @param instrument the broker's instrument; its list of venues may be incomplete until it was looked up
 * @param listing    where the prices come from
 * @param sector     the sector it belongs to; empty when none is known
 * @param market     id of its home market, as in the store of daily prices
 */
public record PullbackStock(String isin, String name, Instrument instrument, Listing listing, String sector, String market) {
    public PullbackStock {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(listing, "listing");
        name = name == null || name.isBlank() ? isin : name.strip();
        sector = sector == null ? "" : sector.strip();
        market = market == null ? "" : market;
    }

    /** The broker's short symbol; empty when it states none. */
    public String symbol() {
        return instrument.symbol();
    }

    public String currency() {
        return listing.currency();
    }

    public PullbackStock with(Instrument known) {
        return new PullbackStock(isin, name, known, listing, sector, market);
    }
}
