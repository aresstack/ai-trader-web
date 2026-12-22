package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.cost.FeeTariff;

/**
 * Reads the versioned fee rules from where they are kept (a JSON or YAML file) and hands the
 * domain validated rules. A file that cannot be read or validated yields {@link FeeTariff#none()}
 * with the reason logged, never a guessed tariff.
 */
@FunctionalInterface
public interface FeeTariffSource {
    FeeTariff load();

    static FeeTariffSource none() {
        return FeeTariff::none;
    }
}
