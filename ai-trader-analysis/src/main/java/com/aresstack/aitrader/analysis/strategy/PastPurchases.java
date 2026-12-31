package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The purchases a strategy would have made, one at a time, and the way of the money. A signal at the close of a day
 * buys at the opening price of the next one. A stop and a target wait at the exchange and end a purchase within a day;
 * everything else is decided at a close and sold at the next opening price. Nothing here looks at a day after the
 * decision it makes.
 *
 * <p>With the share all the money goes into the next purchase. With warrants every purchase takes the same stake: one
 * that expires worthless would otherwise end everything.
 */
final class PastPurchases {
    static final String STOPPED = "Stopp erreicht", TARGET = "Ziel erreicht", TIME = "Zeit um", TERM = "Laufzeit fast um";
    /** A warrant is not held into its last weeks, when its time value melts away. */
    private static final int LEFT = 30;
    /** A warrant is chosen for a holding time between these many trading days. */
    private static final int SHORTEST = 5, LONGEST = 120, USUAL = 20;
    /** Four out of five purchases of a strategy are held no longer than its warrants are chosen for. */
    private static final double MOST = 0.8;

    /**
     * How the strategy itself sells: marks of its rule, or a stop that follows the highest close.
     *
     * @param reason why it is sold; {@code null} when the marks say it themselves
     * @param when   its ways out as parts of a sentence, "beim Gegensignal …"
     */
    record OwnWay(StrategySignal[] marks, double[] trail, String reason, List<String> when) {
        private String because(int bar) {
            return reason != null ? reason : why(marks[bar]);
        }
    }

    /** What is bought: the share or a warrant on it. */
    private interface Paper {
        /** Whether its price can be told on the day it is bought. */
        boolean known(int bought);

        /**
         * In percent of the money put in, after costs.
         *
         * @param price of the share
         * @param close whether it is the price at the end of the day, otherwise one within it
         */
        double result(int bought, int now, double price, boolean close);

        /** Trading days it can be held. */
        int longest();

        boolean sameStake();
    }

    /**
     * @param trades oldest first; at most the last one is open
     * @param worth  what the money has become at the close of each day, 1 for the stake
     * @param sell   why the open purchase will be sold at the next opening price; {@code null} when nothing says so
     * @param term   calendar days the warrant runs when it is bought; 0 for the share
     */
    record Course(List<ReviewTrade> trades, double[] worth, int held, String sell, int term, boolean sameStake) {
        double result() {
            return (worth[worth.length - 1] - 1) * 100;
        }

        /** Largest fall from a high, in percent of that high, with the same stake each time in percent of the stake. */
        double setback() {
            return PastPurchases.setback(worth, sameStake);
        }

        double invested() {
            return 100.0 * held / worth.length;
        }

        int won() {
            return (int) trades.stream().filter(trade -> !trade.open() && trade.won()).count();
        }

        int closed() {
            return (int) trades.stream().filter(trade -> !trade.open()).count();
        }

        int ended(String reason) {
            return (int) trades.stream().filter(trade -> trade.sellReason().equals(reason)).count();
        }
    }

    private final PastMarket market;
    private final StrategySignal[] buys;
    private final OwnWay own;

    PastPurchases(PastMarket market, StrategySignal[] buys, OwnWay own) {
        this.market = market;
        this.buys = buys;
        this.own = own;
    }

    static String why(StrategySignal signal) {
        return String.join(" ", signal.explanation());
    }

    /**
     * When a purchase is sold, as one sentence.
     *
     * @param warrant whether it ends by itself some day
     */
    String rule(SellRules rules, boolean warrant) {
        if (rules.never()) return warrant ? "Verkauft wird erst einen Monat vor dem Ende der Laufzeit." : "Verkauft wird nie.";
        List<String> when = new ArrayList<>();
        String paid = warrant ? "dem Kaufkurs der Aktie" : "dem Kaufkurs";
        if (rules.stop() > 0) when.add(percent(rules.stop()) + " unter " + paid);
        if (rules.target() > 0) when.add(percent(rules.target()) + (rules.stop() > 0 ? " darüber" : " über " + paid));
        if (rules.days() > 0) when.add(rules.days() == 1 ? "nach einem Börsentag" : "nach " + rules.days() + " Börsentagen");
        if (rules.ownWay()) when.addAll(own.when());
        String last = when.removeLast();
        return "Verkauft wird " + (when.isEmpty() ? last : String.join(", ", when) + " oder " + last)
                + (warrant ? ", spätestens einen Monat vor dem Ende der Laufzeit." : ".");
    }

