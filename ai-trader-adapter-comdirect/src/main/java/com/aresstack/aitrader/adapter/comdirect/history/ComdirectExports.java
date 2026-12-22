package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.application.trading.history.TradeExportReader;

import java.util.List;

/**
 * Entry point of the comdirect export readers for the composition root. The signature is fixed;
 * the history package replaces the body with one reader per export type.
 */
public final class ComdirectExports {
    private ComdirectExports() {
    }

    public static List<TradeExportReader> readers() {
        return List.of();
    }
}
