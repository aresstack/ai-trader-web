package com.aresstack.aitrader.domain.ideas;

import java.util.Locale;

/**
 * The security an idea is about: enough to find it again and to show it, without the broker's listing data.
 *
 * @param isin         the ISIN; empty only when the broker knows the security by its own id alone
 * @param instrumentId the broker's id; empty until it was looked up
 * @param symbol       ticker of the home market; empty when unknown
 * @param currency     currency of the prices the idea is stated in, that of the home market
 * @param market       id of the home market the prices come from, e.g. {@code us}
 * @param sector       the branch in plain German; empty when unknown
 */
public record IdeaSecurity(String isin, String instrumentId, String symbol, String name, String currency, String market, String sector) {
    public IdeaSecurity {
        isin = clean(isin).toUpperCase(Locale.ROOT);
        instrumentId = clean(instrumentId);
        if (isin.isEmpty() && instrumentId.isEmpty()) throw new IllegalArgumentException("A security needs an ISIN or an instrument id.");
        symbol = clean(symbol);
        name = clean(name).isEmpty() ? (isin.isEmpty() ? instrumentId : isin) : clean(name);
        currency = clean(currency).toUpperCase(Locale.ROOT);
        market = clean(market);
        sector = clean(sector);
    }

    private static String clean(String text) {
        return text == null ? "" : text.strip();
    }

    /** What makes it the same security: the ISIN, else the broker's id. */
    public String key() {
        return isin.isEmpty() ? instrumentId : isin;
    }

    public boolean same(IdeaSecurity other) {
        return other != null && key().equals(other.key());
    }

    /** Whether a typed text or an id names this security. */
    public boolean named(String text) {
        String wanted = clean(text);
        return !wanted.isEmpty() && (wanted.equalsIgnoreCase(isin) || wanted.equalsIgnoreCase(instrumentId)
                || wanted.equalsIgnoreCase(symbol) || wanted.equalsIgnoreCase(name));
    }

    public IdeaSecurity withSector(String newSector) {
        return new IdeaSecurity(isin, instrumentId, symbol, name, currency, market, newSector);
    }
}
