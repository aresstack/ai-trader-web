package com.aresstack.aitrader.domain.trading.strategy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * One adjustable number of a strategy. Defaults are test hypotheses, not trading rules and not a
 * promise of returns.
 *
 * @param choices the only values it can have, when each of them has a name; empty for a plain number
 */
public record StrategyParameter(String key, String label, BigDecimal minimum, BigDecimal maximum, BigDecimal step,
                                BigDecimal defaultValue, String unit, List<Choice> choices) {
    /** A value with a name. The number is what plans and runs store, so it keeps its meaning for good; the name is only read. */
    public record Choice(BigDecimal value, String label) {
        public Choice {
            if (value == null || label == null || label.isBlank()) throw new IllegalArgumentException("A choice needs a value and a name.");
        }

        public static Choice of(int value, String label) {
            return new Choice(BigDecimal.valueOf(value), label);
        }
    }

    public StrategyParameter {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("A parameter needs a key.");
        label = label == null ? key : label;
        unit = unit == null ? "" : unit;
        choices = choices == null ? List.of() : List.copyOf(choices);
    }

    public StrategyParameter(String key, String label, BigDecimal minimum, BigDecimal maximum, BigDecimal step, BigDecimal defaultValue, String unit) {
        this(key, label, minimum, maximum, step, defaultValue, unit, List.of());
    }

    /** One of a few named values; the first one is the default. */
    public static StrategyParameter choice(String key, String label, List<Choice> choices) {
        BigDecimal least = choices.stream().map(Choice::value).min(BigDecimal::compareTo).orElseThrow();
        BigDecimal most = choices.stream().map(Choice::value).max(BigDecimal::compareTo).orElseThrow();
        return new StrategyParameter(key, label, least, most, BigDecimal.ONE, choices.get(0).value(), "", choices);
    }

    public boolean accepts(BigDecimal value) {
        if (!choices.isEmpty()) return choice(value).isPresent();
        return value != null && (minimum == null || value.compareTo(minimum) >= 0) && (maximum == null || value.compareTo(maximum) <= 0);
    }

    /** The named value this number stands for; empty for a plain number or an unknown one. */
    public Optional<Choice> choice(BigDecimal value) {
        return value == null ? Optional.empty() : choices.stream().filter(choice -> choice.value().compareTo(value) == 0).findFirst();
    }
}
