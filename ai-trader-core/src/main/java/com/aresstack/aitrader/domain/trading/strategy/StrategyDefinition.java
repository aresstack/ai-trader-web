package com.aresstack.aitrader.domain.trading.strategy;

import java.util.List;

/**
 * One strategy of the catalogue: what it does, in words a user and an assistant can read, and
 * what can be adjusted.
 *
 * @param ruleVersion  version of the rule itself; a changed rule gets a new number and old runs keep theirs
 * @param entryRule    the entry condition in words; empty for a pure exit strategy
 * @param exitRule     the exit condition in words; empty for a pure entry strategy
 * @param requiredData what the rule needs, e.g. "20 abgeschlossene Kerzen", "Tageskerzen für EMA50"
 * @param issues       GitHub issue numbers the strategy belongs to
 */
public record StrategyDefinition(String id, String name, Kind kind, int ruleVersion, String description,
                                 String entryRule, String exitRule, List<StrategyParameter> parameters,
                                 List<String> requiredData, List<Integer> issues) {
    public enum Kind { ENTRY, EXIT, COMPARISON }

    public StrategyDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A strategy needs an id.");
        entryRule = entryRule == null ? "" : entryRule;
        exitRule = exitRule == null ? "" : exitRule;
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        requiredData = requiredData == null ? List.of() : List.copyOf(requiredData);
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
