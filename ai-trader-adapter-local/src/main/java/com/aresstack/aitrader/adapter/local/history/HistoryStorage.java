package com.aresstack.aitrader.adapter.local.history;

import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;

import java.nio.file.Path;

/**
 * Entry point of the history stores for the composition root. The signatures are fixed; the
 * history package replaces the bodies with its JSON stores.
 */
public final class HistoryStorage {
    private HistoryStorage() {
    }

    public static TradeHistoryStore trades(Path directory) {
        return new JsonTradeHistoryStore(directory);
    }

    public static RunStore runs(Path directory) {
        return new JsonRunStore(directory);
    }
}
