package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Percent;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.PriceStatus;
import com.aresstack.aitrader.domain.PositionValuation.ValueSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Value depot positions from the broker snapshot, instrument details and a current quote.
 *
 * <p>Rules, following the legacy Pro-Trader positions table and the web portfolio widget:
 * <ul>
 *   <li>Cost basis = unrealised average cost × quantity × price factor, in the portfolio currency.</li>
 *   <li>The position value is the broker's {@code netValue}. Only when the broker sends none, it is
 *       calculated as quantity × last price × price factor; a quote in another currency is converted at
 *       the present rate, and without a rate the value stays open. A calculated value is marked as such.</li>
 *   <li>Unrealised profit = position value − cost basis; percent relative to the cost basis.</li>
 *   <li>A quote older than {@code staleAfter} is marked stale; no quote is marked missing.</li>
 * </ul>
 * Cash, realised profit and amounts of different currencies are never added together.
 */
public final class ValueAccountPositions {
    /** Default age after which a quote counts as stale. */
    public static final Duration DEFAULT_STALE_AFTER = Duration.ofMinutes(30);

    private final Duration staleAfter;
    private final CurrencyRates rates;

    /** Without exchange rates: a value in another currency stays open. */
    public ValueAccountPositions() {
        this(DEFAULT_STALE_AFTER);
    }

    public ValueAccountPositions(Duration staleAfter) {
        this(staleAfter, CurrencyRates.none());
    }

    public ValueAccountPositions(CurrencyRates rates) {
        this(DEFAULT_STALE_AFTER, rates);
    }

