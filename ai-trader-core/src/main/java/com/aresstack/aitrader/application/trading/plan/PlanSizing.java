package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * How many pieces a plan allows, for a product as it stands now. The three prices of a plan are always those of the
 * share; for a warrant, knock-out or certificate this translates them into the prices of the product. The numbers come
 * from {@link PlanOutlook}, as those of the window do, so both say the same about the same plan.
 *
 * <p>Every method throws an {@link IllegalStateException} with a German sentence when the number cannot be told.
 */
public final class PlanSizing {
    private final CostPlanning costs;
    private final CurrencyRates rates;
    private final Clock clock;

    public PlanSizing(CostPlanning costs, CurrencyRates rates, Clock clock) {
        this.costs = Objects.requireNonNull(costs, "costs");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Pieces of the share itself: as many as the plan names, else as many as it allows.
     *
     * @param venue   where it is bought, for the fees; null when open
     * @param profile the most one trade may lose and tie up; the plan's own amount goes first
     */
    public PlanSize share(PlanLevels levels, Listing venue, TraderProfile profile) {
        String currency = levels.currency().isEmpty() ? TraderProfile.CURRENCY : levels.currency();
        double euros = rate(currency, TraderProfile.CURRENCY).doubleValue();
        return size(levels, 0, PlanOutlook.Piece.share(euros), profile, fees(venue, "", TypicalCosts.SHARE), currency, euros);
    }

    /**
     * Pieces of a product on the share: as many as the plan names, else as many as it allows.
     *
     * @param situation how the product stands now
     * @param venue     where it is bought, for the fees; null when open
     * @param until     last day of the plan; a warrant is worth less on it than today
     */
    public PlanSize product(PlanLevels levels, ProductSituation situation, Listing venue, LocalDate until, TraderProfile profile) {
        if (!situation.gap().isEmpty()) throw new IllegalStateException(situation.gap());
        DerivativeTerms terms = situation.link().terms().orElseThrow(() -> new IllegalStateException("Die Bedingungen des Papiers sind noch nicht bekannt."));
        if (!terms.type().gainsWhenUnderlyingRises()) {
            throw new IllegalStateException("Das Papier gewinnt, wenn der Kurs fällt. Der Plan setzt auf einen steigenden Kurs.");
        }
        // Strike and barrier are prices in another currency than the plan's when the share is looked at in Germany.
        double rate = situation.link().subject().isIndex() ? 1 : rate(levels.currency(), terms.underlyingCurrency()).doubleValue();
        double euros = rate(situation.currency(), TraderProfile.CURRENCY).doubleValue();
        ProductSituation.Prices prices = situation.prices();
        double spread = prices.bid() == null || prices.ask() == null ? 0 : Math.max(0, prices.ask().subtract(prices.bid()).doubleValue());
        PlanOutlook.Piece piece = new PlanOutlook.Piece() {
            @Override public double buy(double share) {
                return (at(situation, share * rate, situation.today()) + spread) * euros;
            }

            @Override public double sale(double share, int day) {
                return at(situation, share * rate, situation.today().plusDays(day)) * euros;
            }
        };
        int days = (int) Math.max(0, ChronoUnit.DAYS.between(situation.today(), until));
        return size(levels, days, piece, profile, fees(venue, terms.issuer(), terms.type().tariffGroup()), situation.currency(), euros);
    }

    private static double at(ProductSituation situation, double share, LocalDate day) {
        return situation.priceAt(BigDecimal.valueOf(share), day).orElseThrow(() -> new IllegalStateException("Das Papier lässt sich nicht berechnen.")).doubleValue();
    }

    private static PlanSize size(PlanLevels levels, int days, PlanOutlook.Piece piece, TraderProfile usual, PlanOutlook.Fees fees, String currency, double euros) {
        TraderProfile limits = levels.maxLoss() == null || !TraderProfile.CURRENCY.equals(levels.maxLoss().currency()) ? usual : usual.withLossPerTrade(levels.maxLoss());
        PlanOutlook outlook;
        try {
            outlook = PlanOutlook.of(levels, days, piece, limits, levels.pieces().orElse(null), fees);
        } catch (IllegalArgumentException impossible) {
            throw new IllegalStateException(impossible.getMessage(), impossible);
        }
        return new PlanSize(outlook.quantity(), price(outlook.buy(), euros), price(outlook.atStop(), euros), price(outlook.atTarget(), euros), currency,
                cents(outlook.stake()), cents(outlook.risk()), cents(outlook.chance()), outlook.costsAssumed(), outlook.limit());
    }

    private static BigDecimal price(BigDecimal inEuro, double euros) {
        return euros == 1 ? inEuro : inEuro.divide(BigDecimal.valueOf(euros), MathContext.DECIMAL64).setScale(4, RoundingMode.HALF_UP);
    }

    private static Money cents(Money amount) {
        return new Money(amount.amount().setScale(2, RoundingMode.HALF_UP), amount.currency());
    }

    private PlanOutlook.Fees fees(Listing venue, String issuer, String group) {
        Instant now = clock.instant();
        return (side, pieces, volume) -> TypicalCosts.fee(costs, DirectTrading.names(venue, issuer), issuer, group, side, pieces, volume, now);
    }

    private BigDecimal rate(String from, String to) {
        if (from.isBlank() || to.isBlank() || from.equalsIgnoreCase(to)) return BigDecimal.ONE;
        return rates.rate(from, to).map(rate -> rate.value()).orElseThrow(() -> new IllegalStateException(rates.missing(from, to)));
    }
}
