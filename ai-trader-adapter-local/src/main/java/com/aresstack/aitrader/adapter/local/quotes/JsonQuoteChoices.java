package com.aresstack.aitrader.adapter.local.quotes;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.exchanges.OrderAmount;
import com.aresstack.aitrader.application.exchanges.QuoteChoices;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Optional;

/** Keeps the choices of the windows about prices in one JSON file. What cannot be read falls back to its first value alone. */
public final class JsonQuoteChoices implements QuoteChoices.Store {
    private final VersionedJsonFile file;

    public JsonQuoteChoices(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Optional<QuoteChoices.Values> load() {
        return file.read().filter(JsonNode::isObject).map(data -> new QuoteChoices.Values(
                "SELL".equals(data.path("side").asText()) ? Side.SELL : Side.BUY, amount(data), data.path("currentOnly").asBoolean(false),
                data.path("depthSums").asBoolean(false), data.path("depthOrders").asBoolean(false), data.path("depthTimes").asBoolean(false)));
    }

    @Override public void save(QuoteChoices.Values values) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("side", values.side().name());
        values.amount().ifPresent(amount -> {
            data.put("amount", amount.value().toPlainString());
            data.put("unit", amount.unit().name());
        });
        data.put("currentOnly", values.currentOnly());
        data.put("depthSums", values.depthSums());
        data.put("depthOrders", values.depthOrders());
        data.put("depthTimes", values.depthTimes());
        file.write(data);
    }

    private static Optional<OrderAmount> amount(JsonNode data) {
        try {
            BigDecimal value = new BigDecimal(data.path("amount").asText());
            if (value.signum() <= 0) return Optional.empty();
            return Optional.of("PIECES".equals(data.path("unit").asText()) ? OrderAmount.pieces(value) : OrderAmount.money(value));
        } catch (NumberFormatException none) {
            return Optional.empty();
        }
    }
}
