package com.aresstack.aitrader.domain.trading.strategy;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One buying strategy looked at closely: every purchase it would have made and how it was sold by the user's rules, the
 * way of the money day by day, and what other limits would have brought. Like the review of all strategies it describes
 * the past and promises nothing.
 *
 * @param review      period, costs and holding, with this strategy as its only trial
 * @param rules       the rules everything was sold by
 * @param costs       what the purchases and sales cost; for holding they are in the review
 * @param days        trading days of the period, oldest first
 * @param money       the result at the close of each of them, in percent of the stake, what is still held included
 * @param held        the same for simply holding the share
 * @param variations  the same strategy with one limit changed, all limits in the order of {@link SellRules#choices}
 * @param warrantTerm calendar days the typical warrant runs when it is bought; 0 when the share itself is bought
 * @param share       the same with the share itself. It decides whether the strategy is any good: a warrant only
 *                    multiplies what the share does. {@code null} without a result
 */
public record TryOut(StrategyReview review, SellRules rules, ReviewCosts costs, List<LocalDate> days, List<Double> money, List<Double> held,
                     List<Variation> variations, int warrantTerm, StrategyTrial share) {
    /**
     * @param result in percent of the stake, after costs
     * @param closed purchases that were sold again
     * @param won    those of them that were sold with a gain
     * @param ended  purchases this very limit has ended; for the own way those the strategy has sold itself
     */
    public record Variation(SellRules.Limit limit, double value, double result, int closed, int won, int ended) {
    }

    public TryOut {
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(rules, "rules");
        costs = costs == null ? ReviewCosts.NONE : costs;
        days = days == null ? List.of() : List.copyOf(days);
        money = money == null ? List.of() : List.copyOf(money);
        held = held == null ? List.of() : List.copyOf(held);
        variations = variations == null ? List.of() : List.copyOf(variations);
        if (days.size() != money.size() || days.size() != held.size()) throw new IllegalArgumentException("Every day needs both results.");
    }

    /** Nothing to show, with the reason in the review or in its trial. */
    public static TryOut none(StrategyReview review, SellRules rules) {
        return new TryOut(review, rules, null, List.of(), List.of(), List.of(), List.of(), 0, null);
    }

    public Optional<StrategyTrial> trial() {
        return review.trials().stream().findFirst();
    }

    /** Whether there is a result to show. */
    public boolean complete() {
        return review.complete() && !days.isEmpty() && trial().filter(StrategyTrial::checked).isPresent();
    }

    /** Whether warrants were bought. */
    public boolean warrant() {
        return warrantTerm > 0;
    }

    /** Whether the strategy has proven itself with these rules, see {@link StrategyReview#proven}. */
    public boolean proven() {
        return share != null && review.proven(share);
    }

    public List<Variation> variations(SellRules.Limit limit) {
        return variations.stream().filter(variation -> variation.limit() == limit).toList();
    }
}
