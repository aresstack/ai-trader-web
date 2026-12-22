package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.application.trading.history.TradeExportReader;

import java.time.Clock;
import java.util.List;

/**
 * Entry point of the comdirect export readers for the composition root. The signature is fixed;
 * the history package replaces the body with one reader per export type.
 */
public final class ComdirectExports {
    private ComdirectExports() {
    }

    public static List<TradeExportReader> readers() {
        return readers(Clock.systemUTC());
    }

    /** The readers with a given clock for the import time, e.g. a fixed one in a test. */
    public static List<TradeExportReader> readers(Clock clock) {
        // The tax view is asked first: it is the more specific layout.
        return List.of(new TaxDetailReader(clock), new TurnoverOverviewReader(clock));
    }
}
