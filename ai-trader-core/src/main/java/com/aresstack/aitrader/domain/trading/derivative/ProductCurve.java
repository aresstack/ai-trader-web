package com.aresstack.aitrader.domain.trading.derivative;

import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * What one piece of a product is worth at any price of its underlying on any later day, in the
 * currency the product trades in. The curve is fitted to the quote it was made from: today, at
 * today's price, it is exactly the observed middle price. A model value, never a broker price.
 */
public interface ProductCurve {
    DerivativeTerms terms();

    /** Price of the underlying the curve starts from. */
    double start();

    /** Observed middle price of one piece today. */
    double price();

    /** Observed difference between ask and bid; zero when only one price is known. */
    double spread();

    /** Calendar days until the payout is determined; empty for a product without end. */
    OptionalInt days();

    /** The annual volatility the curve runs with; empty for a product that needs none. */
    OptionalDouble volatility();

    /** Whether that volatility was calculated from the observed price instead of taken from elsewhere. */
    boolean volatilityFitted();

    /**
     * @param day             calendar days from today; from the last day on the payout counts
     * @param volatilityShift change of the volatility as a fraction, e.g. 0.05 for five points more
     * @param touched         whether the barrier was touched on the way
     */
    double worth(double underlying, int day, double volatilityShift, boolean touched);

    /** The value on a day when the barrier holds unless the price itself is beyond it. */
    default double worth(double underlying, int day) {
        return worth(underlying, day, 0, false);
    }

    /** What a sale brings on a day: half the spread less than the value, the full payout on the last day. */
    default double sale(double underlying, int day, double volatilityShift, boolean touched) {
        double worth = worth(underlying, day, volatilityShift, touched);
        return settled(day) || beyondBarrier(underlying) && terms().type().hasBarrier() ? worth : Math.max(0, worth - spread() / 2);
    }

    /** Whether the product is paid out by then. */
    default boolean settled(int day) {
        return days().isPresent() && day >= days().getAsInt();
    }

    /** Whether a price of the underlying lies at or beyond the barrier that ends the product, its bonus or its protection. */
    default boolean beyondBarrier(double underlying) {
        if (terms().barrier() == null) return false;
        double barrier = terms().barrier().doubleValue();
        boolean above = terms().type() == ProductType.TURBO_SHORT || terms().type() == ProductType.REVERSE_BONUS_CERTIFICATE;
        return above ? underlying >= barrier : underlying <= barrier;
    }
}
