package com.aresstack.aitrader.domain.currency;

import com.aresstack.aitrader.domain.trading.Finding;

/** What a calculation says about the exchange rate it used or missed, in the same words everywhere. */
public final class CurrencyNotes {
    /** Amounts of another currency were converted; the message names the rate and where it comes from. */
    public static final String CONVERTED = "CURRENCY_CONVERTED";
    /** A result in two parts: what the price did and what the exchange rate did. */
    public static final String EFFECT = "CURRENCY_EFFECT";

    private CurrencyNotes() {
    }

    /** "Umgerechnet mit 1 EUR = 1,0662 USD (Referenzkurs der EZB vom 29.12.2026)." */
    public static Finding converted(ExchangeRate rate) {
        return Finding.info(CONVERTED, "Umgerechnet mit " + rate.text() + (rate.origin().isEmpty() ? "" : " (" + rate.origin() + ")") + ".");
    }

    /** @param reason why there is no rate, as the service for exchange rates states it */
    public static Finding missing(String reason) {
        return Finding.warning(Finding.Codes.FX_MISSING, reason);
    }
}
