package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;

/**
 * A purchase of some pieces of one product: what selling them brings at any price of the underlying on any later day,
 * after the difference between ask and bid and after the fees. It is the purchase a {@link ProductAnswer} speaks of,
 * so both say the same for the same price and day. Every figure is conditional, none is a forecast.
 */
public interface ProductPurchase {
    ProductAnswer answer();

    /** What one piece is worth, without spread, fees and number of pieces. */
    ProductCurve curve();

    /**
     * What a sale on a day brings when the underlying went straight to a price.
     *
     * @param day             calendar days from today; a product that has ended by then was paid out at this price
     * @param volatilityShift change of the volatility as a fraction, e.g. 0.05 for five points more
     */
    Outcome sell(double underlying, int day, double volatilityShift);
}
