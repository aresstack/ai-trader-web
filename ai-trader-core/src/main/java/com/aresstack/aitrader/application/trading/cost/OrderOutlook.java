package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * What comes of an order in the end, in euros after the fees of buying and selling: a purchase at its target and at its stop,
 * a sale against what its pieces have cost. A calculation, not a promise: a price can jump over a stop. A figure is
 * {@code null} where the order has no such end, or while a price or an exchange rate is missing.
 *
 * @param atTarget result when the pieces are sold at the target
 * @param atStop   result when they are sold at the stop
 * @param sold     result of a sale at the price it reckons with
 * @param entry    price a purchase reckons with, in the currency of the venue
 * @param even     price from which on a sale of the pieces bought brings back everything they have cost, in the same currency
 */
public record OrderOutlook(BigDecimal atTarget, BigDecimal atStop, BigDecimal sold, BigDecimal entry, BigDecimal even) {
    public static final OrderOutlook UNKNOWN = new OrderOutlook(null, null, null, null, null);

    /** So many pieces that the value of a single one is not lost to the rounding of cents. */
    private static final BigDecimal MANY = BigDecimal.valueOf(10_000);
    private static final BigDecimal TEN_CENTS = new BigDecimal("0.10");
    private static final int ATTEMPTS = 12;

    /** What pieces come to at a price and what the order costs, both in euros. */
    public record Charge(BigDecimal value, BigDecimal fee) {
        private BigDecimal spent() {
            return value.add(fee);
        }

        private BigDecimal received() {
            return value.subtract(fee);
        }
    }

    /** Knows the price list and the exchange rate of a security at its venue. */
    @FunctionalInterface
    public interface Charges {
        /** @return empty while the fee or the exchange rate is not known */
        Optional<Charge> of(OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity, BigDecimal price);
    }

    /**
     * @param entry  price the purchase reckons with; {@code null} while there is none
     * @param target price at which the pieces are sold again with a profit; {@code null} for none
     * @param stop   price at which they are sold again when it goes wrong; {@code null} for none
     */
    public static OrderOutlook purchase(OrderDraft.Type type, BigDecimal quantity, BigDecimal entry, BigDecimal target, BigDecimal stop, Charges charges) {
        Charge paid = entry == null ? null : charges.of(OrderDraft.Side.BUY, type, quantity, entry).orElse(null);
        if (paid == null || paid.value().signum() <= 0) return UNKNOWN;
        return new OrderOutlook(result(OrderDraft.Type.LIMIT, quantity, target, paid.spent(), charges),
                result(OrderDraft.Type.STOP, quantity, stop, paid.spent(), charges), null, entry, even(quantity, entry, paid, charges));
    }

    /**
     * @param cost   what the pieces have cost in euros, fees included; {@code null} when that is not known
     * @param market what a piece brings now; {@code null} while there is no price
     */
    public static OrderOutlook sale(OrderDraft order, BigDecimal cost, BigDecimal market, Charges charges) {
        if (cost == null) return UNKNOWN;
        BigDecimal pieces = order.quantity();
        return switch (order.type()) {
            case MARKET -> new OrderOutlook(null, null, result(order.type(), pieces, market, cost, charges), null, null);
            // A limit below the present price is executed at the present one.
            case LIMIT -> new OrderOutlook(null, null, result(order.type(), pieces, market == null ? order.limit() : order.limit().max(market), cost, charges), null, null);
            case STOP, STOP_LIMIT -> new OrderOutlook(null, result(order.type(), pieces, order.stop(), cost, charges), null, null, null);
            case OCO -> new OrderOutlook(result(order.type(), pieces, order.limit(), cost, charges), result(order.type(), pieces, order.stop(), cost, charges), null, null, null);
            // Where it ends is only known once the price turns.
            case TRAILING_STOP -> UNKNOWN;
        };
    }

    private static BigDecimal result(OrderDraft.Type type, BigDecimal quantity, BigDecimal price, BigDecimal cost, Charges charges) {
        return price == null ? null : charges.of(OrderDraft.Side.SELL, type, quantity, price).map(sale -> sale.received().subtract(cost)).orElse(null);
    }

