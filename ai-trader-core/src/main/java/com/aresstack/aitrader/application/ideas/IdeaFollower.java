package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ProductOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Follows entry, stop and target through daily prices. The same rules judge a new idea in the book and an old
 * case in a measurement, so both figures mean the same.
 *
 * <p>In doubt the outcome is the worse one: when a day touched both stop and target, the stop counts, because
 * daily prices do not tell which came first. A day that opens beyond the stop is sold at its opening price.
 */
public final class IdeaFollower {
    /** Buying and selling together, in percent of the amount; the figure the measurements use as well. */
    public static final double COSTS_PERCENT = 0.5;
    /** A close that later differs by more than this from what it was means adjusted prices, e.g. after a split. */
    private static final double ADJUSTED = 0.02;

    private IdeaFollower() {
    }

    /**
     * Where a walk through the bars ended.
     *
     * @param index    bar it ended at, or the last one looked at while it still runs
     * @param sessions trading days since the entry
     */
    public record Step(IdeaOutcome.State state, int index, double price, int sessions) {
    }

    /**
     * Walks from one bar on until stop, target or the end of the holding time.
     *
     * @param first    index of the first whole trading day after the entry
     * @param sessions trading days after which it ends at the close
     */
    public static Step walk(double stop, double target, boolean rising, List<DailyBar> bars, int first, int sessions) {
        int days = 0;
        for (int i = first; i < bars.size(); i++) {
            DailyBar bar = bars.get(i);
            days++;
            double open = bar.open().doubleValue(), high = bar.high().doubleValue(), low = bar.low().doubleValue();
            if (rising ? open <= stop : open >= stop) return new Step(IdeaOutcome.State.STOP, i, open, days);
            if (rising ? open >= target : open <= target) return new Step(IdeaOutcome.State.TARGET, i, open, days);
            if (rising ? low <= stop : high >= stop) return new Step(IdeaOutcome.State.STOP, i, stop, days);
            if (rising ? high >= target : low <= target) return new Step(IdeaOutcome.State.TARGET, i, target, days);
            if (days >= sessions) return new Step(IdeaOutcome.State.EXPIRED, i, bar.close().doubleValue(), days);
        }
        int last = bars.size() - 1;
        return new Step(IdeaOutcome.State.OPEN, last, last < 0 ? Double.NaN : bars.get(last).close().doubleValue(), days);
    }

    /**
     * How an idea stands, counted anew from the day it was written down.
     *
     * @param stock the security with its finished days and its newest price
     * @param index daily bars of the index to compare with; empty for no comparison
     * @param euros euros for one unit of the security's currency now; {@code null} when unknown
     */
    public static IdeaOutcome follow(TradeIdea idea, IdeaStock stock, List<DailyBar> index, double costs, Double euros) {
        List<DailyBar> bars = stock.bars();
        double factor = factor(idea, bars);
        PriceLevels levels = factor == 1 ? idea.levels() : scaled(idea.levels(), factor);
        int first = 0;
        while (first < bars.size() && !MarketDays.ahead(idea.security().market(), bars.get(first).session(), idea.createdAt())) first++;
        boolean rising = levels.direction() == IdeaDirection.RISING;
        Step step = walk(levels.stop().doubleValue(), levels.target().doubleValue(), rising, bars, first, idea.horizon().sessions());
        if (step.state() == IdeaOutcome.State.OPEN) {
            BigDecimal price = stock.price().orElse(levels.entry());
            LocalDate day = stock.priceDay().orElse(idea.session());
            // Nothing newer than the idea itself: it stands where it was written down.
            if (first >= bars.size() && !day.isAfter(idea.session())) return IdeaOutcome.fresh(idea);
            double percent = levels.resultPercent(price);
            return new IdeaOutcome(IdeaOutcome.State.OPEN, day, price, percent, percent - costs, market(index, idea.session(), day), step.sessions(),
                    products(idea, price.doubleValue() / factor, day, euros));
        }
        BigDecimal price = PriceLevels.price(step.price());
        LocalDate day = bars.get(step.index()).session();
        double percent = levels.resultPercent(price);
        return new IdeaOutcome(step.state(), day, price, percent, percent - costs, market(index, idea.session(), day), step.sessions(),
                products(idea, step.price() / factor, day, euros));
    }

