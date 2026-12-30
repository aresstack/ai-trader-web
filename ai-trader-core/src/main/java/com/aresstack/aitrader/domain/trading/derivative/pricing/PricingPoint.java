package com.aresstack.aitrader.domain.trading.derivative.pricing;

import java.time.LocalDate;

/**
 * The state of the market a product is valued at.
 *
 * @param spot       price of the underlying in its own currency
 * @param yield      what the underlying pays out per year as a fraction; the holder of a product does not get it
 * @param volatility annual volatility as a fraction
 * @param rate       annual interest rate as a fraction
 * @param years      time to the last valuation day; endless products ignore it
 * @param touched    whether a barrier that ends a bonus or a protection was touched before this moment
 * @param day        the calendar day of this moment; only products with observation days need it
 */
public record PricingPoint(double spot, double yield, double volatility, double rate, double years, boolean touched, LocalDate day) {
    public PricingPoint at(double otherSpot) {
        return new PricingPoint(otherSpot, yield, volatility, rate, years, touched, day);
    }
}
