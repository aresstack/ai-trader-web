package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;

import java.util.List;

/**
 * Entry point of the history package for the composition root. The signatures are fixed; the
 * history package replaces the bodies with its implementation.
 */
public final class EvaluationModule {
    private EvaluationModule() {
    }

    public static TradeHistory history(TradingEnvironment environment, List<TradeExportReader> readers, TradeHistoryStore store) {
        return TradeHistory.unavailable("Handelshistorie noch nicht angebunden.");
    }

    public static Evaluation evaluation(TradingEnvironment environment, RunStore store, TradingData data, CostPlanning costs,
                                        DerivativeAnalysis derivatives, StrategyAnalysis strategies, TradePlans plans,
                                        TradeHistory history) {
        return Evaluation.unavailable("Backtesting noch nicht angebunden.");
    }
}
