package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps simulation runs with their frozen decisions, so a restart replays nothing twice. Owned by
 * the history package, which may extend it; not part of the frozen contract.
 */
public interface RunStore {
    List<SimulationRun> runs();

    List<SimulatedTrade> trades(RunId run);

    /** Store a run with its trades; an existing run of the same id is replaced as a whole. */
    void save(SimulationRun run, List<SimulatedTrade> trades);

    static RunStore inMemory() {
        Map<String, SimulationRun> runs = new LinkedHashMap<>();
        Map<String, List<SimulatedTrade>> trades = new LinkedHashMap<>();
        return new RunStore() {
            @Override public synchronized List<SimulationRun> runs() { return new ArrayList<>(runs.values()); }
            @Override public synchronized List<SimulatedTrade> trades(RunId run) { return trades.getOrDefault(run.value(), List.of()); }
            @Override public synchronized void save(SimulationRun run, List<SimulatedTrade> list) {
                runs.put(run.id().value(), run);
                trades.put(run.id().value(), List.copyOf(list));
            }
        };
    }
}