    private static String percent(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',') + " %";
    }

    /** With the share itself. */
    Course shares(SellRules rules) {
        return run(rules, new Paper() {
            @Override public boolean known(int bought) { return true; }
            @Override public double result(int bought, int now, double price, boolean close) { return market.costs.result(market.open[bought], price); }
            @Override public int longest() { return Integer.MAX_VALUE; }
            @Override public boolean sameStake() { return false; }
        }, 0);
    }

    /** With a typical warrant on the share, chosen for the time the strategy usually holds. */
    Course warrants(SellRules rules, ReviewCosts fees) {
        TypicalWarrant warrant = new TypicalWarrant(rules.days() > 0 ? Math.max(SHORTEST, Math.min(LONGEST, rules.days())) : usual(shares(rules)));
        return run(rules, new Paper() {
            @Override public boolean known(int bought) {
                return bought > 0 && !Double.isNaN(market.expected(bought - 1));
            }

            @Override public double result(int bought, int now, double price, boolean close) {
                double move = (price / market.open[bought] - 1) * 100;
                double got = warrant.result(move, market.expected(bought - 1), market.expected(close ? now : Math.max(bought, now) - 1), Math.max(1, now - bought + (close ? 1 : 0)));
                return ((1 + got / 100) * (1 - fees.sellPercent() / 100) / (1 + fees.buyPercent() / 100) - 1) * 100;
            }

            @Override public int longest() { return (warrant.term() - LEFT) * 5 / 7; }
            @Override public boolean sameStake() { return true; }
        }, warrant.term());
    }

    private int usual(Course shares) {
        int[] held = shares.trades().stream().filter(trade -> !trade.open()).mapToInt(trade -> market.bar(trade.soldAt()) - market.bar(trade.boughtAt())).sorted().toArray();
        if (held.length == 0) return USUAL;
        return Math.max(SHORTEST, Math.min(LONGEST, held[Math.max(0, (int) Math.ceil(MOST * held.length) - 1)]));
    }

    private Course run(SellRules rules, Paper paper, int term) {
        List<ReviewTrade> trades = new ArrayList<>();
        double[] worth = new double[market.days()];
        double money = 1;
        int bought = -1;
        int held = 0;
        double stop = Double.NaN;
        double target = Double.NaN;
        double highest = Double.NaN;
        double level = Double.NaN;
        String sell = null;
        for (int i = market.first; i < market.n; i++) {
            boolean sold = false;
            String end = sell;
            double price = market.open[i];
            if (bought < 0 && i > 0 && buys[i - 1] != null && paper.known(i)) {
                bought = i;
                highest = Double.NEGATIVE_INFINITY;
                level = Double.NaN;
                stop = rules.stop() > 0 ? price * (1 - rules.stop() / 100) : Double.NaN;
                target = target(rules, buys[i - 1], price);
            }
            if (bought >= 0 && end == null) {
                held++;
                // At the opening price the order is clear; when a day reaches both marks later on, the worse one counts.
                if (market.open[i] >= target) end = TARGET;
                else if (market.low[i] <= stop) {
                    end = STOPPED;
                    price = Math.min(stop, market.open[i]);
                } else if (market.high[i] >= target) {
                    end = TARGET;
                    price = target;
                }
            }
            sell = null;
            if (bought >= 0 && end != null) {
                double result = paper.result(bought, i, price, false);
                trades.add(trade(bought, i, price, result, end));
                money = paper.sameStake() ? money + result / 100 : money * (1 + result / 100);
                bought = -1;
            } else if (bought >= 0) {
                if (rules.ownWay()) {
                    if (own.marks()[i] != null) sell = own.because(i);
                    if (own.trail() != null) {
                        if (!Double.isNaN(level) && market.close[i] < level) sell = own.reason();
                        highest = Math.max(highest, market.close[i]);
                        double next = highest - own.trail()[i];
                        if (!Double.isNaN(next) && (Double.isNaN(level) || next > level)) level = next;
                    }
                }
                int days = i - bought + 1;
                if (sell == null && rules.days() > 0 && days >= rules.days()) sell = TIME;
                if (sell == null && days >= paper.longest()) sell = TERM;
            }
            double open = bought < 0 ? 0 : paper.result(bought, i, market.close[i], true) / 100;
            worth[i - market.first] = paper.sameStake() ? money + open : money * (1 + open);
        }
        if (bought >= 0) {
            int last = market.n - 1;
            trades.add(trade(bought, -1, market.close[last], paper.result(bought, last, market.close[last], true), ""));
        }
        return new Course(trades, worth, held, bought < 0 ? null : sell, term, paper.sameStake());
    }

    /** The nearer one of the target of the strategy and that of the user; NaN for none. */
    private static double target(SellRules rules, StrategySignal signal, double paid) {
        double target = rules.target() > 0 ? paid * (1 + rules.target() / 100) : Double.NaN;
        BigDecimal aim = rules.ownWay() ? signal.target() : null;
        if (aim == null || aim.doubleValue() <= paid) return target;
        return Double.isNaN(target) ? aim.doubleValue() : Math.min(target, aim.doubleValue());
    }

    /** @param sold bar of the sale, -1 while the purchase is open */
    private ReviewTrade trade(int bought, int sold, double price, double result, String reason) {
        StrategySignal signal = buys[bought - 1];
        return new ReviewTrade(market.at(bought - 1), market.at(bought), Run.decimal(market.open[bought]), sold < 0 ? null : market.at(sold),
                Run.decimal(price), result, why(signal), reason);
    }

    static double setback(double[] worth, boolean sameStake) {
        double top = 1;
        double deepest = 0;
        for (double value : worth) {
            top = Math.max(top, value);
            deepest = Math.max(deepest, sameStake ? top - value : 1 - value / top);
        }
        return deepest * 100;
    }
}
