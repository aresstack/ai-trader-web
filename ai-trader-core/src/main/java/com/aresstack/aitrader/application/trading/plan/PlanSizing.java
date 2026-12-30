package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Works out how many pieces a plan allows. The three prices of a plan are always those of the share; for a warrant,
 * knock-out or certificate this translates them into the prices of the product. A calculation, not a promise: a price
 * can jump over the stop.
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
        return size(levels, profile, new Piece(levels.entry(), levels.stop(), levels.target(), currency, venue, "", TypicalCosts.SHARE));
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
        BigDecimal rate = situation.link().subject().isIndex() ? BigDecimal.ONE : rate(levels.currency(), terms.underlyingCurrency());
        BigDecimal entry = levels.entry().multiply(rate);
        BigDecimal stop = levels.stop().multiply(rate);
        BigDecimal target = levels.target().multiply(rate);
        ProductSituation.Prices prices = situation.prices();
        BigDecimal spread = prices.bid() == null || prices.ask() == null ? BigDecimal.ZERO : prices.ask().subtract(prices.bid()).max(BigDecimal.ZERO);
        BigDecimal buy = at(situation, entry, situation.today()).add(spread);
        // The stop may be reached tomorrow or on the last day; the worse one counts.
        BigDecimal worst = at(situation, stop, situation.today()).min(at(situation, stop, until));
        if (worst.compareTo(buy) >= 0) throw new IllegalStateException("Am Stopp verliert das Papier nichts, daraus folgt keine Stückzahl.");
        return size(levels, profile, new Piece(buy, worst, at(situation, target, until), situation.currency(), venue, terms.issuer(), terms.type().tariffGroup()));
    }

    private static BigDecimal at(ProductSituation situation, BigDecimal share, LocalDate day) {
        return situation.priceAt(share, day).orElseThrow(() -> new IllegalStateException("Das Papier lässt sich nicht berechnen."));
    }

    /** One piece of what is bought, at the three prices of the plan. */
    private record Piece(BigDecimal buy, BigDecimal stop, BigDecimal target, String currency, Listing venue, String issuer, String group) {
    }

    private PlanSize size(PlanLevels levels, TraderProfile usual, Piece piece) {
        BigDecimal euros = rate(piece.currency(), TraderProfile.CURRENCY);
        if (levels.pieces().isPresent()) return money(levels.pieces().get(), piece, euros, null);
        TraderProfile profile = levels.maxLoss() == null || !TraderProfile.CURRENCY.equals(levels.maxLoss().currency()) ? usual : usual.withLossPerTrade(levels.maxLoss());
        PositionSize size = PositionSize.of(profile, piece.buy(), piece.stop(), euros, null);
        // The fees depend on the volume, so the number is worked out again with the fees of the last one.
        for (int round = 0; round < 3; round++) {
            BigDecimal pieces = size.quantity().max(BigDecimal.ONE);
            PositionSize next = PositionSize.of(profile, piece.buy(), piece.stop(), euros,
                    fee(piece, OrderDraft.Side.BUY, pieces, piece.buy(), euros).amount().plus(fee(piece, OrderDraft.Side.SELL, pieces, piece.stop(), euros).amount()));
            boolean settled = next.quantity().compareTo(size.quantity()) == 0;
            size = next;
            if (settled) break;
        }
        return money(size.quantity(), piece, euros, size.limit());
    }

    /** What these pieces cost, and what the sale at the stop and at the target means for the user's money. */
    private PlanSize money(BigDecimal pieces, Piece piece, BigDecimal euros, PositionSize.Limit limit) {
        Money none = Money.zero(TraderProfile.CURRENCY);
        if (pieces.signum() == 0) return new PlanSize(pieces, piece.buy(), piece.stop(), piece.target(), piece.currency(), none, none, none, false, limit);
        TypicalCosts.Fee buying = fee(piece, OrderDraft.Side.BUY, pieces, piece.buy(), euros);
        TypicalCosts.Fee stopped = fee(piece, OrderDraft.Side.SELL, pieces, piece.stop(), euros);
        TypicalCosts.Fee reached = fee(piece, OrderDraft.Side.SELL, pieces, piece.target(), euros);
        return new PlanSize(pieces, piece.buy(), piece.stop(), piece.target(), piece.currency(), new Money(cents(pieces.multiply(piece.buy()).multiply(euros)), TraderProfile.CURRENCY),
                result(pieces, piece.buy().subtract(piece.stop()), euros).plus(buying.amount()).plus(stopped.amount()),
                result(pieces, piece.target().subtract(piece.buy()), euros).minus(buying.amount()).minus(reached.amount()),
                buying.assumed() || stopped.assumed() || reached.assumed(), limit);
    }

    private static Money result(BigDecimal pieces, BigDecimal each, BigDecimal euros) {
        return new Money(cents(pieces.multiply(each).multiply(euros)), TraderProfile.CURRENCY);
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private TypicalCosts.Fee fee(Piece piece, OrderDraft.Side side, BigDecimal pieces, BigDecimal price, BigDecimal euros) {
        Money volume = new Money(pieces.multiply(price).multiply(euros), TraderProfile.CURRENCY);
        // What is worthless at the stop is not sold any more.
        if (volume.signum() <= 0) return new TypicalCosts.Fee(Money.zero(TraderProfile.CURRENCY), false);
        return TypicalCosts.fee(costs, piece.venue() == null ? "" : piece.venue().exchangeId(), piece.issuer(), piece.group(), side, pieces, volume, clock.instant());
    }

    private BigDecimal rate(String from, String to) {
        if (from.isBlank() || to.isBlank() || from.equalsIgnoreCase(to)) return BigDecimal.ONE;
        return rates.rate(from, to).map(rate -> rate.value()).orElseThrow(() -> new IllegalStateException(rates.missing(from, to)));
    }
}
