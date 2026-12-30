package com.aresstack.aitrader.domain.replay;

import java.util.Locale;

/**
 * What buying and selling costs in an exercise: a sum per case and the fee of one order as most
 * direct banks charge it, a fixed part plus a share of the volume between two limits.
 *
 * @param amount  what is bought for in each case, in euros
 * @param percent share of the order volume in percent
 */
public record ReplayCosts(double amount, double fixed, double percent, double minimum, double maximum) {
    /** An assumption, not a quote: 4,90 € plus 0,25 %, at least 9,90 €, at most 59,90 €. */
    public static final ReplayCosts USUAL = new ReplayCosts(2_500, 4.90, 0.25, 9.90, 59.90);

    public ReplayCosts {
        if (!(amount > 0)) throw new IllegalArgumentException("amount must be positive");
    }

    public ReplayCosts withAmount(double newAmount) {
        return new ReplayCosts(newAmount, fixed, percent, minimum, maximum);
    }

    public double fee(double volume) {
        return Math.max(minimum, Math.min(maximum, fixed + volume * percent / 100));
    }

    /** What is left of a trade in percent of the amount, both fees paid. */
    public double result(double entry, double exit) {
        double proceeds = amount * exit / entry;
        return (proceeds - fee(proceeds) - amount - fee(amount)) / amount * 100;
    }

    /** What buying and selling at the same price costs, in percent of the amount. */
    public double roundTrip() {
        return 2 * fee(amount) / amount * 100;
    }

    /** "2.500 € je Fall, 11,15 € je Order". */
    public String text() {
        return String.format(Locale.GERMANY, "%,.0f € je Fall, %,.2f € je Order", amount, fee(amount));
    }
}
