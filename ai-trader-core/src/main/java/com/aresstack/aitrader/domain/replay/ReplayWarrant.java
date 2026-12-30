package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;

/**
 * The same trade made with a warrant instead of the share: the same amount, bought on the same day. The warrant is a
 * common one as the trading school describes it, close to the price, with three times the time the exercise lasts and
 * a narrow spread. Nobody issued it: its prices come from the model of Black and Scholes and the fluctuation of the
 * candles up to the day in question, so every result is a model value.
 *
 * @param strike      converted like all prices
 * @param days        trading days it had when it was bought
 * @param fluctuation expected fluctuation at the purchase, in percent a year
 * @param leverage    by how many percent it moved with one percent of the share at the purchase
 * @param paid        what it cost, spread included, in the unit of the converted price
 * @param left        trading days it still has today
 * @param expected    expected fluctuation today, in percent a year
 * @param share       price of the share today
 */
public record ReplayWarrant(double strike, int days, double fluctuation, double leverage, double paid, int left, double expected, double share,
                            ReplayCosts costs) {
    /** The issuer charges a little more fluctuation than there was. */
    static final double SURCHARGE = 1.1;
    /** Between buying and selling price, as a share of the value. */
    private static final double SPREAD = 0.02;
    private static final double RATE = 0.02;
    private static final double YEAR = 252;
    private static final int LOOKED_BACK = 60;
    /** Issued strikes lie on round prices. */
    private static final double GRID = 5;

    /**
     * @param entry   price of the share when the warrant was bought
     * @param share   its price today
     * @param planned trading days the share was to be held at most
     */
    static ReplayWarrant of(CourseFigures figures, int bought, int today, double entry, double share, int planned, ReplayCosts costs) {
        double strike = Math.floor(entry / GRID + 1e-9) * GRID;
        int days = ProductRules.TERM_PER_HOLDING_TIME * planned;
        double expected = SURCHARGE * fluctuation(figures, bought);
        double value = value(entry, strike, expected, days);
        return new ReplayWarrant(strike, days, expected * 100, omega(entry, strike, expected, days), value * (1 + SPREAD / 2), days - (today - bought),
                SURCHARGE * fluctuation(figures, today) * 100, share, costs);
    }

    /** What is left of the amount when it is sold today, in percent after fees and spread. */
    public double percent() {
        return at(share, 0);
    }

    /** The same if the share stood at this price in so many trading days and nothing else changed until then. */
    public double at(double price, int ahead) {
        return costs.result(paid, value(price, strike, expected / 100, left - ahead) * (1 - SPREAD / 2));
    }

    /** By how many percent it moves when the share moves by so many today. */
    public double swing(double percent) {
        return (value(share * (1 + percent / 100), strike, expected / 100, left) / value(share, strike, expected / 100, left) - 1) * 100;
    }

    /** Weeks it still had when it was bought. */
    public int weeks() {
        return ReplayWords.weeks(days);
    }

    // ---- the model, for every warrant of the exercises

    /** What a right to buy at this strike is worth. */
    static double value(double price, double strike, double fluctuation, double tradingDays) {
        return OptionMath.call(price, strike, fluctuation, RATE, 0, Math.max(1, tradingDays) / YEAR);
    }

    /** How much of a move of the share the right follows, 0 to 1. */
    static double delta(double price, double strike, double fluctuation, double tradingDays) {
        double step = price * 0.001;
        return (value(price + step, strike, fluctuation, tradingDays) - value(price - step, strike, fluctuation, tradingDays)) / (2 * step);
    }

    /** By how many percent the right moves with one percent of the share. */
    static double omega(double price, double strike, double fluctuation, double tradingDays) {
        return delta(price, strike, fluctuation, tradingDays) * price / value(price, strike, fluctuation, tradingDays);
    }

    /** How much the price fluctuated in the days up to this one, a year's worth as a fraction. */
    static double fluctuation(CourseFigures figures, int day) {
        int from = Math.max(1, day - LOOKED_BACK + 1);
        double squares = 0;
        for (int i = from; i <= day; i++) {
            double move = Math.log(figures.close(i) / figures.close(i - 1));
            squares += move * move;
        }
        double daily = Math.sqrt(squares / Math.max(1, day - from + 1));
        return Math.max(0.12, Math.min(1.4, daily * Math.sqrt(YEAR)));
    }
}
