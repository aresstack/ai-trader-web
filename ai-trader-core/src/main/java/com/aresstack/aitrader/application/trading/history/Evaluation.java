package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;

import java.util.List;
import java.util.Optional;

/**
 * Replays, backtests and the virtual parallel portfolio. A run sees data only up to each
 * decision's moment, freezes what it decided and is reproducible from its spec. Simulated results
 * stay apart from real ones everywhere.
 */
public interface Evaluation {
    /** Start a run; an identical spec on identical data returns the stored run instead of a second one. */
    SimulationRun start(RunSpec spec);

    void cancel(RunId run);

    List<SimulationRun> runs();

    Optional<SimulationRun> run(RunId run);

    /** Positions and skipped signals of a run. */
    List<SimulatedTrade> trades(RunId run);

    PerformanceReport report(RunId run);

    /** Runs of one research question side by side; each keeps its own report. */
    List<PerformanceReport> compare(List<RunId> runs);

    /** A run as a table with model, rule and parameter versions in every row. */
    CsvTable export(RunId run);

    /** The virtual parallel portfolio as it stands. */
    List<ShadowPosition> shadowPortfolio();

    static Evaluation unavailable(String reason) {
        return new Evaluation() {
            @Override public SimulationRun start(RunSpec spec) { throw new UnsupportedOperationException(reason); }
            @Override public void cancel(RunId run) { }
            @Override public List<SimulationRun> runs() { return List.of(); }
            @Override public Optional<SimulationRun> run(RunId run) { return Optional.empty(); }
            @Override public List<SimulatedTrade> trades(RunId run) { return List.of(); }
            @Override public PerformanceReport report(RunId run) { throw new UnsupportedOperationException(reason); }
            @Override public List<PerformanceReport> compare(List<RunId> runs) { return List.of(); }
            @Override public CsvTable export(RunId run) { throw new UnsupportedOperationException(reason); }
            @Override public List<ShadowPosition> shadowPortfolio() { return List.of(); }
        };
    }
}