    /** Raised by what is missing until nothing is: the fee of the sale depends on the price itself. */
    private static BigDecimal even(BigDecimal quantity, BigDecimal entry, Charge paid, Charges charges) {
        BigDecimal low = entry, missing = paid.fee();
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            BigDecimal price = tick(low.add(entry.multiply(missing).divide(paid.value(), MathContext.DECIMAL64)));
            BigDecimal result = result(OrderDraft.Type.LIMIT, quantity, price, paid.spent(), charges);
            if (result == null) return null;
            if (result.signum() >= 0) return lowest(low, price, quantity, paid, charges);
            missing = result.negate();
            low = price;
        }
        return null;
    }

    /** Where the order becomes free on the way the last step went further than it had to. */
    private static BigDecimal lowest(BigDecimal tooLow, BigDecimal enough, BigDecimal quantity, Charge paid, Charges charges) {
        BigDecimal low = tooLow, high = enough;
        while (true) {
            BigDecimal middle = tick(low.add(high).divide(BigDecimal.TWO, MathContext.DECIMAL64));
            if (middle.compareTo(high) >= 0) return high;
            BigDecimal result = result(OrderDraft.Type.LIMIT, quantity, middle, paid.spent(), charges);
            if (result != null && result.signum() >= 0) high = middle;
            else low = middle;
        }
    }

    /** The next price that can be entered. */
    private static BigDecimal tick(BigDecimal price) {
        return price.setScale(price.compareTo(TEN_CENTS) < 0 ? 3 : 2, RoundingMode.CEILING);
    }

    /** How far the price has to rise until the purchase has earned its fees, in percent; {@code null} when that is not known. */
    public BigDecimal evenPercent() {
        return even == null ? null : even.subtract(entry).movePointRight(2).divide(entry, 1, RoundingMode.HALF_UP);
    }

    /**
     * Whole pieces of a purchase that lose no more than an amount in euros when they are sold at the stop, the fees of both
     * orders included; zero when even one loses more.
     *
     * @param pieces   not more than these
     * @param possible whether the user can have so many, for instance pay for them with their fee
     * @return empty without a stop below the entry, and while the fee or the exchange rate is not known
     */
    public static Optional<BigDecimal> losing(BigDecimal most, OrderDraft.Type type, BigDecimal entry, BigDecimal stop, Charges charges, BigDecimal pieces,
                                              Predicate<BigInteger> possible) {
        if (entry == null || stop == null || stop.compareTo(entry) >= 0) return Optional.empty();
        Optional<Charge> bought = charges.of(OrderDraft.Side.BUY, type, MANY, entry), sold = charges.of(OrderDraft.Side.SELL, OrderDraft.Type.STOP, MANY, stop);
        if (bought.isEmpty() || sold.isEmpty()) return Optional.empty();
        BigDecimal piece = bought.get().value().subtract(sold.get().value()).divide(MANY, MathContext.DECIMAL64);
        if (piece.signum() <= 0) return Optional.empty();
        BigDecimal withoutFees = most.max(BigDecimal.ZERO).divide(piece, 0, RoundingMode.DOWN);
        return Optional.of(new BigDecimal(largest(withoutFees.min(pieces).toBigInteger(), number -> {
            BigDecimal quantity = new BigDecimal(number);
            return possible.test(number) && charges.of(OrderDraft.Side.BUY, type, quantity, entry)
                    .map(paid -> result(OrderDraft.Type.STOP, quantity, stop, paid.spent(), charges)).filter(result -> result.negate().compareTo(most) <= 0).isPresent();
        })));
    }

    /** Whole pieces an amount in euros is worth at a price, without fees; empty while the exchange rate is not known. */
    public static Optional<BigDecimal> worth(BigDecimal amount, OrderDraft.Type type, BigDecimal price, Charges charges) {
        return price == null ? Optional.empty() : charges.of(OrderDraft.Side.BUY, type, MANY, price).filter(many -> many.value().signum() > 0)
                .map(many -> amount.multiply(MANY).divide(many.value(), 0, RoundingMode.DOWN));
    }

    /**
     * The largest number of pieces up to {@code most} that fits, found by halving; zero when none does. From a certain amount
     * on some orders cost no fee, so all of them may fit where a few less would not: that is tried first.
     */
    public static BigInteger largest(BigInteger most, Predicate<BigInteger> fits) {
        if (most.signum() == 0 || fits.test(most)) return most;
        BigInteger none = BigInteger.ZERO, top = most;
        while (none.compareTo(top) < 0) {
            BigInteger middle = none.add(top).add(BigInteger.ONE).shiftRight(1);
            if (fits.test(middle)) none = middle;
            else top = middle.subtract(BigInteger.ONE);
        }
        return none;
    }
}