    public ValueAccountPositions(Duration staleAfter, CurrencyRates rates) {
        this.staleAfter = Objects.requireNonNull(staleAfter, "staleAfter");
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    public PositionValuation value(AccountPosition position, String portfolioCurrency, Instrument instrument,
                                   Listing listing, MarketDataSnapshot quote, Instant now) {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(now, "now");
        String currency = blank(portfolioCurrency) ? null : portfolioCurrency;
        Listing quoteListing = quote != null ? quote.listing() : listing;
        MarketDataSnapshot.Quote last = quote == null ? null : quote.last().orElse(null);
        BigDecimal lastPrice = last == null ? null : last.price();
        Instant priceTime = last == null ? null : last.time();
        PriceStatus status = status(lastPrice, priceTime, now);
        BigDecimal factor = priceFactor(instrument, quoteListing);
        BigDecimal quantity = position.quantity();

        BigDecimal costBasis = quantity != null && position.averageCost() != null && factor != null
                ? position.averageCost().multiply(quantity).multiply(factor) : null;

        BigDecimal marketValue = position.netValue();
        ValueSource source = marketValue != null ? ValueSource.BROKER : ValueSource.NONE;
        if (marketValue == null && lastPrice != null && quantity != null && factor != null) {
            marketValue = converted(quantity.multiply(lastPrice).multiply(factor), quoteListing, currency);
            if (marketValue != null) source = ValueSource.CALCULATED;
        }

        BigDecimal profit = marketValue != null && costBasis != null ? marketValue.subtract(costBasis) : null;
        BigDecimal percent = profit != null && costBasis.signum() != 0 ? Percent.of(profit, costBasis) : null;
        BigDecimal bid = quote == null ? null : quote.bid().map(MarketDataSnapshot.Quote::price).orElse(null);
        BigDecimal ask = quote == null ? null : quote.ask().map(MarketDataSnapshot.Quote::price).orElse(null);
        PositionValuation.Basis basis = source == ValueSource.BROKER
                ? basis(marketValue, quantity, factor, converted(bid, quoteListing, currency), converted(ask, quoteListing, currency),
                        converted(lastPrice, quoteListing, currency))
                : null;
        return new PositionValuation(position, currency, instrument, quoteListing, lastPrice, priceTime,
                quote == null ? "" : quote.quality(), status, costBasis, marketValue, source, profit, percent,
                bid, ask, basis);
    }

    /** A price or an amount of the listing in the currency of the portfolio; null without a price or an exchange rate. */
    private BigDecimal converted(BigDecimal amount, Listing listing, String currency) {
        if (amount == null || listing == null || currency == null) return null;
        return currency.equalsIgnoreCase(listing.currency()) ? amount
                : rates.rate(listing.currency(), currency).map(rate -> rate.convert(amount)).orElse(null);
    }

    /**
     * Read from the figures which price the broker valued with: the value per unit, and every price
     * of the quote that gives the broker's value to the cent. Nothing is assumed about the broker's
     * rule; when no price fits, the set stays empty.
     */
    static PositionValuation.Basis basis(BigDecimal brokerValue, BigDecimal quantity, BigDecimal factor,
                                         BigDecimal bid, BigDecimal ask, BigDecimal last) {
        if (brokerValue == null || quantity == null || factor == null || quantity.signum() == 0) return null;
        BigDecimal units = quantity.multiply(factor);
        BigDecimal unitPrice = brokerValue.divide(units, 6, RoundingMode.HALF_UP).stripTrailingZeros();
        BigDecimal mid = bid == null || ask == null ? null : bid.add(ask).divide(BigDecimal.valueOf(2));
        java.util.Set<PositionValuation.BasisPrice> matches = new java.util.LinkedHashSet<>();
        if (sameToTheCent(bid, units, brokerValue)) matches.add(PositionValuation.BasisPrice.BID);
        if (sameToTheCent(mid, units, brokerValue)) matches.add(PositionValuation.BasisPrice.MID);
        if (sameToTheCent(ask, units, brokerValue)) matches.add(PositionValuation.BasisPrice.ASK);
        if (sameToTheCent(last, units, brokerValue)) matches.add(PositionValuation.BasisPrice.LAST);
        return new PositionValuation.Basis(unitPrice, matches, cents(bid, units), cents(mid, units), cents(ask, units));
    }

    private static boolean sameToTheCent(BigDecimal price, BigDecimal units, BigDecimal brokerValue) {
        return price != null && cents(price, units).compareTo(brokerValue.setScale(2, RoundingMode.HALF_UP)) == 0;
    }

    private static BigDecimal cents(BigDecimal price, BigDecimal units) {
        return price == null ? null : price.multiply(units).setScale(2, RoundingMode.HALF_UP);
    }

    /** Sum cost basis and unrealised profit over the open positions of one portfolio currency. */
    public PortfolioSummary summarize(List<PositionValuation> positions, String portfolioCurrency) {
        Objects.requireNonNull(positions, "positions");
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal profit = BigDecimal.ZERO;
        int count = 0;
        int missingCost = 0;
        int missingProfit = 0;
        int calculated = 0;
        int stale = 0;
        int missingPrices = 0;
        for (PositionValuation valuation : positions) {
            BigDecimal quantity = valuation.position().quantity();
            if (quantity != null && quantity.signum() == 0) continue;
            count++;
            boolean sameCurrency = valuation.currency() != null && portfolioCurrency != null
                    && valuation.currency().equalsIgnoreCase(portfolioCurrency);
            if (sameCurrency && valuation.costBasis() != null) cost = cost.add(valuation.costBasis());
            else missingCost++;
            if (sameCurrency && valuation.unrealisedProfit() != null) profit = profit.add(valuation.unrealisedProfit());
            else missingProfit++;
            if (valuation.valueSource() == ValueSource.CALCULATED) calculated++;
            if (valuation.priceStatus() == PriceStatus.STALE) stale++;
            if (valuation.priceStatus() == PriceStatus.MISSING) missingPrices++;
        }
        return new PortfolioSummary(portfolioCurrency, count, cost, missingCost, profit, missingProfit,
                calculated, stale, missingPrices);
    }

    private PriceStatus status(BigDecimal price, Instant time, Instant now) {
        if (price == null) return PriceStatus.MISSING;
        if (time == null || Duration.between(time, now).compareTo(staleAfter) > 0) return PriceStatus.STALE;
        return PriceStatus.CURRENT;
    }

    /** The listing's price factor wins over the instrument's; unknown stays null. */
    private static BigDecimal priceFactor(Instrument instrument, Listing listing) {
        BigDecimal factor = listing == null ? null : listing.priceFactor();
        if (factor == null && instrument != null) factor = instrument.priceFactor();
        return factor == null || factor.signum() <= 0 ? null : factor;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
