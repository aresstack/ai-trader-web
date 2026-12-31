package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

/**
 * What an order costs in euro: from the tariff where it answers, otherwise a plain assumption that
 * is called one. For figures that look ahead or back; an order itself shows the broker's costs.
 */
public final class TypicalCosts {
    /** For one order where the price list has no answer. */
    public static final Money ASSUMED = Money.eur("10");
    /** Half the usual gap between the two sides of a share's price, in percent. */
    public static final double HALF_SPREAD = 0.05;
    public static final String SHARE = "SHARE", WARRANT = "WARRANT";

    /** @param assumed whether the tariff had no answer and {@link #ASSUMED} stands in */
    public record Fee(Money amount, boolean assumed) {
    }

    private TypicalCosts() {
    }

    /**
     * @param venue        the venue as {@link DirectTrading#names} calls it; empty when none is chosen yet, which counts
     *                     as trading with the bank itself
     * @param productGroup as the tariff names it, see {@link #SHARE}
     * @param volume       quantity times price in euro
     */
    public static Fee fee(CostPlanning costs, String venue, String issuer, String productGroup, OrderDraft.Side side,
                          BigDecimal quantity, Money volume, Instant at) {
        Optional<Money> known;
        try {
            known = costs.fee(new FeeRequest("", "", venue.isBlank() ? DirectTrading.NAME : venue, issuer, productGroup, side, OrderDraft.Type.LIMIT, quantity, volume, at, 1)).total()
                    .filter(total -> total.currency().equals(volume.currency()));
        } catch (RuntimeException unavailable) {
            known = Optional.empty();
        }
        return known.map(total -> new Fee(total, false)).orElseGet(() -> new Fee(ASSUMED, true));
    }

    /**
     * Costs of buying and selling a share again and again with the same stake.
     *
     * @param venue as in {@link #fee}
     * @param price in euro, for the number of pieces the tariff may ask for
     */
    public static ReviewCosts review(CostPlanning costs, String venue, BigDecimal price, Money stake, Instant at) {
        BigDecimal pieces = price == null || price.signum() <= 0 ? BigDecimal.ONE
                : stake.amount().divide(price, 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        Fee buy = fee(costs, venue, "", SHARE, OrderDraft.Side.BUY, pieces, stake, at);
        Fee sell = fee(costs, venue, "", SHARE, OrderDraft.Side.SELL, pieces, stake, at);
        boolean assumed = buy.assumed() || sell.assumed();
        return new ReviewCosts(percent(buy.amount(), stake) + HALF_SPREAD, percent(sell.amount(), stake) + HALF_SPREAD, assumed, fees(stake, buy, sell, assumed));
    }

    /**
     * Costs of buying and selling warrants again and again with the same stake, without the gap between their two prices:
     * that belongs to the warrant. The fee is the one of an issuer without an agreement with the bank, so it is rather
     * too high than too low.
     */
    public static ReviewCosts warrant(CostPlanning costs, Money stake, Instant at) {
        Fee buy = fee(costs, "", "", WARRANT, OrderDraft.Side.BUY, stake.amount(), stake, at);
        Fee sell = fee(costs, "", "", WARRANT, OrderDraft.Side.SELL, stake.amount(), stake, at);
        boolean assumed = buy.assumed() || sell.assumed();
        return new ReviewCosts(percent(buy.amount(), stake), percent(sell.amount(), stake), assumed, fees(stake, buy, sell, assumed));
    }

    private static String fees(Money stake, Fee buy, Fee sell, boolean assumed) {
        return "Bei " + euro(stake) + " Einsatz " + euro(buy.amount()) + " für den Kauf und " + euro(sell.amount())
                + " für den Verkauf" + (assumed ? " (angenommen, weil die Preisliste dazu nichts sagt)" : "")
                + ", dazu der Abstand zwischen Kauf- und Verkaufskurs.";
    }

    private static double percent(Money fee, Money stake) {
        return Math.min(50, fee.amount().doubleValue() / stake.amount().doubleValue() * 100);
    }

    private static String euro(Money money) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.GERMANY);
        boolean whole = money.amount().stripTrailingZeros().scale() <= 0;
        format.setMinimumFractionDigits(whole ? 0 : 2);
        format.setMaximumFractionDigits(whole ? 0 : 2);
        return format.format(money.amount()) + " €";
    }
}
