package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;

public final class TbmxMarketDataPort implements MarketDataPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private final TbmxSharedSubscriptions shared;

    public TbmxMarketDataPort(TbmxSnapshotClient client) {
        this.client = client;
        this.shared = new TbmxSharedSubscriptions(client);
    }

    @Override public MarketDataSnapshot load(Listing listing) {
        return decode(listing, client.snapshot(topic(listing)));
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot,
                                            Consumer<Throwable> onError) {
        // Share one ticker stream between windows showing the same listing.
        AutoCloseable subscription = shared.subscribe(topic(listing),
                payload -> onSnapshot.accept(decode(listing, payload)), onError);
        return () -> {
            try {
                subscription.close();
            } catch (Exception failure) {
                throw new IllegalStateException("Kursabonnement konnte nicht beendet werden.", failure);
            }
        };
    }

    private String topic(Listing listing) {
        return json.createObjectNode().put("type", "ticker").put("token", "-")
                .put("id", listing.id().value()).put("includeDayStats", true).toString();
    }

    MarketDataSnapshot decode(Listing listing, String payload) {
        try {
            JsonNode root = json.readTree(payload);
            if (root == null || !root.isObject()) throw new IllegalStateException("Kursantwort ist ungültig.");
            return new MarketDataSnapshot(listing, root.path("qualityId").asText("unknown"),
                    quote(root.path("last")), quote(root.path("bid")), quote(root.path("ask")),
                    quotePrice(root.path("pre")), quotePrice(root.path("open")),
                    quotePrice(root.path("high")), quotePrice(root.path("low")),
                    number(root.path("dayTotalSize")), Instant.now());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Kursdaten konnten nicht gelesen werden.", failure);
        }
    }

    private Optional<MarketDataSnapshot.Quote> quote(JsonNode node) {
        if (!node.isObject() || !node.path("price").isNumber()) return Optional.empty();
        Optional<Instant> time = node.path("time").isIntegralNumber()
                ? Optional.of(Instant.ofEpochMilli(node.path("time").longValue())) : Optional.empty();
        return Optional.of(new MarketDataSnapshot.Quote(node.path("price").decimalValue(),
                number(node.path("size")).orElse(null), time.orElse(null)));
    }

    private Optional<BigDecimal> quotePrice(JsonNode node) {
        return node.isObject() ? number(node.path("price")) : Optional.empty();
    }

    private Optional<BigDecimal> number(JsonNode node) {
        return node != null && node.isNumber() ? Optional.of(node.decimalValue()) : Optional.empty();
    }
}
