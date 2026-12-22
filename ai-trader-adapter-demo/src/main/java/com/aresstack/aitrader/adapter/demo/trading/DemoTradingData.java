package com.aresstack.aitrader.adapter.demo.trading;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoDataSupply;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;

/**
 * Entry point of the deterministic demo data supply for the composition root. The signature is
 * fixed. Tests that script the demo (fills, outages, account switch) create a
 * {@link DemoDataSupply} themselves and use its {@code data()}.
 */
public final class DemoTradingData {
    private DemoTradingData() {
    }

    public static TradingData create(TradingEnvironment environment) {
        return DemoDataSupply.create(environment).data();
    }
}
