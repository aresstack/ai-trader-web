package com.aresstack.aitrader.adapter.local.plan;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Trade plans with all their versions in {@code plans.json}. A plan this version cannot read,
 * e.g. one written with fields of a later release, is left in the file untouched and written
 * back as it was; it is never dropped by saving another plan.
 */
final class JsonTradePlanStore implements TradePlanStore {
    static final String FILE = "plans.json";
    static final int SCHEMA = 1;

    private final ObjectMapper mapper = VersionedJsonFile.mapper().copy()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final VersionedJsonFile file;

    JsonTradePlanStore(Path directory) {
        // Write amounts and prices as text: a number in JSON would come back as 90.0 for 90 or 2.5 for 2.50.
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        this.file = new VersionedJsonFile(directory.resolve(FILE), SCHEMA, TradingContracts.VERSION, null);
    }

    @Override public synchronized List<TradePlan> load() {
        List<TradePlan> plans = new ArrayList<>();
        for (JsonNode node : nodes().values()) {
            try {
                plans.add(mapper.treeToValue(node, TradePlan.class));
            } catch (Exception unreadable) {
                // Keep the entry in the file; only this plan is missing from the list.
            }
        }
        return plans;
    }

    @Override public synchronized void save(TradePlan plan) {
        Map<String, JsonNode> nodes = nodes();
        nodes.put(plan.id().value(), mapper.valueToTree(plan));
        ObjectNode data = mapper.createObjectNode();
        ArrayNode list = data.putArray("plans");
        nodes.values().forEach(list::add);
        file.write(data);
    }

    /** The stored plans by id, in file order, readable or not. */
    private Map<String, JsonNode> nodes() {
        Map<String, JsonNode> nodes = new LinkedHashMap<>();
        JsonNode data = file.read().orElse(null);
        if (data == null || !data.path("plans").isArray()) return nodes;
        int unnamed = 0;
        for (JsonNode node : data.get("plans")) {
            String id = node.path("id").path("value").asText("");
            nodes.put(id.isEmpty() ? "?" + unnamed++ : id, node);
        }
        return nodes;
    }
}
