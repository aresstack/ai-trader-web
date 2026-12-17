package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * Describes one tradable instrument independent of a concrete listing.
 *
 * @param symbol optional display symbol supplied by the provider
 * @param type   optional display category; empty when the provider data is not conclusive
 * @param issuer optional issuer name, e.g. for certificates; empty when unknown
 */
public record Instrument(String id, String name, String venue, String currency,
                         String isin, String wkn, BigDecimal priceFactor,
                         List<String> exchangeIds, String symbol, String type, String issuer) {
    public Instrument {
        venue = venue == null ? "" : venue;
        currency = currency == null ? "" : currency;
        isin = isin == null ? "" : isin;
        wkn = wkn == null ? "" : wkn;
        exchangeIds = exchangeIds == null ? List.of() : List.copyOf(exchangeIds);
        symbol = symbol == null ? "" : symbol;
        type = type == null ? "" : type;
        issuer = issuer == null ? "" : issuer;
    }

    public Instrument(String id, String name, String venue, String currency,
                      String isin, String wkn, BigDecimal priceFactor, List<String> exchangeIds,
                      String symbol, String type) {
        this(id, name, venue, currency, isin, wkn, priceFactor, exchangeIds, symbol, type, "");
    }

    public Instrument(String id, String name, String venue, String currency,
                      String isin, String wkn, BigDecimal priceFactor, List<String> exchangeIds) {
        this(id, name, venue, currency, isin, wkn, priceFactor, exchangeIds, "", "");
    }

    public Instrument(String id, String name, String venue, String currency) {
        this(id, name, venue, currency, "", "", BigDecimal.ONE, List.of());
    }
}
