package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.List;

public record Instrument(String id, String name, String venue, String currency,
                         String isin, String wkn, BigDecimal priceFactor,
                         List<String> exchangeIds) {
    public Instrument {
        venue = venue == null ? "" : venue;
        currency = currency == null ? "" : currency;
        isin = isin == null ? "" : isin;
        wkn = wkn == null ? "" : wkn;
        exchangeIds = exchangeIds == null ? List.of() : List.copyOf(exchangeIds);
    }

    public Instrument(String id, String name, String venue, String currency) {
        this(id, name, venue, currency, "", "", BigDecimal.ONE, List.of());
    }
}
