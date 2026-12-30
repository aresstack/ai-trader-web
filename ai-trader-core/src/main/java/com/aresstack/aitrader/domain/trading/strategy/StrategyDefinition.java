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
 * @param summary      what it does in one plain sentence, e.g. "Kauft, wenn eine steigende Aktie kurz schwächelt."
 * @param code         catalogue number and technical name, e.g. "K09 · MACD"; for a tooltip, never for a heading
 */
public record StrategyDefinition(String id, String name, Kind kind, int ruleVersion, String description,
                                 String entryRule, String exitRule, List<StrategyParameter> parameters,
                                 List<String> requiredData, List<Integer> issues, String summary, String code) {
    public enum Kind { ENTRY, EXIT, COMPARISON }

    public StrategyDefinition(String id, String name, Kind kind, int ruleVersion, String description, String entryRule, String exitRule,
                              List<StrategyParameter> parameters, List<String> requiredData, List<Integer> issues) {
        this(id, name, kind, ruleVersion, description, entryRule, exitRule, parameters, requiredData, issues, "", "");
    }

    public StrategyDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A strategy needs an id.");
        name = name == null || name.isBlank() ? id : name;
        description = description == null ? "" : description;
        summary = summary == null || summary.isBlank() ? description : summary;
        code = code == null ? "" : code;
        entryRule = entryRule == null ? "" : entryRule;
        exitRule = exitRule == null ? "" : exitRule;
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        requiredData = requiredData == null ? List.of() : List.copyOf(requiredData);
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
