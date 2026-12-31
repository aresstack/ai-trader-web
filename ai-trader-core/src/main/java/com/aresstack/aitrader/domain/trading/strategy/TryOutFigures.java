package com.aresstack.aitrader.domain.trading.strategy;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * A {@link TryOut} in money. What the single purchases brought adds up to the result.
 *
 * @param stake     money of the first purchase; with warrants of every purchase
 * @param result    what all of it brought after costs, what is still held at its last price
 * @param held      the same for buying the share on the first day and keeping it
 * @param purchases oldest first
 * @param years     one per calendar year of the period, oldest first
 * @param gain      what a purchase brought on average that was sold with a gain; 0 without one
 * @param loss      the same for those sold with a loss, below 0; 0 without one
 * @param perLost   euro won for every euro lost; {@link Double#NaN} without a loss
 * @param setback   largest fall from a high on the way, as a positive number
 * @param losses    most purchases with a loss one after the other
 * @param fees      what buying and selling cost altogether, taken off already
 * @param duration  calendar days a finished purchase was held on average
 */
public record TryOutFigures(double stake, double result, double held, List<Purchase> purchases, List<Year> years, double gain, double loss,
                            double perLost, double setback, int losses, double fees, double duration) {
    /**
     * @param paid   money put into it, costs included
     * @param result what it brought after costs
     * @param days   calendar days it was held, or has been held so far
     */
    public record Purchase(ReviewTrade trade, double paid, double result, long days) {
    }

    /** What a calendar year brought, as far as it is part of the period. */
    public record Year(int year, double result, double held) {
    }

    public TryOutFigures {
        purchases = List.copyOf(purchases);
        years = List.copyOf(years);
    }

    /** @param tryOut a complete one */
    public static TryOutFigures of(TryOut tryOut, double stake) {
        StrategyTrial trial = tryOut.trial().orElseThrow();
        ReviewCosts costs = tryOut.costs();
        double buy = costs.buyPercent() / 100, sell = costs.sellPercent() / 100;
        Instant end = tryOut.review().to().atStartOfDay(ZoneOffset.UTC).toInstant();
        List<Purchase> purchases = new ArrayList<>();
        double money = stake, fees = 0, won = 0, lost = 0, duration = 0;
        int winners = 0, losers = 0, inARow = 0, losses = 0;
        for (ReviewTrade trade : trial.trades()) {
            double paid = tryOut.warrant() ? stake : money, result = paid * trade.result() / 100;
            long days = days(trade.boughtAt(), trade.open() ? end : trade.soldAt());
            purchases.add(new Purchase(trade, paid, result, days));
            money += result;
            fees += paid * buy / (1 + buy) + Math.max(0, paid + result) * sell / (1 - sell);
            if (trade.open()) continue;
            duration += days;
            if (trade.won()) {
                winners++;
                won += result;
                inARow = 0;
            } else {
                losers++;
                lost -= result;
                losses = Math.max(losses, ++inARow);
            }
        }
        List<Double> way = tryOut.money();
        double top = 0, setback = 0;
        for (double value : way) {
            top = Math.max(top, value);
            setback = Math.max(setback, top - value);
        }
        int closed = winners + losers;
        return new TryOutFigures(stake, money - stake, tryOut.review().hold() * stake / 100, purchases, years(tryOut, stake), winners == 0 ? 0 : won / winners,
                losers == 0 ? 0 : -lost / losers, lost == 0 ? Double.NaN : won / lost, setback * stake / 100, losses, fees, closed == 0 ? 0 : duration / closed);
    }

    /** The clocks change twice a year, so a day is not always 24 hours. */
    private static long days(Instant from, Instant to) {
        return Math.max(0, Math.round(Duration.between(from, to).toMinutes() / 1440.0));
    }

    private static List<Year> years(TryOut tryOut, double stake) {
        TreeMap<Integer, Integer> last = new TreeMap<>();
        for (int i = 0; i < tryOut.days().size(); i++) last.put(tryOut.days().get(i).getYear(), i);
        List<Year> years = new ArrayList<>();
        double money = 0, held = 0;
        for (var year : last.entrySet()) {
            double now = tryOut.money().get(year.getValue()), keeping = tryOut.held().get(year.getValue());
            years.add(new Year(year.getKey(), (now - money) * stake / 100, (keeping - held) * stake / 100));
            money = now;
            held = keeping;
        }
        return years;
    }
}
