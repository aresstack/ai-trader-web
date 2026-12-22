package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.AggregationPeriod;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * A strategy chosen with its parameters. Everything an evaluation depends on is fixed here before
 * it runs: rule version, signal interval, price kind and parameters.
 *
 * @param parameters   values by parameter key; missing keys take the definition's default
 * @param priceKind    which price series the rule reads
 */
public record StrategySpec(String strategyId, int ruleVersion, Map<String, BigDecimal> parameters,
                           AggregationPeriod signalInterval, PriceKind priceKind) {
    public enum PriceKind { LAST, BID, ASK, MID }

    public StrategySpec {
        if (strategyId == null || strategyId.isBlank()) throw new IllegalArgumentException("A strategy id is required.");
        parameters = parameters == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(parameters));
        Objects.requireNonNull(signalInterval, "signalInterval");
        priceKind = priceKind == null ? PriceKind.LAST : priceKind;
    }

    public StrategySpec with(String key, BigDecimal value) {
        Map<String, BigDecimal> changed = new TreeMap<>(parameters);
        changed.put(key, value);
        return new StrategySpec(strategyId, ruleVersion, changed, signalInterval, priceKind);
    }

    /**
     * Version key of this exact configuration: equal specs give equal keys, any changed parameter
     * a different one. Runs and exports carry it.
     */
    public String parameterVersion() {
        StringBuilder text = new StringBuilder(strategyId).append('@').append(ruleVersion).append('/')
                .append(signalInterval.wireValue()).append('/').append(priceKind);
        parameters.forEach((key, value) -> text.append('/').append(key).append('=').append(value.stripTrailingZeros().toPlainString()));
        return Integer.toHexString(text.toString().hashCode());
    }
}
