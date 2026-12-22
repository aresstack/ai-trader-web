package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.events.EventWatch;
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
        return new DefaultTradePlans(environment, store, data);
    }

    public static PositionMonitor monitor(TradingEnvironment environment, TradePlans plans, TradingData data,
                                          CostPlanning costs, StrategyAnalysis strategies) {
        return new DefaultPositionMonitor(environment, plans, data, costs, strategies);
    }

    /**
     * Connects the position monitor with the event calendar: each position then shows whether a
     * report date falls into the plan's holding time, and every changed date gives exactly one
     * hint. A hint never blocks a sale. Without this call the monitor works as before.
     *
     * @return false when the monitor is not this package's implementation and nothing was connected
     */
    public static boolean watchEvents(PositionMonitor monitor, EventWatch watch) {
        if (!(monitor instanceof DefaultPositionMonitor own) || watch == null) return false;
        own.observeEvents(watch);
        return true;
    }
}
