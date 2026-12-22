package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;

/**
 * Entry point of the derivative package for the composition root. The signature is fixed; the
 * derivative package replaces the body with its implementation.
 */
public final class DerivativeModule {
    private DerivativeModule() {
    }

    public static DerivativeAnalysis create(TradingEnvironment environment, CostPlanning costs) {
        return new DefaultDerivativeAnalysis(environment, costs == null ? CostPlanning.unavailable("Keine Kostenplanung.") : costs);
    }
}
