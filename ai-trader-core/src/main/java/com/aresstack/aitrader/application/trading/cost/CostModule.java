package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;

/**
 * Entry point of the cost package for the composition root. The signature is fixed; the cost
 * package replaces the body with its implementation.
 */
public final class CostModule {
    private CostModule() {
    }

    /** Prices orders in the currency of the tariff alone. */
    public static CostPlanning create(TradingEnvironment environment, FeeTariffSource tariffs) {
        return create(environment, tariffs, CurrencyRates.none());
    }

    /** @param rates converts where an order, its budget and the tariff are in different currencies */
    public static CostPlanning create(TradingEnvironment environment, FeeTariffSource tariffs, CurrencyRates rates) {
        FeeTariffSource source = tariffs == null ? FeeTariffSource.none() : tariffs;
        TradingMode mode = environment.mode();
        // The demo desk prices with the synthetic demo tariff only, never with the user's own rules.
        if (source instanceof ModeAwareTariffSource aware) return new TariffCostPlanning(() -> aware.load(mode), rates);
        return new TariffCostPlanning(source::load, rates);
    }
}
