package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;

/**
 * Entry point of the plan and position-monitoring part for the composition root. The signatures
 * are fixed; the strategy package replaces the bodies with its implementation.
 */
public final class PlanModule {
    private PlanModule() {
    }

    public static TradePlans plans(TradingEnvironment environment, TradePlanStore store, TradingData data) {
        return TradePlans.unavailable("Handelspläne noch nicht angebunden.");
    }

    public static PositionMonitor monitor(TradingEnvironment environment, TradePlans plans, TradingData data,
                                          CostPlanning costs, StrategyAnalysis strategies) {
        return PositionMonitor.unavailable();
    }
}
