package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.marketdata.LinearProduct;

import java.util.List;
import java.util.Objects;

/**
 * Which underlying to price and what may help with it.
 *
 * @param instrument        the underlying as an instrument of the broker; {@code null} when it has no listing there (e.g. an index)
 * @param currency          currency all prices are converted to; empty means the currency of the first available venue quote
 * @param referenceExchange exchange id of the home market, preferred among venues and used for the trading phase; may be empty
 * @param products          products on this underlying whose master data pages may state the issuer's indication
 * @param linearProducts    products the underlying may be calculated back from
 */
public record UnderlyingRequest(UnderlyingId underlying, InstrumentRef instrument, String currency, String referenceExchange,
                                List<InstrumentRef> products, List<LinearProduct> linearProducts) {
    public UnderlyingRequest {
        Objects.requireNonNull(underlying, "underlying");
        currency = currency == null ? "" : currency.strip().toUpperCase(java.util.Locale.ROOT);
        referenceExchange = referenceExchange == null ? "" : referenceExchange;
        products = products == null ? List.of() : List.copyOf(products);
        linearProducts = linearProducts == null ? List.of() : List.copyOf(linearProducts);
    }

    public static UnderlyingRequest of(UnderlyingId underlying, InstrumentRef instrument) {
        return new UnderlyingRequest(underlying, instrument, "", "", List.of(), List.of());
    }

    public UnderlyingRequest withProducts(List<InstrumentRef> products) {
        return new UnderlyingRequest(underlying, instrument, currency, referenceExchange, products, linearProducts);
    }

    public UnderlyingRequest withLinearProducts(List<LinearProduct> linearProducts) {
        return new UnderlyingRequest(underlying, instrument, currency, referenceExchange, products, linearProducts);
    }

    public UnderlyingRequest in(String currency, String referenceExchange) {
        return new UnderlyingRequest(underlying, instrument, currency, referenceExchange, products, linearProducts);
    }

    public String name() {
        return instrument == null ? underlying.value() : instrument.label();
    }
}
