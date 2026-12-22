package com.aresstack.aitrader.adapter.local.plan;

import com.aresstack.aitrader.application.trading.plan.TradePlanStore;

import java.nio.file.Path;

/**
 * Entry point of the plan store for the composition root. The signature is fixed; the strategy
 * package replaces the body with its JSON store.
 */
public final class PlanStorage {
    private PlanStorage() {
    }

    public static TradePlanStore plans(Path directory) {
        return directory == null ? TradePlanStore.inMemory() : new JsonTradePlanStore(directory);
    }
}
