package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.domain.trading.TradingMode;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * What every part of the trading system gets from the composition root: the mode, one clock and
 * one worker. Tests pass a fixed clock and a direct executor, so every run is deterministic.
 *
 * @param worker runs blocking and long work; never the UI thread
 */
public record TradingEnvironment(TradingMode mode, Clock clock, Executor worker) {
    public TradingEnvironment {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(worker, "worker");
    }

    /** Fixed clock, work on the calling thread. */
    public static TradingEnvironment forTest(TradingMode mode, Clock clock) {
        return new TradingEnvironment(mode, clock, Runnable::run);
    }
}
