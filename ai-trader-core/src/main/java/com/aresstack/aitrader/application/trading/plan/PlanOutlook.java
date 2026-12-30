package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * What a plan may gain and lose, in euro: bought with the share at the entry, sold with the share at the stop
 * or at the target, fees included. The same calculation for the share itself and for a warrant on it, so the
 * two can be compared. A calculation, not a forecast.
 *
 * @param quantity     whole pieces; zero when not even one fits
 * @param own          whether the user chose the number, otherwise it follows from the risk
 * @param limit        what kept a worked out number from being larger
 * @param buy          price of one piece with the share at the entry
 * @param atStop       price of one piece with the share at the stop, at once or on the last day, whichever is worse
 * @param atTarget     price of one piece with the share at the target on the last day
 * @param stake        money tied up, without fees
 * @param risk         loss when it is sold at the stop; a positive amount
 * @param chance       gain when it is sold at the target
 * @param still        outcome when the share stands at the entry on the last day
 * @param costs        fees of purchase and sale at the target
 * @param costsAssumed whether no confirmed tariff knew the fees
 * @param breakEven    price of the share on the last day from which the purchase pays; empty when there is none
 * @param onePiece     what a single piece would cost at the stop, fees included: the least one has to risk
 */
public record PlanOutlook(BigDecimal quantity, boolean own, PositionSize.Limit limit, BigDecimal buy, BigDecimal atStop, BigDecimal atTarget,
                          Money stake, Money risk, Money chance, Money still, Money costs, boolean costsAssumed, Optional<BigDecimal> breakEven,
                          Money onePiece) {
    /** What one piece costs and brings in euro, by the price of the share in the currency of the plan. */
    public interface Piece {
        double buy(double share);

        /** @param day calendar days from now */
        double sale(double share, int day);

        /** The share itself. */
        static Piece share(double euroPerUnit) {
            return new Piece() {
                @Override public double buy(double share) { return share * euroPerUnit; }
                @Override public double sale(double share, int day) { return share * euroPerUnit; }
            };
        }

        /**
         * A product on the share.
         *
         * @param underlyingPerUnit units of the currency its strike is in for one unit of the plan's currency
         * @param euroPerPrice      euros for one unit of the currency the product is quoted in
         */
        static Piece product(ProductCurve curve, double underlyingPerUnit, double euroPerPrice) {
            return new Piece() {
                @Override public double buy(double share) {
                    return (curve.worth(share * underlyingPerUnit, 0) + curve.spread() / 2) * euroPerPrice;
                }

                @Override public double sale(double share, int day) {
                    return curve.sale(share * underlyingPerUnit, day, 0, false) * euroPerPrice;
                }
            };
        }
    }

    /** What one order costs. */
    @FunctionalInterface
    public interface Fees {
        TypicalCosts.Fee of(OrderDraft.Side side, BigDecimal pieces, Money volume);
    }

    /**
     * @param days    calendar days the position is held at most
     * @param limits  what one trade may lose and tie up
     * @param chosen  the number of pieces the user wants; {@code null} to work it out
     */
    public static PlanOutlook of(PlanLevels levels, int days, Piece piece, TraderProfile limits, BigDecimal chosen, Fees fees) {
        double entry = levels.entry().doubleValue(), stop = levels.stop().doubleValue();
        BigDecimal buy = price(piece.buy(entry));
        BigDecimal atStop = price(Math.min(piece.sale(stop, 0), piece.sale(stop, days)));
        BigDecimal atTarget = price(piece.sale(levels.target().doubleValue(), days));
        Calculation of = new Calculation(buy, fees);
        PositionSize.Limit limit = null;
        BigDecimal quantity = chosen;
        if (chosen == null) {
            PositionSize size = size(limits, buy, atStop, of);
            quantity = size.quantity();
            limit = size.limit();
        }
        BigDecimal pieces = quantity;
        Money risk = of.result(pieces, atStop).negate();
        double middle = pieces.signum() == 0 ? 0 : of.fees(pieces, buy).amount().doubleValue();
        Optional<BigDecimal> breakEven = pieces.signum() == 0 ? Optional.empty()
                : breakEven(piece, days, buy.doubleValue() + middle / pieces.doubleValue(), levels);
        return new PlanOutlook(pieces, chosen != null, limit, buy, atStop, atTarget, of.volume(pieces, buy),
                risk.signum() < 0 ? Money.zero(TraderProfile.CURRENCY) : risk, of.result(pieces, atTarget),
                of.result(pieces, price(piece.sale(entry, days))), of.fees(pieces, atTarget), of.assumed, breakEven,
                of.result(BigDecimal.ONE, atStop).negate());
    }

    /** Not even one piece keeps the limits. */
    public boolean none() {
        return quantity.signum() == 0;
    }

    /** Euros to gain for every euro at risk; empty when the stop costs nothing or nothing is bought. */
    public Optional<Double> chancePerRisk() {
        return risk.signum() <= 0 ? Optional.empty() : Optional.of(chance.amount().doubleValue() / risk.amount().doubleValue());
    }

    /** What is lost at the stop as a part of the money put in. */
    public double riskPart() {
        return stake.signum() <= 0 ? 0 : risk.amount().doubleValue() / stake.amount().doubleValue();
    }

    /** What is won at the target as a part of the money put in. */
    public double chancePart() {
        return stake.signum() <= 0 ? 0 : chance.amount().doubleValue() / stake.amount().doubleValue();
    }

    /** The fees depend on the size and the size on the fees, so it is worked out until it no longer changes. */
    private static PositionSize size(TraderProfile limits, BigDecimal buy, BigDecimal atStop, Calculation of) {
        if (buy.signum() <= 0) throw new IllegalArgumentException("Zu diesem Einstieg lässt sich kein Kaufkurs berechnen.");
        // A certificate may be worth more at the stop than it costs today; then only the money put in limits it.
        boolean safe = atStop.compareTo(buy) >= 0;
        BigDecimal worst = safe ? BigDecimal.ZERO : atStop;
        TraderProfile most = safe ? limits.withLossPerTrade(limits.stakePerTrade()) : limits;
        PositionSize size = PositionSize.of(most, buy, worst, BigDecimal.ONE, null);
        for (int round = 0; round < 5; round++) {
            if (size.none()) break;
            PositionSize next = PositionSize.of(most, buy, worst, BigDecimal.ONE, safe ? null : of.fees(size.quantity(), worst));
            boolean settled = next.quantity().compareTo(size.quantity()) == 0;
            // Swinging between two sizes at a step of the tariff: the smaller one keeps the limit.
            size = round == 4 && next.quantity().compareTo(size.quantity()) > 0 ? size : next;
            if (settled) break;
        }
        return safe ? new PositionSize(size.quantity(), size.stake(), size.loss(), PositionSize.Limit.STAKE) : size;
    }

    /** Between the price of the share at which it surely loses and one far beyond the target. */
    private static Optional<BigDecimal> breakEven(Piece piece, int days, double needed, PlanLevels levels) {
        double low = levels.stop().doubleValue() * 0.2, high = levels.target().doubleValue() * 3;
        if (piece.sale(high, days) < needed || piece.sale(low, days) >= needed) return Optional.empty();
        for (int step = 0; step < 60; step++) {
            double middle = (low + high) / 2;
            if (piece.sale(middle, days) >= needed) high = middle;
            else low = middle;
        }
        return Optional.of(PlanMarks.price(high));
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(Double.isFinite(value) ? Math.max(0, value) : 0).setScale(4, RoundingMode.HALF_UP);
    }

    private static final class Calculation {
        private final BigDecimal buy;
        private final Fees fees;
        private boolean assumed;

        Calculation(BigDecimal buy, Fees fees) {
            this.buy = buy;
            this.fees = fees;
        }

        Money volume(BigDecimal pieces, BigDecimal price) {
            return new Money(pieces.multiply(price, MathContext.DECIMAL64), TraderProfile.CURRENCY);
        }

        /** Purchase and sale together; what is worthless on the last day needs no sale. */
        Money fees(BigDecimal pieces, BigDecimal sale) {
            if (pieces.signum() == 0) return Money.zero(TraderProfile.CURRENCY);
            Money bought = fee(OrderDraft.Side.BUY, pieces, volume(pieces, buy));
            return sale.signum() == 0 ? bought : bought.plus(fee(OrderDraft.Side.SELL, pieces, volume(pieces, sale)));
        }

        private Money fee(OrderDraft.Side side, BigDecimal pieces, Money volume) {
            TypicalCosts.Fee fee = fees.of(side, pieces, volume);
            assumed |= fee.assumed();
            return fee.amount();
        }

        Money result(BigDecimal pieces, BigDecimal sale) {
            return volume(pieces, sale).minus(volume(pieces, buy)).minus(fees(pieces, sale));
        }
    }
}
