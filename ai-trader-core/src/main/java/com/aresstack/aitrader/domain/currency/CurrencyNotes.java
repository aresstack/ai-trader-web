package com.aresstack.aitrader.domain.currency;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.RoundingMode;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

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

    /** "Ergebnis geteilt: Kurs +81,00 EUR, Währung −90,00 EUR (US-Dollar)." */
    public static Finding effect(Money price, Money exchange, String foreign) {
        return effect(price, exchange, List.of(foreign));
    }

    /** The same for a sum over positions that depend on several currencies. */
    public static Finding effect(Money price, Money exchange, Collection<String> foreign) {
        return Finding.info(EFFECT, "Ergebnis geteilt: Kurs " + signed(price) + ", Währung " + signed(exchange) + " ("
                + foreign.stream().map(CurrencyNotes::name).collect(Collectors.joining(", ")) + ").");
    }

    /** The German name of a currency, e.g. "US-Dollar"; the code itself when it is not known. */
    public static String name(String currency) {
        String code = CurrencyUnit.of(currency).map(CurrencyUnit::currency).orElse(currency == null ? "" : currency);
        try {
            return Currency.getInstance(code).getDisplayName(Locale.GERMAN);
        } catch (IllegalArgumentException unknown) {
            return code;
        }
    }

    /** An amount of a result with its sign and cents, e.g. "−1.090,00 EUR". */
    public static String signed(Money money) {
        boolean loss = money.amount().setScale(2, RoundingMode.HALF_UP).signum() < 0;
        return (loss ? "−" : "+") + String.format(Locale.GERMANY, "%,.2f", money.amount().abs()) + " " + money.currency();
    }
}
