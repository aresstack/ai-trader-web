package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.trading.derivative.pricing.OptionMath;

/**
 * The same trade made with a warrant instead of the share: the same amount, bought and sold on the same days. The
 * warrant is a common one as the trading school describes it, close to the price, with three times the time the
 * exercise lasts and a narrow spread. Nobody issued it: its two prices come from the model of Black and Scholes and
 * the fluctuation of the candles up to each of the two days, so the result is a model value.
 *
 * @param strike      converted like all prices
 * @param days        trading days it still had when it was bought
 * @param fluctuation expected fluctuation at the purchase, in percent a year
 * @param leverage    by how many percent it moved with one percent of the share at the purchase
 * @param percent     what was left after fees and spread, in percent of the amount
 */
public record ReplayWarrant(double strike, int days, double fluctuation, double leverage, double percent) {
    /** Remaining life as a multiple of the time the share is to be held. */
    static final int LIFE = 3;
    /** Between buying and selling price, as a share of the value. */
    static final double SPREAD = 0.02;
    private static final double RATE = 0.02;
    private static final double YEAR = 252;
    /** The issuer charges a little more fluctuation than there was. */
    private static final double SURCHARGE = 1.1;
    private static final int LOOKED_BACK = 60;
    /** Issued strikes lie on round prices. */
    private static final double GRID = 5;

    /** @param planned trading days the share was to be held at most */
    static ReplayWarrant of(CourseFigures figures, int bought, int sold, double entry, double exit, int planned, ReplayCosts costs) {
        double strike = Math.floor(entry / GRID + 1e-9) * GRID;
        int days = LIFE * planned;
        double expected = expected(figures, bought);
        double value = value(entry, strike, expected, days);
        double later = value(exit, strike, expected(figures, sold), days - (sold - bought));
        double move = (value(entry * 1.001, strike, expected, days) - value) / value / 0.001;
        return new ReplayWarrant(strike, days, expected * 100, move, costs.result(value * (1 + SPREAD / 2), later * (1 - SPREAD / 2)));
    }

    /** What a right to buy at this strike is worth. */
    static double value(double price, double strike, double fluctuation, double tradingDays) {
        return OptionMath.call(price, strike, fluctuation, RATE, 0, Math.max(1, tradingDays) / YEAR);
    }

    /** The fluctuation an issuer reckons with on a day: that of the days before it, a year's worth as a share. */
    static double expected(CourseFigures figures, int day) {
        int from = Math.max(1, day - LOOKED_BACK + 1);
        double squares = 0;
        for (int i = from; i <= day; i++) {
            double move = Math.log(figures.close(i) / figures.close(i - 1));
            squares += move * move;
        }
        double daily = Math.sqrt(squares / Math.max(1, day - from + 1));
        return Math.max(0.12, Math.min(1.5, daily * Math.sqrt(YEAR) * SURCHARGE));
    }

    /** Weeks it still had when it was bought. */
    public int weeks() {
        return Math.round(days / 5f);
    }
}
