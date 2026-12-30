package com.aresstack.aitrader.domain.ideas;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * The warrant, knock-out or certificate an idea about a share can be followed with: its terms, what one piece
 * costs, and what a sale would bring with the share at the target or at the stop.
 *
 * <p>Every figure is calculated from the price of the share, none is an offer. The {@link #typical} product is
 * issued by nobody; it is the measure for the real ones.
 *
 * @param kind       what the user calls it in "Mein Handel"
 * @param terms      strike, barrier, ratio, last day and the currencies
 * @param euros      euros for one unit of the share's currency on {@code day}; {@code null} when no rate was known,
 *                   the prices are then in the currency of the share
 * @param volatility yearly fluctuation the values are calculated with, as a fraction; zero where none is needed
 * @param rate       yearly interest the values are calculated with, as a fraction
 * @param day        the day of the calculation
 * @param share      price of the share on that day
 * @param price      what one piece costs, the ask
 * @param spread     the gap between ask and bid of one piece
 * @param until      the day {@code atTarget} and {@code atStop} stand for: the last day of the idea
 * @param atTarget   what a sale brings on that day with the share at the target
 * @param atStop     what a sale brings on that day with the share at the stop
 */
public record IdeaProduct(TraderProfile.Product kind, DerivativeTerms terms, Double euros, double volatility, double rate, LocalDate day,
                          double share, double price, double spread, LocalDate until, double atTarget, double atStop) {
    private static final double YEAR = 365;

    public IdeaProduct {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(terms, "terms");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(until, "until");
        if (!(price > 0) || !(share > 0)) throw new IllegalArgumentException("A product needs its price and that of the share.");
    }

    /** The same product with what a sale would bring at the two prices on the last day of the idea. */
    public IdeaProduct aimedAt(PriceLevels levels) {
        return new IdeaProduct(kind, terms, euros, volatility, rate, day, share, price, spread, until,
                sale(levels.target().doubleValue(), until, null), sale(levels.stop().doubleValue(), until, null));
    }

    public ProductType type() {
        return terms.type();
    }

    /** Whether nobody issues exactly this product. */
    public boolean typical() {
        return terms.product().isin().isEmpty() && terms.product().wkn().isEmpty();
    }

    /** Currency of {@link #price}, {@link #atTarget} and {@link #atStop}. */
    public String currency() {
        return euros == null ? terms.underlyingCurrency() : "EUR";
    }

    /** What is won at the target, in percent of the price. */
    public double chancePercent() {
        return (atTarget / price - 1) * 100;
    }

    /** What is lost at the stop, in percent of the price; positive for a loss. */
    public double riskPercent() {
        return (1 - atStop / price) * 100;
    }

    /** By how many percent the product moves with the next percent of the share; negative for one that gains when it falls. */
    public double leverage() {
        double middle = price - spread / 2;
        return middle <= 0 ? 0 : (worth(share * 1.005, day, null) - worth(share * 0.995, day, null)) / middle * 100;
    }

    /**
     * What a sale of one piece brings: half the spread less than its value, on the last day the whole payout.
     *
     * @param eurosThen euros for one unit of the share's currency on that day; {@code null} for an unchanged rate
     */
    public double sale(double share, LocalDate on, Double eurosThen) {
        double worth = worth(share, on, eurosThen);
        return settled(on) ? worth : Math.max(0, worth - spread / 2);
    }

    /**
     * By how much one piece would be worth more, or less, at a price of the share on a day if people expected another
     * fluctuation by then; zero for a product whose price does not depend on it.
     *
     * @param fluctuation the other one, as a fraction a year
     */
    public double shift(double at, LocalDate on, double fluctuation) {
        if (!(volatility > 0) || knockedOut(at) || settled(on)) return 0;
        return model(at, on, euros, fluctuation) - model(at, on, euros, volatility);
    }

    /** The value of one piece at a price of the share on a day; on {@link #day}, at that day's price, the middle of ask and bid. */
    private double worth(double at, LocalDate on, Double eurosThen) {
        if (knockedOut(at)) return 0;
        double value = model(at, on, eurosThen == null ? euros : eurosThen, volatility);
        // What a real price has beyond the calculated one, e.g. the premium of a knock-out, stays with it until the last day.
        return settled(on) ? value : Math.max(0, value + price - spread / 2 - model(share, day, euros, volatility));
    }

    /** Whether the product ends at this price of the share. */
    public boolean knockedOut(double at) {
        if (!type().hasBarrier() || terms.barrier() == null) return false;
        double barrier = terms.barrier().doubleValue();
        return type().gainsWhenUnderlyingRises() ? at <= barrier : at >= barrier;
    }

    /** Whether the last day has come. */
    public boolean settled(LocalDate on) {
        return terms.maturity() != null && !on.isBefore(terms.maturity());
    }

    private double model(double at, LocalDate on, Double exchange, double volatility) {
        double years = terms.maturity() == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(on, terms.maturity())) / YEAR;
        double value = ProductPricing.value(terms, new PricingPoint(at, 0, volatility, rate, years, false, on), years).orElse(0);
        return exchange == null || ProductPricing.inSettlementCurrency(type()) ? value : value * exchange;
    }
}
