package com.aresstack.aitrader.domain.trading.strategy;

import java.math.BigDecimal;

/**
 * One adjustable number of a strategy. Defaults are test hypotheses, not trading rules and not a
 * promise of returns.
 */
public record StrategyParameter(String key, String label, BigDecimal minimum, BigDecimal maximum, BigDecimal step,
                                BigDecimal defaultValue, String unit) {
    public StrategyParameter {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("A parameter needs a key.");
        label = label == null ? key : label;
        unit = unit == null ? "" : unit;
    }

    public boolean accepts(BigDecimal value) {
        return value != null && (minimum == null || value.compareTo(minimum) >= 0) && (maximum == null || value.compareTo(maximum) <= 0);
    }
}
