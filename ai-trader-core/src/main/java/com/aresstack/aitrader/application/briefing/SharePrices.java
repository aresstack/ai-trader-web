package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.DepositaryReceipt;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a share costs and cost, told in the currency a figure about it is stated in: a profit, a dividend or a price
 * target can only be set against a price of the same currency. In Germany the shares of Zurich, London and Tokyo are
 * quoted in euros, while their companies report in francs, pounds and yen.
 *
 * <p>The exception is a {@linkplain DepositaryReceipt depositary receipt}: what the company states per share says nothing
 * about its price.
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
    private final String isin;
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
        this.isin = isin;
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
        if (DepositaryReceipt.of(isin, stated) || past != null && past.day() == null) return Optional.empty();
        Optional<ExchangeRate> rate = past == null ? rates.rate(currency, stated) : rates.rateOn(currency, stated, past.day());
        return rate.map(found -> new Told(found.convert(amount), found.same() ? "" : ", Kurs umgerechnet mit " + found.text()));
    }

    /** The currency of a figure; pence stay pence, which a code in capital letters would turn into pounds. */
    private static String currency(String unit) {
        return CurrencyUnit.within(unit).map(CurrencyUnit::code).orElseGet(() -> CompanyFigures.currency(unit));
    }
}
