package com.aresstack.aitrader.adapter.demo.trading;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;

/**
 * Entry point of the deterministic demo data supply for the composition root. The signature is
 * fixed; the data package replaces the body with its implementation.
 */
public final class DemoTradingData {
    private DemoTradingData() {
    }

    public static TradingData create(TradingEnvironment environment) {
        return TradingData.unavailable(TradingMode.DEMO, "Demo-Datenversorgung noch nicht angebunden.");
    }
}
