package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class TbmxInstrumentSearchPort implements InstrumentSearchPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public TbmxInstrumentSearchPort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public List<Instrument> search(String query) {
        if (query == null || query.isBlank()) return List.of();
        try {
            String request = json.createObjectNode().put("type", "simpleSearch")
                    .put("token", "-").put("text", query.strip()).toString();
            JsonNode ids = json.readTree(client.snapshot(request));
            if (!ids.isArray()) throw new IllegalStateException("Instrumentensuche lieferte keine ID-Liste.");
            List<Instrument> result = new ArrayList<>();
            for (JsonNode item : ids) {
                String id = item.isTextual() ? item.asText() : item.path("id").asText("");
                if (!id.isBlank()) result.add(loadInstrument(id));
            }
            return List.copyOf(result);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Instrumentensuche lieferte ungültige JSON-Daten.");
        }
    }

    private Instrument loadInstrument(String id) {
        try {
            String request = json.createObjectNode().put("type", "instrument")
                    .put("token", "-").put("id", id).toString();
            JsonNode node = json.readTree(client.snapshot(request));
            if (node == null || !node.isObject() || !node.path("id").isTextual()) {
                throw new IllegalStateException("Instrumentdetails fehlen für " + id + ".");
            }
            List<String> exchanges = new ArrayList<>();
            JsonNode exchangeIds = node.path("exchangeIds");
            if (exchangeIds.isArray()) {
                for (JsonNode exchange : exchangeIds) if (exchange.isTextual()) exchanges.add(exchange.asText());
            }
            return new Instrument(node.path("id").asText(), node.path("name").asText(""),
                    String.join(", ", exchanges), "", node.path("isin").asText(""),
                    node.path("wkn").asText(""), decimal(node.get("priceFactor")), exchanges);
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Instrumentdetails konnten nicht gelesen werden.");
        }
    }

    private BigDecimal decimal(JsonNode node) {
        return node != null && node.isNumber() ? node.decimalValue() : null;
    }
}
