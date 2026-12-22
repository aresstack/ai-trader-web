package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;

/**
 * Entry point of the cost package for the composition root. The signature is fixed; the cost
 * package replaces the body with its implementation.
 */
public final class CostModule {
    private CostModule() {
    }

    public static CostPlanning create(TradingEnvironment environment, FeeTariffSource tariffs) {
        return CostPlanning.unavailable("Kostenplanung noch nicht angebunden.");
    }
}
