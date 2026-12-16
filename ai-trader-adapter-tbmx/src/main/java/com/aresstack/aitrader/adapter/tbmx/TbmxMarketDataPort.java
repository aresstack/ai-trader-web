package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

public final class TbmxMarketDataPort implements MarketDataPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public TbmxMarketDataPort(TbmxSnapshotClient client) { this.client = client; }

    @Override public MarketDataSnapshot load(Listing listing) {
        try {
            String topic = json.createObjectNode().put("type", "ticker").put("token", "-")
                    .put("id", listing.id().value()).put("includeDayStats", true).toString();
            JsonNode root = json.readTree(client.snapshot(topic));
            if (root == null || !root.isObject()) throw new IllegalStateException("Kursantwort ist ungültig.");
            return new MarketDataSnapshot(listing, root.path("qualityId").asText("unknown"),
                    quote(root.path("last")), quote(root.path("bid")), quote(root.path("ask")),
                    price(root.path("pre")), price(root.path("open")), price(root.path("high")),
                    price(root.path("low")), price(root.path("dayTotalSize")), Instant.now());
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Kursdaten konnten nicht gelesen werden.");
        }
    }

    private Optional<MarketDataSnapshot.Quote> quote(JsonNode node) {
        if (!node.isObject() || !node.path("price").isNumber()) return Optional.empty();
        Optional<BigDecimal> size = price(node.path("size"));
        Optional<Instant> time = node.path("time").isIntegralNumber()
                ? Optional.of(Instant.ofEpochMilli(node.path("time").longValue())) : Optional.empty();
        return Optional.of(new MarketDataSnapshot.Quote(node.path("price").decimalValue(),
                size.orElse(null), time.orElse(null)));
    }

    private Optional<BigDecimal> price(JsonNode node) {
        return node != null && node.isNumber() ? Optional.of(node.decimalValue()) : Optional.empty();
    }
}
