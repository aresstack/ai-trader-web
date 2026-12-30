package com.aresstack.aitrader.adapter.local.background;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.BackgroundModel.Limits;
import com.aresstack.aitrader.application.background.BackgroundModel.State;
import com.aresstack.aitrader.application.background.Spending;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the daily limit and what language models cost day by day in one JSON file. A day that cannot be read is
 * left out, the others stay.
 */
public final class JsonSpendingStore implements BackgroundModel.Store {
    private final VersionedJsonFile file;

    public JsonSpendingStore(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public State load() {
        return file.read().filter(JsonNode::isObject).map(JsonSpendingStore::state).orElseGet(State::fresh);
    }

    @Override public void save(State state) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("on", state.limits().on());
        data.put("centsPerDay", state.limits().centsPerDay());
        data.put("greeted", state.greeted());
        ArrayNode days = data.putArray("days");
        for (Spending day : state.days()) {
            ObjectNode one = days.addObject();
            one.put("day", day.day().toString());
            ArrayNode items = one.putArray("items");
            for (Spending.Item item : day.items()) {
                items.addObject().put("purpose", item.purpose()).put("byItself", item.byItself()).put("calls", item.calls())
                        .put("dollars", item.dollars()).put("estimated", item.estimated());
            }
        }
        file.write(data);
    }

    private static State state(JsonNode data) {
        Limits standard = Limits.STANDARD;
        List<Spending> days = new ArrayList<>();
        for (JsonNode one : data.path("days")) {
            try {
                List<Spending.Item> items = new ArrayList<>();
                for (JsonNode item : one.path("items")) {
                    items.add(new Spending.Item(item.path("purpose").asText(), item.path("byItself").asBoolean(true),
                            item.path("calls").asInt(), item.path("dollars").asDouble(), item.path("estimated").asBoolean()));
                }
                days.add(new Spending(LocalDate.parse(one.path("day").asText()), items));
            } catch (DateTimeException damaged) {
                // The other days are still worth showing.
            }
        }
        return new State(new Limits(data.path("on").asBoolean(standard.on()), Math.max(0, data.path("centsPerDay").asInt(standard.centsPerDay()))),
                data.path("greeted").asBoolean(false), days);
    }
}
