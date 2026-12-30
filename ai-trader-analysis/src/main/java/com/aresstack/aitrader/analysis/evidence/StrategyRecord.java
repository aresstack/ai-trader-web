package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.strategy.PatternSignals;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

/**
 * Which measured signal belongs to a strategy as its user has set it. The strategies are measured with
 * the settings they come with, and every pattern on its own: a strategy told to go by the hammer has the
 * record of the hammer. With other numbers nobody measured it. What is left then is the record of the
 * usual ones, and whoever shows it has to say so.
 *
 * @param id    key of the measured signal
 * @param asSet whether it was measured with the very settings the strategy has
 */
public record StrategyRecord(String id, boolean asSet) {
    /** These do not change when a signal comes: how long it stays valid, and which pattern is asked for, which is in the id. */
    private static final Set<String> SAME_SIGNALS = Set.of("validBars", PatternSignals.BUY, PatternSignals.SELL);

    /** Empty for a selling rule that works on a position: without one there is nothing to measure. */
    public static Optional<StrategyRecord> of(StrategyDefinition strategy, StrategySpec spec) {
        boolean selling = strategy.kind() == StrategyDefinition.Kind.EXIT;
        Optional<String> rule = selling ? CatalogStrategyIds.entryOf(strategy.id()) : Optional.of(strategy.id());
        if (rule.isEmpty()) return Optional.empty();
        Optional<PatternKind> pattern = PatternSignals.chosen(spec, selling);
        String id = pattern.isPresent() ? PatternSubjects.acting(pattern.get(), !selling)
                : selling ? EvidenceIds.strategySell(rule.get()) : EvidenceIds.strategyBuy(rule.get());
        PatternSettings chart = PatternRules.inForce();
        boolean asSet = PatternSignals.settings(spec, chart).equals(chart)
                && strategy.parameters().stream().allMatch(parameter -> usual(parameter, spec.parameters().get(parameter.key())));
        return Optional.of(new StrategyRecord(id, asSet));
    }

    private static boolean usual(StrategyParameter parameter, BigDecimal value) {
        return value == null || SAME_SIGNALS.contains(parameter.key()) || parameter.key().equals(PatternSignals.STRICTNESS)
                || value.compareTo(parameter.defaultValue()) == 0;
    }
}
