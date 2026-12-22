package com.aresstack.aitrader.domain.trading;

/**
 * The one shared contract version of the trading system (plans, costs, data, derivatives,
 * strategies, history). Every persisted plan, run and export names the version it was written
 * with, so a later reader can migrate or refuse it.
 *
 * <p>Change a type under {@code domain.trading} or an interface under {@code application.trading}
 * that this version froze only together with this constant and {@code docs/trading-system/contracts.md}.
 */
public final class TradingContracts {
    /** Semantic version: a new minor adds types or defaulted methods, a new major breaks readers. */
    public static final String VERSION = "1.0.0";

    private TradingContracts() {
    }
}
