package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.CarrySupply;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;

/**
 * Entry point of the derivative package for the composition root. The signature is fixed; the
 * derivative package replaces the body with its implementation.
 */
public final class DerivativeModule {
    private DerivativeModule() {
    }

    /** Without sources for interest rates and dividends: the valuation uses none and says so. */
    public static DerivativeAnalysis create(TradingEnvironment environment, CostPlanning costs) {
        return create(environment, costs, new CarrySupply());
    }

    /**
     * @param carry where interest rates and dividends come from; sources plugged in later take effect
     *              with the next valuation
     */
    public static DerivativeAnalysis create(TradingEnvironment environment, CostPlanning costs, CarrySupply carry) {
        return new DefaultDerivativeAnalysis(environment, costs == null ? CostPlanning.unavailable("Keine Kostenplanung.") : costs,
                carry == null ? new CarrySupply() : carry);
    }
}
