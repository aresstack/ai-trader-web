package com.aresstack.aitrader.adapter.local.history;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Imported trades and their plan assignments in {@code history.json} on the user's machine. The
 * file holds personal transactions: it stays in the data directory and is never part of an export.
 */
final class JsonTradeHistoryStore implements TradeHistoryStore {
    private static final int SCHEMA = 1;

    private final VersionedJsonFile file;
    private final Map<String, ImportedTrade> trades = new LinkedHashMap<>();
    private final Map<String, String> assignments = new LinkedHashMap<>();

    JsonTradeHistoryStore(Path directory) {
        this.file = new VersionedJsonFile(directory.resolve("history.json"), SCHEMA, TradingContracts.VERSION, null);
        file.read().ifPresent(this::load);
    }

    private void load(JsonNode data) {
        try {
            for (JsonNode node : data.path("trades")) {
                ImportedTrade trade = HistoryJson.MAPPER.treeToValue(node, ImportedTrade.class);
                trades.put(trade.id(), trade);
            }
            data.path("assignments").fields().forEachRemaining(entry -> assignments.put(entry.getKey(), entry.getValue().asText()));
        } catch (JsonProcessingException | RuntimeException damaged) {
            // Keep what could be read; the file on disk and its backup stay untouched until the next write.
        }
    }

    private void write() {
        ObjectNode data = HistoryJson.MAPPER.createObjectNode();
        data.set("trades", HistoryJson.MAPPER.valueToTree(new ArrayList<>(trades.values())));
        data.set("assignments", HistoryJson.MAPPER.valueToTree(assignments));
        file.write(data);
    }

    @Override public synchronized List<ImportedTrade> trades() {
        return new ArrayList<>(trades.values());
    }

    @Override public synchronized int append(List<ImportedTrade> added) {
        int count = 0;
        for (ImportedTrade trade : added) {
            if (trades.putIfAbsent(trade.id(), trade) == null) count++;
        }
        if (count > 0) write();
        return count;
    }

    @Override public synchronized Map<String, String> assignments() {
        return new LinkedHashMap<>(assignments);
    }

    @Override public synchronized void assign(String groupId, String planId) {
        assignments.put(groupId, planId);
        write();
    }
}
