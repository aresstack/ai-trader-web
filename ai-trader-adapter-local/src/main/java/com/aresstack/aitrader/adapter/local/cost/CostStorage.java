package com.aresstack.aitrader.adapter.local.cost;

import com.aresstack.aitrader.application.trading.cost.FeeTariffSource;

import java.nio.file.Path;

/**
 * Entry point of the cost package's local files for the composition root. The signature is
 * fixed; the cost package replaces the body with its JSON tariff reader.
 */
public final class CostStorage {
    private CostStorage() {
    }

    /** @param directory the trading data directory; the tariff file lives inside it */
    public static FeeTariffSource tariffs(Path directory) {
        return new JsonFeeTariffSource(directory);
    }
}
