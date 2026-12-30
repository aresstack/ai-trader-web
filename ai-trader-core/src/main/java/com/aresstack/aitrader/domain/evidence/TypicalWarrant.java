package com.aresstack.aitrader.domain.evidence;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;

/**
 * The warrant a purchase after a signal is made with instead of the share: a right to buy at the price the share has at
 * that moment, running long enough by the {@link ProductRules}. It is of the kind the ideas suggest and the trading
 * school teaches. Nobody issued it, and past prices of warrants are not to be had, so its prices come from the model of
 * Black and Scholes.
 *
 * <p>Between purchase and sale the price of the share moves, time passes, and the issuer charges for more or less
 * fluctuation than before. Interest and dividends are taken to cancel each other out.
 *
 * <p>One object per holding time, to be asked for as many cases as there are.
 */
public final class TypicalWarrant {
    /** Calendar days it runs on at least after it was sold; close to its end the time value melts fastest. */
    public static final int LEFT = 90;
    /** Issuers sell fluctuation dearer than it turns out; without this a calculated warrant would look too good. */
    public static final double SURCHARGE = 1.15;
    /** Assumed gap between ask and bid, as a part of the price. */
    public static final double SPREAD = 0.015;

    private static final double CALMEST = 0.10, WILDEST = 2, YEAR = 365;

    private final int term;
    /** Roots of the years it still runs when it is bought and when it is sold. */
    private final double bought, sold;

    /** @param tradingDays how long it is held */
    public TypicalWarrant(int tradingDays) {
        int held = calendarDays(tradingDays);
        term = Math.max(held * ProductRules.TERM_PER_HOLDING_TIME, held + LEFT);
        bought = Math.sqrt(term / YEAR);
        sold = Math.sqrt((term - held) / YEAR);
    }

    private static int calendarDays(int tradingDays) {
        return Math.max(1, Math.round(tradingDays * 7 / 5f));
    }

    /** Calendar days it runs when it is bought. */
    public int term() {
        return term;
    }

    /**
     * What it brought in percent of the amount, the gap between ask and bid already taken off; -100 when nothing is left.
     *
     * @param move   what the share did between purchase and sale, in percent
     * @param before how much it was expected to fluctuate at the purchase, see {@link ExpectedFluctuation}
     * @param after  the same at the sale
     */
    public double result(double move, double before, double after) {
        return result(move, before, after, sold);
    }

    /**
     * The same for one that was bought to be held as long as planned and was sold earlier, e.g. at its target or its stop.
     *
     * @param tradingDays how long it really was held
     */
    public double result(double move, double before, double after, int tradingDays) {
        return result(move, before, after, Math.sqrt(Math.max(1, term - calendarDays(tradingDays)) / YEAR));
    }

    private double result(double move, double before, double after, double sold) {
        double share = 1 + move / 100;
        if (share <= 0) return -100;
        // The formula of OptionMath.call for a strike of 1 and without interest, because this runs millions of times.
        double paid = 2 * OptionMath.cdf(charged(before) * bought / 2) - 1;
        double deviation = charged(after) * sold;
        double reach = Math.log(share) / deviation + deviation / 2;
        double got = share * OptionMath.cdf(reach) - OptionMath.cdf(reach - deviation);
        return (Math.max(0, got) * (1 - SPREAD / 2) / (paid * (1 + SPREAD / 2)) - 1) * 100;
    }

    private static double charged(double expected) {
        return Math.max(CALMEST, Math.min(WILDEST, expected * SURCHARGE));
    }
}
