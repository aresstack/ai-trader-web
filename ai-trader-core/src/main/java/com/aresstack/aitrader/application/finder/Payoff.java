package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductPurchase;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.DoubleStream;
import java.util.stream.Stream;

/**
 * What purchases bring over the prices of their underlying: the lines of a payoff picture, and the part of the world
 * it shows. The figures are those of {@link ProductPurchase#sell}, so the line of a product runs through the gain a
 * list names for the target.
 */
public final class Payoff {
    /** Prices a line is worked out at, besides the levels at which it bends or breaks. */
    private static final int STEPS = 96;
    /** So many times what is usual and what is expected is in view on both sides of the present price. */
    private static final double USUAL_IN_VIEW = 1.5, EXPECTED_IN_VIEW = 1.45;
    private static final double LEAST_IN_VIEW = 0.06, MOST_IN_VIEW = Math.log(4);
    /** A strike or a barrier this far outside is still brought into view, measured by what is in view already. */
    private static final double NEAR = 0.35;
    /** How far can be looked ahead at least when a product never ends. */
    private static final int ENDLESS_DAYS = 60;
    private static final double BESIDE = 1e-7;

    private Payoff() {
    }

    /**
     * What if? The underlying stands at a price on a day, and the market expects more or less fluctuation than today.
     *
     * @param day             calendar days from today
     * @param volatilityShift change of the volatility as a fraction, e.g. 0.05 for five points more
     */
    public record Question(double price, int day, double volatilityShift) {
        /** That it comes true. */
        public static Question of(Expectation expectation) {
            return new Question(expectation.target().doubleValue(), expectation.days(), 0);
        }

        public Question at(double other) {
            return new Question(other, day, volatilityShift);
        }

        public Question on(int other) {
            return new Question(price, other, volatilityShift);
        }

        public Question shifted(double by) {
            return new Question(price, day, by);
        }
    }

    /**
     * What a picture shows. It stays the same whatever is asked, so that a line moves and not the scale behind it.
     *
     * @param low     lowest price of the underlying in view
     * @param worst   lowest result in view, in money
     * @param lastDay so many days can be looked ahead
     */
    public record Frame(double low, double high, double worst, double best, int lastDay) {
    }

    /** Results over rising prices; at a barrier there are two of them at almost the same price. */
    public record Line(double[] prices, double[] results) {
        public Line {
            if (prices.length != results.length || prices.length < 2) throw new IllegalArgumentException("a line needs two points at least");
        }

        double lowest() {
            return DoubleStream.of(results).min().orElseThrow();
        }

        double highest() {
            return DoubleStream.of(results).max().orElseThrow();
        }
    }

    /** @param volatility yearly fluctuation of the underlying as a fraction; zero when unknown */
    public static Frame frame(List<ProductPurchase> purchases, Expectation expectation, double volatility) {
        double start = purchases.getFirst().curve().start();
        double usual = ProductRules.usualMove(volatility > 0 ? volatility : UsualExpectation.ASSUMED_VOLATILITY, Math.max(5, expectation.days()));
        double expected = Math.abs(Math.log(expectation.target().doubleValue() / start));
        if (expectation.stop() != null) expected = Math.max(expected, Math.abs(Math.log(expectation.stop().doubleValue() / start)));
        double reach = Math.min(MOST_IN_VIEW, Math.max(LEAST_IN_VIEW, Math.max(usual * USUAL_IN_VIEW, expected * EXPECTED_IN_VIEW)));
        double low = start * Math.exp(-reach), high = start * Math.exp(reach), lowest = low - (high - low) * NEAR, highest = high + (high - low) * NEAR;
        for (ProductPurchase purchase : purchases) {
            for (double level : levels(purchase.curve().terms()).toArray()) {
                if (level < low && level > lowest && level > 0) low = level * 0.985;
                if (level > high && level < highest) high = level * 1.015;
            }
        }
        int day = expectation.days(), last = day;
        for (ProductPurchase purchase : purchases) last = Math.max(last, purchase.curve().days().orElse(Math.max(ENDLESS_DAYS, 2 * day)));
        double worst = 0, best = 0, atTarget = 0;
        Frame prices = new Frame(low, high, 0, 0, last);
        for (ProductPurchase purchase : purchases) {
            for (int when : new int[] {0, day, last}) {
                Line line = line(purchase, prices, when, 0);
                worst = Math.min(worst, line.lowest());
                best = Math.max(best, line.highest());
            }
            atTarget = Math.max(atTarget, purchase.sell(expectation.target().doubleValue(), day, 0).result().amount().doubleValue());
        }
        // Far beyond the target the gain of a leveraged product grows out of proportion and would press everything else flat.
        double enough = Math.max(atTarget * 1.5, -worst * 0.6);
        double most = enough > 0 ? Math.min(best, enough) : best;
        double air = Math.max(1, (most - worst) * 0.06);
        return new Frame(low, high, worst - air, most + air, last);
    }

    /** What a sale on the day brings at every price in view. */
    public static Line line(ProductPurchase purchase, Frame frame, int day, double volatilityShift) {
        TreeSet<Double> prices = new TreeSet<>();
        for (int i = 0; i <= STEPS; i++) prices.add(frame.low() + (frame.high() - frame.low()) * i / STEPS);
        levels(purchase.curve().terms()).filter(level -> level > frame.low() && level < frame.high())
                .forEach(level -> prices.addAll(List.of(level * (1 - BESIDE), level, level * (1 + BESIDE))));
        double[] at = prices.stream().mapToDouble(Double::doubleValue).toArray();
        return new Line(at, DoubleStream.of(at).map(price -> purchase.sell(price, day, volatilityShift).result().amount().doubleValue()).toArray());
    }

    /** Where the value of a product bends or breaks. */
    private static DoubleStream levels(DerivativeTerms terms) {
        return Stream.of(terms.strike(), terms.cap(), terms.barrier(), terms.certificate().bonusLevel(), terms.certificate().redemptionLevel())
                .filter(Objects::nonNull).mapToDouble(BigDecimal::doubleValue);
    }
}
