package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;

/**
 * Entry point of the strategy package for the composition root. The signature is fixed; the
 * strategy package replaces the body with its implementation.
 */
public final class StrategyModule {
    private StrategyModule() {
    }

    public static StrategyAnalysis create(TradingEnvironment environment, IndicatorEngine indicators) {
        return StrategyAnalysis.unavailable("Strategieauswertung noch nicht angebunden.");
    }
}
