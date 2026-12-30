package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;

import java.math.BigDecimal;

/**
 * An expectation for somebody who has not said anything yet: a move the price often makes in the time the
 * user usually holds a position, a stop half as far on the other side, stake and loss from "Mein Handel".
 */
public final class UsualExpectation {
    /** Without any volatility known, a common share is taken to fluctuate this much. */
    public static final double ASSUMED_VOLATILITY = 0.30;
    private static final double SMALLEST_MOVE = 0.02;
    private static final double LARGEST_MOVE = 0.40;

    private UsualExpectation() {
    }

    /**
     * @param price            present price of the underlying
     * @param annualVolatility as a fraction, e.g. 0.3; zero or less when unknown
     */
    public static Expectation of(TraderProfile profile, BigDecimal price, double annualVolatility, View view) {
        return of(profile, price, annualVolatility, view, days(profile.horizon()));
    }

    /** The same for another time than the usual one: the longer it lasts, the farther the price often gets. */
    public static Expectation of(TraderProfile profile, BigDecimal price, double annualVolatility, View view, int days) {
        double usual = ProductRules.usualMove(annualVolatility > 0 ? annualVolatility : ASSUMED_VOLATILITY, days);
        double move = Math.min(LARGEST_MOVE, Math.max(SMALLEST_MOVE, usual));
        double now = price.doubleValue();
        BigDecimal target = view == View.SIDEWAYS ? price : round(now * (view == View.RISES ? 1 + move : 1 - move));
        BigDecimal stop = round(now * (view == View.FALLS ? 1 + move / 2 : view == View.RISES ? 1 - move / 2 : 1 - move));
        // On a coarse grid of prices the stop must not land on the present price.
        boolean apart = stop.compareTo(price) != 0 && stop.compareTo(target) != 0;
        return new Expectation(view, target, days, profile.stakePerTrade(), profile.lossPerTrade(), apart ? stop : null);
    }

    /** Calendar days of a usual holding time. */
    public static int days(TraderProfile.Horizon horizon) {
        return Math.max(1, (int) Math.round(horizon.tradingDays() * 7 / 5.0));
    }

    /** A price the way one says it: on a grid of about half a percent, e.g. 96.50 instead of 96.34. */
    public static BigDecimal round(double price) {
        double wanted = Math.max(price, 1e-6) * 0.005;
        double decade = Math.pow(10, Math.floor(Math.log10(wanted)));
        double step = wanted / decade < 1.5 ? decade : wanted / decade < 3.5 ? 2 * decade : wanted / decade < 7.5 ? 5 * decade : 10 * decade;
        BigDecimal grid = new BigDecimal(step).round(new java.math.MathContext(1));
        BigDecimal level = new BigDecimal(price).divide(grid, 0, java.math.RoundingMode.HALF_UP).multiply(grid).stripTrailingZeros().max(grid);
        return level.scale() < 0 ? level.setScale(0) : level;
    }
}
