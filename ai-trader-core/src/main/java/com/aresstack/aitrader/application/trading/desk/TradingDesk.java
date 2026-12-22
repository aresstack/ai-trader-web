package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.PositionMonitor;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.util.Objects;

/**
 * The UI-independent use cases of the trading system in one place: the desktop, tests and a
 * later assistant or MCP server all go through these services. None of them can send, change or
 * cancel a broker order.
 */
public record TradingDesk(TradingEnvironment environment, TradingData data, CostPlanning costs,
                          DerivativeAnalysis derivatives, StrategyAnalysis strategies, TradePlans plans,
                          PositionMonitor monitor, TradeHistory history, Evaluation evaluation) implements AutoCloseable {
    public TradingDesk {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(costs, "costs");
        Objects.requireNonNull(derivatives, "derivatives");
        Objects.requireNonNull(strategies, "strategies");
        Objects.requireNonNull(plans, "plans");
        Objects.requireNonNull(monitor, "monitor");
        Objects.requireNonNull(history, "history");
        Objects.requireNonNull(evaluation, "evaluation");
    }

    public TradingMode mode() {
        return environment.mode();
    }

    /** A desk whose every service reports that it is not available, e.g. in tests of other features. */
    public static TradingDesk unavailable() {
        String reason = "Handelssystem in dieser Umgebung nicht verfügbar.";
        return new TradingDesk(new TradingEnvironment(TradingMode.DEMO, java.time.Clock.systemUTC(), Runnable::run),
                TradingData.unavailable(TradingMode.DEMO, reason), CostPlanning.unavailable(reason),
                DerivativeAnalysis.unavailable(reason), StrategyAnalysis.unavailable(reason), TradePlans.unavailable(reason),
                PositionMonitor.unavailable(), TradeHistory.unavailable(reason), Evaluation.unavailable(reason));
    }

    @Override public void close() {
        monitor.close();
        data.close();
    }
}
