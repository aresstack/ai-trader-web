package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.TradingContracts;

import java.time.Instant;
import java.util.Objects;

/**
 * One stored run. Its decisions are frozen: news or candles that arrive later never change an
 * earlier decision, and running the same events again after a restart adds no trade.
 *
 * @param dataAsOf        newest data the run was allowed to see
 * @param contractVersion {@link TradingContracts#VERSION} the run was written with
 */
public record SimulationRun(RunId id, RunSpec spec, Instant createdAt, Instant dataAsOf, State state,
                            String contractVersion) {
    public enum State { RUNNING, FINISHED, CANCELLED, FAILED }

    public SimulationRun {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(state, "state");
        contractVersion = contractVersion == null ? TradingContracts.VERSION : contractVersion;
    }
}
