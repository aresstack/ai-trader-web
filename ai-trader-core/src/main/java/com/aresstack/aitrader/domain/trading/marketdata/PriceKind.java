package com.aresstack.aitrader.domain.trading.marketdata;

/** What a price of an underlying is, as opposed to how fresh it is. */
public enum PriceKind {
    /** Bid and ask of a venue the broker delivers; the only kind an order may rest on. */
    VENUE_QUOTE("Handelsplatzkurs", 100, true),
    /** The issuer's own indication of the underlying, shown next to one of its products. */
    ISSUER_INDICATION("Emittentenindikation", 70, false),
    /** Reconstructed from the quote of a linear product: price divided by the ratio. */
    DERIVED_LINEAR("abgeleitet aus linearem Produkt", 60, false),
    /** Reconstructed from a knock-out product: intrinsic value only, the premium is ignored. */
    DERIVED_APPROXIMATE("grobe Näherung aus Hebelprodukt", 20, false),
    /** A value read from a third-party web source, e.g. a screener. */
    THIRD_PARTY("Fremdquelle", 40, false);

    private final String label;
    private final int rank;
    private final boolean canBeTradable;

    PriceKind(String label, int rank, boolean canBeTradable) {
        this.label = label;
        this.rank = rank;
        this.canBeTradable = canBeTradable;
    }

    public String label() {
        return label;
    }

    /** Base preference between kinds of equal freshness; higher is better. */
    public int rank() {
        return rank;
    }

    /** Whether a price of this kind can be one the user can trade at. */
    public boolean canBeTradable() {
        return canBeTradable;
    }

    /** Whether the price was calculated from another instrument rather than observed for the underlying. */
    public boolean derived() {
        return this == DERIVED_LINEAR || this == DERIVED_APPROXIMATE;
    }
}
