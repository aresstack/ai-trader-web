package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a share costs and cost, told in the currency a figure about it is stated in: a profit, a dividend or a price
 * target can only be set against a price of the same currency. In Germany the shares of Zurich, London and Tokyo are
 * quoted in euros, while their companies report in francs, pounds and yen.
 *
 * <p>A foreign company with an American ISIN is the exception. It trades as a depositary receipt, which may stand for
 * several shares or for a part of one (one receipt of TSMC for five shares); what the company states per share in its
 * own currency says nothing about the price of the receipt.
 */
final class SharePrices {
    /**
     * A closing price of the past.
     *
     * @param day the day it belongs to; null when nobody knows it, the price then stays in its own currency
     */
    record Close(LocalDate day, BigDecimal price) {
    }

    /**
     * A price in the currency of a figure.
     *
     * @param how in a few words how it got there; empty when it was in that currency already
     */
    record Told(BigDecimal value, String how) {
    }

    private final BigDecimal price;
    private final String currency;
    private final Map<Integer, Close> yearEnds;
    private final boolean american;
    private final CurrencyRates rates;

    /**
     * @param price    today's price; null without one
     * @param currency currency of today's price and of those of the past
     * @param yearEnds the close at the end of each past fiscal year
     * @param isin     of the security; empty when unknown
     */
    SharePrices(BigDecimal price, String currency, Map<Integer, Close> yearEnds, String isin, CurrencyRates rates) {
        this.price = price;
        this.currency = currency == null ? "" : currency.strip();
        this.yearEnds = Map.copyOf(yearEnds);
        this.american = isin != null && isin.strip().toUpperCase(Locale.ROOT).startsWith("US");
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    /** Today's price in the currency of a figure's unit; empty without a price, or when the two cannot be set against each other. */
    Optional<Told> today(String unit) {
        return in(unit, price, null);
    }

    /** The close at the end of the figure's fiscal year in the currency of the figure, at the rate of that day; null without one. */
    BigDecimal atEndOf(CompanyFigures.Year figure) {
        Close close = yearEnds.get(figure.year());
        return close == null ? null : in(figure.unit(), close.price(), close).map(Told::value).orElse(null);
    }

    /** @param past null for today */
    private Optional<Told> in(String unit, BigDecimal amount, Close past) {
        if (amount == null) return Optional.empty();
        String stated = currency(unit);
        // A provider that names no currency states figures in the one the share is quoted in.
        if (stated.isEmpty() || currency.isEmpty() || stated.equalsIgnoreCase(currency) || CurrencyUnit.same(stated, currency)) return Optional.of(new Told(amount, ""));
        if (american && !stated.equals("USD") || past != null && past.day() == null) return Optional.empty();
        Optional<ExchangeRate> rate = past == null ? rates.rate(currency, stated) : rates.rateOn(currency, stated, past.day());
        return rate.map(found -> new Told(found.convert(amount), found.same() ? "" : ", Kurs umgerechnet mit " + found.text()));
    }

    /** The currency of a figure; pence stay pence, which a code in capital letters would turn into pounds. */
    private static String currency(String unit) {
        if (unit == null) return "";
        if (unit.toLowerCase(Locale.ROOT).contains("pence")) return "GBX";
        for (String word : unit.split("[^\\p{L}]+")) {
            Optional<CurrencyUnit> written = CurrencyUnit.of(word).filter(found -> found.perUnit() > 1);
            if (written.isPresent()) return written.get().code();
        }
        return CompanyFigures.currency(unit);
    }
}
