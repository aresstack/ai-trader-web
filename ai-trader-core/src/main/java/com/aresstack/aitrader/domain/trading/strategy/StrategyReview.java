package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.trading.Finding;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
 * @param sells       every moment a chart strategy said to sell, by the id of the selling strategy and
 *                    oldest first, whether anything was held or not
 */
public record StrategyReview(LocalDate from, LocalDate to, double hold, double holdSetback, ReviewCosts costs,
                             List<StrategyTrial> trials, Map<String, List<StrategySignal>> sells, List<Finding> findings) {
    public StrategyReview {
        costs = costs == null ? ReviewCosts.NONE : costs;
        trials = trials == null ? List.of() : List.copyOf(trials);
        sells = sells == null ? Map.of() : Map.copyOf(sells);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Nothing checked, with the reason. */
    public static StrategyReview none(List<StrategyTrial> trials, Finding reason) {
        return new StrategyReview(null, null, 0, 0, ReviewCosts.NONE, trials, Map.of(), List.of(reason));
    }

    public boolean complete() {
        return from != null;
    }

    /** The newest moment a chart strategy said to sell; empty when it never did. */
    public Optional<StrategySignal> lastSell(String strategyId) {
        List<StrategySignal> all = sells.getOrDefault(strategyId, List.of());
        return all.isEmpty() ? Optional.empty() : Optional.of(all.get(all.size() - 1));
    }

    public Optional<StrategyTrial> trial(String strategyId) {
        return trials.stream().filter(trial -> trial.strategy().id().equals(strategyId)).findFirst();
    }

    /** The strategies whose last finished bar gave a buy signal. */
    public List<StrategyTrial> buying() {
        return trials.stream().filter(trial -> trial.state() == StrategyTrial.State.BUY).toList();
    }

    /** The day between the two halves of the period; only when it is {@link #complete()}. */
    public LocalDate middle() {
        return from.plusDays(ChronoUnit.DAYS.between(from, to) / 2);
    }

    /**
     * Whether a strategy has proven itself at this security: better than holding after costs, in the first half of the
     * period as well as in the second, and with enough purchases to judge by.
     */
    public boolean proven(StrategyTrial trial) {
        return better(trial) && trial.enough() && trial.halves().first() > 0 && trial.halves().second() > 0;
    }

    /** Whether a strategy brought more than holding, however often it bought. */
    public boolean better(StrategyTrial trial) {
        return complete() && trial.checked() && trial.closed() > 0 && trial.result() > hold;
    }

    /** The buy signals worth looking at: only of strategies that have proven themselves here, the best first. */
    public List<StrategyTrial> convincing() {
        return buying().stream().filter(this::proven).sorted(Comparator.comparingDouble(trial -> -trial.result())).toList();
    }
}
