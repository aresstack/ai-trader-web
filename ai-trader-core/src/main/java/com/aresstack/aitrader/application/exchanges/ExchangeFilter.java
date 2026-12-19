package com.aresstack.aitrader.application.exchanges;

import java.util.Locale;

/**
 * Row filter of the venue comparison.
 *
 * @param venueText   part of the venue name or exchange id; blank shows all
 * @param currency    ISO code to restrict to; blank shows all currencies
 * @param onlyCurrent hide venues whose data is stale, still missing or failed
 */
public record ExchangeFilter(String venueText, String currency, boolean onlyCurrent) {
    public static final ExchangeFilter ALL = new ExchangeFilter("", "", false);

    public ExchangeFilter {
        venueText = venueText == null ? "" : venueText.strip();
        currency = currency == null ? "" : currency.strip();
    }

    public boolean test(VenueQuote row) {
        if (!venueText.isEmpty()) {
            String needle = venueText.toLowerCase(Locale.ROOT);
            if (!row.listing().venue().toLowerCase(Locale.ROOT).contains(needle)
                    && !row.listing().exchangeId().toLowerCase(Locale.ROOT).contains(needle)) return false;
        }
        if (!currency.isEmpty() && !currency.equalsIgnoreCase(row.currency())) return false;
        return !onlyCurrent || row.freshness().usable();
    }

    public ExchangeFilter withVenueText(String value) {
        return new ExchangeFilter(value, currency, onlyCurrent);
    }

    public ExchangeFilter withCurrency(String value) {
        return new ExchangeFilter(venueText, value, onlyCurrent);
    }

    public ExchangeFilter withOnlyCurrent(boolean value) {
        return new ExchangeFilter(venueText, currency, value);
    }
}
