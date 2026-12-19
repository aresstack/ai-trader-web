package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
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

    @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate,
                                                 Consumer<Throwable> onError) {
        if (levels < 1) throw new IllegalArgumentException("At least one depth level is required.");
        // Separate topic from the plain ticker: the level 1 stream must not grow book sides.
        AutoCloseable subscription = shared.subscribe(depthTopic(listing, levels),
                payload -> onUpdate.accept(decodeDepth(payload)), onError);
        return () -> {
            try {
                subscription.close();
            } catch (Exception failure) {
                throw new IllegalStateException("Markttiefe-Abonnement konnte nicht beendet werden.", failure);
            }
        };
    }

    /** Same request as the web client's ticker with depth: marketDepth plus day statistics. */
    String depthTopic(Listing listing, int levels) {
        return json.createObjectNode().put("type", "ticker").put("token", "-")
                .put("id", listing.id().value()).put("marketDepth", levels)
                .put("includeDayStats", true).toString();
    }

    /**
     * Decode bidBook/askBook of a ticker payload. TBMX text deltas are already applied by the
     * subscription, so every payload is a complete snapshot. Without both book arrays the
     * provider sent no depth; bid/ask (level 1) are then deliberately not turned into lines.
     */
    MarketDepthUpdate decodeDepth(String payload) {
        Instant now = Instant.now();
        try {
            JsonNode root = json.readTree(payload);
            if (root == null || !root.isObject()) throw new IllegalStateException("Kursantwort ist ungültig.");
            String quality = root.path("qualityId").asText("unknown");
            JsonNode bids = root.path("bidBook");
            JsonNode asks = root.path("askBook");
            if (!bids.isArray() && !asks.isArray()) return new MarketDepthUpdate.NotProvided(quality, now);
            return new MarketDepthUpdate.Snapshot(book(BookSide.BID, bids), book(BookSide.ASK, asks), quality, now);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Markttiefe konnte nicht gelesen werden.", failure);
        }
    }

    private List<BookEntry> book(BookSide side, JsonNode lines) {
        if (!lines.isArray()) return List.of();
        List<BookEntry> entries = new ArrayList<>(lines.size());
        for (JsonNode line : lines) {
            if (!line.isObject() || !line.path("price").isNumber()) continue;
            BigDecimal price = line.path("price").decimalValue();
            BigDecimal size = number(line.path("size")).filter(value -> value.signum() >= 0).orElse(BigDecimal.ZERO);
            // Both clients treat a numeric zero price as an unpriced (market) line.
            Optional<BigDecimal> limit = price.signum() == 0 ? Optional.empty() : Optional.of(price);
            Optional<Instant> time = line.path("time").isIntegralNumber()
                    ? Optional.of(Instant.ofEpochMilli(line.path("time").longValue())) : Optional.empty();
            Optional<String> marketMaker = line.path("mmid").isTextual()
                    ? Optional.of(line.path("mmid").asText()) : Optional.empty();
            OptionalInt count = line.path("count").isIntegralNumber()
                    ? OptionalInt.of(line.path("count").intValue()) : OptionalInt.empty();
            entries.add(new BookEntry(side, limit, size, time, marketMaker, count));
        }
        return entries;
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
