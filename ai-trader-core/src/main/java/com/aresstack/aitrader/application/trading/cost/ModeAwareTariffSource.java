package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;

/**
 * A tariff source that keeps the synthetic demo tariff apart from the user's own: the demo desk
 * never prices with real rules and the live desk never with demo rules.
 */
public interface ModeAwareTariffSource extends FeeTariffSource {
    FeeTariff load(TradingMode mode);

    @Override default FeeTariff load() {
        return load(TradingMode.LIVE);
    }
}
