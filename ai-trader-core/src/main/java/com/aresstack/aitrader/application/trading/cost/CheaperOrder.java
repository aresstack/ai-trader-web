package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * The same order with a few more pieces that costs less. From a certain value on a price list may charge nothing for a
 * product, and then the pieces that are missing are worth less than the fee.
 */
public final class CheaperOrder {
    /** With more than a tenth on top it would no longer be the order the user has in mind. */
    private static final BigDecimal MOST = new BigDecimal("1.1");
    private static final BigDecimal A_LITTLE_LESS = new BigDecimal("0.99");
    private static final BigDecimal TEN_CENTS = new BigDecimal("0.10");

    /**
     * @param quantity whole pieces to order instead
     * @param fee      what the order costs then
     * @param from     value from which on that fee counts
     */
    public record Offer(BigDecimal quantity, Money fee, Money from) {
    }

    private CheaperOrder() {
    }

    /**
     * @param tariff the price list in force; its currency has to be that of the order
     * @param order  the order as it is, with the value its fee is shown for
     * @param piece  what a piece is worth at least when the order is executed, in the currency of the order
     * @param most   pieces that can be sold, or that the money is enough for; {@code null} when that is not known
     * @return empty when the order costs nothing already, or when too many pieces are missing
     */
    public static Optional<Offer> instead(FeeTariff tariff, FeeRequest order, BigDecimal piece, BigDecimal most) {
        if (order.quantity() == null || piece == null || piece.signum() <= 0) return Optional.empty();
        TariffFees fees = new TariffFees(tariff);
        Optional<Money> now = fees.quote(order).total();
        Optional<TariffFees.Threshold> threshold = fees.threshold(order);
        if (now.isEmpty() || threshold.isEmpty()) return Optional.empty();
        BigDecimal from = threshold.get().volume();
        BigDecimal needed = threshold.get().operator().minimumQuantity(from, piece);
        // A round number is easier to read and does not change with every price.
        BigDecimal round = needed.round(new MathContext(3, RoundingMode.CEILING)).setScale(0, RoundingMode.UNNECESSARY);
        BigDecimal pieces = most != null && round.compareTo(most) > 0 ? needed : round;
        if (pieces.compareTo(order.quantity()) <= 0 || pieces.compareTo(order.quantity().multiply(MOST)) > 0) return Optional.empty();
        if (most != null && pieces.compareTo(most) > 0) return Optional.empty();
        String currency = order.volume().currency();
        FeeQuote then = fees.quote(new FeeRequest(order.broker(), order.depotModel(), order.venue(), order.issuer(), order.productGroup(), order.side(),
                order.orderType(), pieces, new Money(pieces.multiply(piece), currency), order.at(), order.execution()));
        return then.total().filter(fee -> then.complete() && fee.compareTo(now.get()) < 0).map(fee -> new Offer(pieces, fee, new Money(from, currency)));
    }

    /**
     * The price the fee of an order is charged for: a purchase with a limit above the present price is executed at the present one.
     *
     * @param price  the price the order reckons with
     * @param market what a piece costs or brings now; {@code null} when that is not known
     */
    public static BigDecimal charged(OrderDraft order, BigDecimal price, BigDecimal market) {
        boolean atOnce = order.side() == OrderDraft.Side.BUY && order.type() == OrderDraft.Type.LIMIT && market != null;
        return atOnce ? price.min(market) : price;
    }

    /**
     * The lowest price an order may be executed at, as far as that can be told: a step below the one it is charged for, because
     * the price goes on moving until then. A sale with a limit brings that limit or more, a purchase at a stop costs that stop or more.
     *
     * @param price  the price the order reckons with
     * @param market what a piece costs or brings now; {@code null} when that is not known
     */
    public static BigDecimal lowest(OrderDraft order, BigDecimal price, BigDecimal market) {
        OrderDraft.Type type = order.type();
        boolean buy = order.side() == OrderDraft.Side.BUY;
        if (!buy && (type == OrderDraft.Type.LIMIT || type == OrderDraft.Type.STOP_LIMIT)) return order.limit();
        if (buy && (type == OrderDraft.Type.STOP || type == OrderDraft.Type.STOP_LIMIT)) return order.stop();
        BigDecimal low = charged(order, price, market);
        if (order.limit() != null) low = low.min(order.limit());
        BigDecimal step = new BigDecimal(low.compareTo(TEN_CENTS) < 0 ? "0.001" : "0.01");
        return low.multiply(A_LITTLE_LESS).min(low.subtract(step));
    }
}
