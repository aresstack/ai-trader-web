package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Divides the result of a security into what its price did and what the exchange rate did, for pieces that were
 * bought on several days and perhaps sold on others. What {@link CurrencyEffect} says about one purchase holds for
 * each of them; the oldest pieces are sold first.
 */
public final class CurrencySplit {
    /**
     * Money that went into pieces.
     *
     * @param cost      what was paid in the currency of the account, fees included
     * @param exchanged the rate the money was changed at, where the purchase itself states it; {@code null} when it was
     *                  paid in the currency of the account, and then the rate of the day counts
     */
    public record Purchase(LocalDate day, BigDecimal quantity, BigDecimal cost, ExchangeRate exchanged) {
        public Purchase {
            Objects.requireNonNull(day, "day");
            Objects.requireNonNull(quantity, "quantity");
            Objects.requireNonNull(cost, "cost");
        }

        public Purchase(LocalDate day, BigDecimal quantity, BigDecimal cost) {
            this(day, quantity, cost, null);
        }
    }

    public record Sale(LocalDate day, BigDecimal quantity) {
    }

    private final CurrencyRates rates;
    private final String account;

    /** @param account currency the investor counts in */
    public CurrencySplit(CurrencyRates rates, String account) {
        this.rates = Objects.requireNonNull(rates, "rates");
        this.account = Objects.requireNonNull(account, "account");
    }

    /**
     * The running result of pieces that are still held, at the present rate. Money changed on several days counts
     * with the rate it was changed at on average.
     *
     * @param foreign   the other currency the security depends on
     * @param purchases every purchase the pieces came with
     * @param cost      what the pieces cost, as the depot states it
     * @param value     what they are worth now
     * @return empty when a rate is missing
     */
    public Optional<CurrencyEffect> held(String foreign, List<Purchase> purchases, Money cost, Money value) {
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal changed = BigDecimal.ZERO;
        for (Purchase purchase : purchases) {
            Optional<ExchangeRate> then = paidAt(foreign, purchase);
            if (then.isEmpty()) return Optional.empty();
            paid = paid.add(purchase.cost());
            changed = changed.add(purchase.cost().divide(then.get().value(), ExchangeRate.PRECISION));
        }
        if (changed.signum() <= 0) return Optional.empty();
        ExchangeRate average = new ExchangeRate(foreign, account, paid.divide(changed, ExchangeRate.PRECISION), ExchangeRate.Kind.REFERENCE,
                null, null, "", DataQuality.DELAYED);
        return rates.rate(foreign, account).flatMap(now -> CurrencyEffect.of(cost, value, average, now));
    }

    /**
     * What the exchange rate did to pieces that were sold again: each from the rate of its purchase to the rate of
     * the day it was sold, unrounded, in the currency of the account. The rest of their result is what the price did.
     *
     * @return empty when a rate is missing or more was sold than bought
     */
    public Optional<BigDecimal> sold(String foreign, List<Purchase> purchases, List<Sale> sales) {
        FifoLots lots = new FifoLots();
        for (int i = 0; i < purchases.size(); i++) lots.buy(String.valueOf(i), null, purchases.get(i).quantity(), purchases.get(i).cost());
        BigDecimal exchange = BigDecimal.ZERO;
        for (Sale sale : sales) {
            if (sale.quantity().compareTo(lots.openQuantity()) > 0) return Optional.empty();
            for (FifoLots.Match match : lots.sell("", sale.quantity()).matches()) {
                Money cost = new Money(match.cost(), account);
                Purchase purchase = purchases.get(Integer.parseInt(match.lotReference()));
                Optional<CurrencyEffect> effect = paidAt(foreign, purchase).flatMap(then -> rates.rateOn(foreign, account, sale.day())
                        .flatMap(now -> CurrencyEffect.of(cost, cost, then, now)));
                if (effect.isEmpty()) return Optional.empty();
                exchange = exchange.add(effect.get().exchange().amount());
            }
        }
        return Optional.of(exchange);
    }

    private Optional<ExchangeRate> paidAt(String foreign, Purchase purchase) {
        ExchangeRate stated = purchase.exchanged();
        return stated != null && stated.from().equals(foreign) && stated.to().equals(account) ? Optional.of(stated)
                : rates.rateOn(foreign, account, purchase.day());
    }
}
