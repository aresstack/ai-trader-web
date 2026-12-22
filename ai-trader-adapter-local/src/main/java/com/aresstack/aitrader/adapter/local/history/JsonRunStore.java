package com.aresstack.aitrader.adapter.local.history;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.history.RunProgress;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Simulation runs with their frozen trades and their progress in {@code runs.json}. After a
 * restart a run is found again under its id, so the same events never produce a second trade.
 */
final class JsonRunStore implements RunStore {
    private static final int SCHEMA = 1;

    private record Entry(SimulationRun run, List<SimulatedTrade> trades, RunProgress progress) {
    }

    private final VersionedJsonFile file;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    JsonRunStore(Path directory) {
        this.file = new VersionedJsonFile(directory.resolve("runs.json"), SCHEMA, TradingContracts.VERSION, null);
        file.read().ifPresent(this::load);
    }

    private void load(JsonNode data) {
        for (JsonNode node : data.path("runs")) {
            try {
                SimulationRun run = HistoryJson.MAPPER.treeToValue(node.path("run"), SimulationRun.class);
                List<SimulatedTrade> trades = new ArrayList<>();
                for (JsonNode trade : node.path("trades")) trades.add(HistoryJson.MAPPER.treeToValue(trade, SimulatedTrade.class));
                RunProgress progress = node.hasNonNull("progress") ? HistoryJson.MAPPER.treeToValue(node.path("progress"), RunProgress.class) : null;
                entries.put(run.id().value(), new Entry(run, trades, progress));
            } catch (JsonProcessingException | RuntimeException damaged) {
                // One unreadable run must not take the others with it.
            }
        }
    }

    private void write() {
        ObjectNode data = HistoryJson.MAPPER.createObjectNode();
        ArrayNode runs = data.putArray("runs");
        for (Entry entry : entries.values()) {
            ObjectNode node = runs.addObject();
            node.set("run", HistoryJson.MAPPER.valueToTree(entry.run()));
            node.set("trades", HistoryJson.MAPPER.valueToTree(entry.trades()));
            if (entry.progress() != null) node.set("progress", HistoryJson.MAPPER.valueToTree(entry.progress()));
        }
        file.write(data);
    }

    @Override public synchronized List<SimulationRun> runs() {
        return entries.values().stream().map(Entry::run).toList();
    }

    @Override public synchronized List<SimulatedTrade> trades(RunId run) {
        Entry entry = entries.get(run.value());
        return entry == null ? List.of() : entry.trades();
    }

    @Override public synchronized void save(SimulationRun run, List<SimulatedTrade> trades) {
        Entry previous = entries.get(run.id().value());
        save(run, trades, previous == null ? null : previous.progress());
    }

    @Override public synchronized void save(SimulationRun run, List<SimulatedTrade> trades, RunProgress progress) {
        entries.put(run.id().value(), new Entry(run, List.copyOf(trades), progress));
        write();
    }

    @Override public synchronized Optional<RunProgress> progress(RunId run) {
        Entry entry = entries.get(run.value());
        return entry == null ? Optional.empty() : Optional.ofNullable(entry.progress());
    }
}
