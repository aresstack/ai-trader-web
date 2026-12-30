package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * One currency for all prices of a page: that of the price in its head. The daily prices come from the security's
 * home market, so whoever looks at an American share at a German venue reads its range, the price targets and the
 * similar companies in euros as well. What stands in a company's books keeps the currency it reports in.
 */
public final class PageCurrency {
    /**
     * An amount the way the page shows it.
     *
     * @param converted whether it was in another currency before
     */
    public record Amount(BigDecimal value, String currency, boolean converted) {
        public String text() {
            return BriefingText.price(value, currency);
        }
    }

    /** Leaves every amount as it is; for a page nothing is known about yet. */
    public static final PageCurrency NONE = new PageCurrency(null, "", null, "", CurrencyRates.none());

    private final BigDecimal price;
    private final String currency;
    private final BigDecimal homePrice;
    private final String home;
    private final CurrencyRates rates;

    private PageCurrency(BigDecimal price, String currency, BigDecimal homePrice, String home, CurrencyRates rates) {
        this.price = price;
        this.currency = currency;
        this.homePrice = homePrice;
        this.home = home;
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    /**
     * @param price    the running price at the venue the user looks at; null without one, the page then shows the last
     *                 price of the home market and speaks its currency
     * @param currency currency of that venue
     */
    public static PageCurrency of(StockBriefing briefing, BigDecimal price, String currency, CurrencyRates rates) {
        BigDecimal homePrice = briefing.price();
        String home = briefing.currency();
        // The head of a product's page shows the product's price; everything below is about its underlying.
        boolean product = briefing.subject().company() == null || !briefing.subject().company().id().equals(briefing.subject().instrument().id());
        if (price == null || product || CurrencyUnit.of(currency).isEmpty()) return new PageCurrency(homePrice, home, homePrice, home, rates);
        return new PageCurrency(price, currency, homePrice, home, rates);
    }

    /** What the range and the targets are measured against; null while no price is known. */
    public BigDecimal price() {
        return price;
    }

    public String currency() {
        return currency;
    }

    /** The amount in the currency of the page; in its own where the two cannot be converted. */
    public Amount shown(BigDecimal amount, String from) {
        String own = from == null || from.isBlank() ? home : from;
        if (own.equalsIgnoreCase(currency) || CurrencyUnit.same(own, currency)) return new Amount(amount, currency, false);
        return factor(own).map(factor -> new Amount(amount.multiply(factor, ExchangeRate.PRECISION), currency, true)).orElseGet(() -> new Amount(amount, own, false));
    }

    /** The range of the home market in the currency of the page, widened by the price in the head. */
    public PriceRange shown(PriceRange range, LocalDate today) {
        return new PriceRange(shown(range.low(), home).value(), range.lowOn(), shown(range.high(), home).value(), range.highOn(), range.since())
                .including(price, today);
    }

    /** The price targets in the currency of the page; as they are where they cannot be converted. */
    public OpinionSummary.Targets shown(OpinionSummary.Targets targets) {
        if (targets == null || targets.currency().isBlank()) return targets;
        Amount average = shown(targets.average(), targets.currency());
        return !average.converted() ? targets : new OpinionSummary.Targets(shown(targets.low(), targets.currency()).value(), average.value(),
                shown(targets.high(), targets.currency()).value(), currency);
    }

    /** Whether the prices of the home market have to be converted for this page. */
    public boolean abroad() {
        return shown(BigDecimal.ONE, home).converted();
    }

    private Optional<BigDecimal> factor(String from) {
        if (CurrencyUnit.of(from).isEmpty() || CurrencyUnit.of(currency).isEmpty()) return Optional.empty();
        Optional<BigDecimal> rate = rates.rate(from, currency).map(ExchangeRate::value);
        if (rate.isPresent() || !CurrencyUnit.same(from, home) || price == null || homePrice == null || homePrice.signum() <= 0) return rate;
        // The same share at two venues at the same time costs the same: until a rate has arrived, its own prices tell it.
        return Optional.of(price.divide(homePrice, ExchangeRate.PRECISION));
    }
}
