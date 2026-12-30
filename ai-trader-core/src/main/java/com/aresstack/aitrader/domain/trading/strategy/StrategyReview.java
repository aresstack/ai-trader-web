package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.Finding;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * All buying strategies checked against the past of one security at once, next to buying it on the
 * first day and simply holding it. It describes the past and promises nothing. Dividends are in
 * neither of the two.
 *
 * @param from        first day a purchase was possible; {@code null} when nothing could be checked
 * @param to          day of the last finished bar
 * @param hold        result of holding, in percent, after one purchase and one sale
 * @param holdSetback largest fall from a high on that way, in percent, as a positive number
 * @param trials      one per strategy, in the order of the catalogue
 */
public record StrategyReview(LocalDate from, LocalDate to, double hold, double holdSetback, ReviewCosts costs,
                             List<StrategyTrial> trials, List<Finding> findings) {
    public StrategyReview {
        costs = costs == null ? ReviewCosts.NONE : costs;
        trials = trials == null ? List.of() : List.copyOf(trials);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Nothing checked, with the reason. */
    public static StrategyReview none(List<StrategyTrial> trials, Finding reason) {
        return new StrategyReview(null, null, 0, 0, ReviewCosts.NONE, trials, List.of(reason));
    }

    public boolean complete() {
        return from != null;
    }

    public Optional<StrategyTrial> trial(String strategyId) {
        return trials.stream().filter(trial -> trial.strategy().id().equals(strategyId)).findFirst();
    }

    /** The strategies whose last finished bar gave a buy signal. */
    public List<StrategyTrial> buying() {
        return trials.stream().filter(trial -> trial.state() == StrategyTrial.State.BUY).toList();
    }
}