    /** What the products written down with the idea bring at a price of the share, stated as it was before any split. */
    private static List<ProductOutcome> products(TradeIdea idea, double share, LocalDate day, Double euros) {
        List<ProductOutcome> outcomes = new ArrayList<>();
        for (IdeaProduct product : idea.products()) {
            // Without a rate at the purchase the prices are in the share's own currency, and stay in it.
            double sale = product.sale(share, day, product.euros() == null ? null : euros);
            outcomes.add(new ProductOutcome(product.kind(), product.terms().product().isin(), sale, (sale / product.price() - 1) * 100));
        }
        return outcomes;
    }

    /** What today's prices are of the prices the idea was written down with: 1, or e.g. 0.5 after a split into two. */
    public static double factor(TradeIdea idea, List<DailyBar> bars) {
        for (int i = bars.size() - 1; i >= 0; i--) {
            DailyBar bar = bars.get(i);
            if (bar.session().isBefore(idea.session())) break;
            if (!bar.session().equals(idea.session())) continue;
            double factor = bar.close().doubleValue() / idea.close().doubleValue();
            return Math.abs(factor - 1) <= ADJUSTED ? 1 : factor;
        }
        return 1;
    }

    private static PriceLevels scaled(PriceLevels levels, double factor) {
        BigDecimal by = BigDecimal.valueOf(factor);
        return new PriceLevels(levels.entry().multiply(by, MathContext.DECIMAL64), levels.stop().multiply(by, MathContext.DECIMAL64),
                levels.target().multiply(by, MathContext.DECIMAL64));
    }

    /** What the index did from the close of one day to the close of another, in percent; {@code null} when it does not reach that far. */
    static Double market(List<DailyBar> index, LocalDate from, LocalDate to) {
        BigDecimal start = closeAt(index, from), end = closeAt(index, to);
        if (start == null || end == null || start.signum() <= 0) return null;
        return (end.doubleValue() - start.doubleValue()) / start.doubleValue() * 100;
    }

    /** The close of that day, or of the last trading day before it within a week. */
    private static BigDecimal closeAt(List<DailyBar> index, LocalDate day) {
        for (int i = index.size() - 1; i >= 0; i--) {
            DailyBar bar = index.get(i);
            if (bar.session().isAfter(day)) continue;
            return bar.session().isBefore(day.minusDays(7)) ? null : bar.close();
        }
        return null;
    }

    /**
     * Whether one can still follow the idea: it is young, the price has not run away, the chance is still worth the risk
     * and the price has not come so close to the stop that the idea is as good as wrong.
     */
    static boolean followable(TradeIdea idea, IdeaOutcome outcome, double ratio) {
        return missed(idea, outcome, ratio).isEmpty();
    }

    /** Why it is too late to follow the idea, in words the user reads; empty while one still can. */
    static String missed(TradeIdea idea, IdeaOutcome outcome, double ratio) {
        if (outcome.closed()) return "Sie ist beendet";
        if (outcome.sessions() > idea.horizon().freshSessions()) return "Der Einstieg liegt schon " + IdeaText.count(outcome.sessions(), "Handelstag", "Handelstage") + " zurück";
        double stop = idea.levels().stop().doubleValue(), room = Math.abs(idea.levels().entry().doubleValue() - stop);
        if (Math.abs(outcome.price().doubleValue() - stop) < room / 2) return "Der Kurs ist dem Stopp schon zu nah";
        return idea.levels().from(outcome.price()).filter(levels -> levels.ratio() >= ratio).isPresent() ? ""
                : "Der Kurs ist schon ein Stück zum Ziel gelaufen, was bleibt, ist für das Risiko zu wenig";
    }
}
