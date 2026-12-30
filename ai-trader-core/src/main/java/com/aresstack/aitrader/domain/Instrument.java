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

    /** Whether both are the same paper, whatever else is known about them: same provider id or same ISIN. */
    public boolean sameAs(Instrument other) {
        if (other == null) return false;
        if (id != null && id.equals(other.id)) return true;
        String known = InstrumentCode.isin(this);
        return !known.isEmpty() && known.equals(InstrumentCode.isin(other));
    }

    /**
     * Whether the instrument is an index (DAX, S&amp;P 500 …): the provider calls it so, it is quoted in
     * points, or only on the index pseudo venue. Indices have no analysts, company profile or orders.
     */
    public boolean isIndex() {
        String category = type.strip().toLowerCase(java.util.Locale.ROOT);
        // Exact words: an "Indexzertifikat" or "Index-Fonds" is a security, not an index.
        if (List.of("index", "indizes", "indices", "indexes").contains(category)) return true;
        // Indices are quoted in points, never in a currency.
        if (currency.strip().toUpperCase(java.util.Locale.ROOT).startsWith("PKT")) return true;
        return !exchangeIds.isEmpty() && exchangeIds.stream().allMatch("IX"::equalsIgnoreCase);
    }
}
