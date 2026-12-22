package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public final class TbmxHistoricalDataPort implements HistoricalDataPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    public TbmxHistoricalDataPort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
        return decode(listing, request, client.snapshot(topic(listing, request)));
    }

    @Override public com.aresstack.aitrader.application.port.Subscription subscribe(
            Listing listing, HistoryRequest request,
            java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot,
            java.util.function.Consumer<Throwable> onError) {
        String topic = topic(listing, request);
        // Diagnostics of the data supply: the request parameters, never the token or payloads.
        LOG.log(System.Logger.Level.INFO, "aggregateHistory subscribed: listing {0} ({1}), range from {2}, period {3}",
                listing.id().value(), listing.venue(), request.startDate(), request.period().wireValue());
        java.util.concurrent.atomic.AtomicInteger updates = new java.util.concurrent.atomic.AtomicInteger();
        TbmxLiveSubscription stream = client.subscribe(topic, payload -> {
            HistoricalDataSnapshot snapshot = decode(listing, request, payload);
            int number = updates.incrementAndGet();
            List<Candle> candles = snapshot.candles();
            LOG.log(System.Logger.Level.INFO, "aggregateHistory {0} {1} update #{2}: {3} aggregates{4}, lastAggregateEnd {5}, expectedClose {6}",
                    listing.id().value(), request.period().wireValue(), number, candles.size(),
                    candles.isEmpty() ? "" : ", first " + candles.get(0).time() + ", last " + candles.get(candles.size() - 1).time(),
                    snapshot.lastAggregateEndTime(), snapshot.expectedClosingTime());
            onSnapshot.accept(snapshot);
        }, failure -> {
            LOG.log(System.Logger.Level.WARNING, "aggregateHistory {0} {1} failed after {2} updates: {3}",
                    listing.id().value(), request.period().wireValue(), updates.get(), failure.toString());
            onError.accept(failure);
        });
        return stream::close;
    }

    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.tbmx.history");

    private String topic(Listing listing, HistoryRequest request) {
        String range = request.startDate().atStartOfDay(ZoneId.systemDefault()).toInstant()
                .toString() + "/now";
        return json.createObjectNode().put("type", "aggregateHistory")
                .put("token", "-").put("id", listing.id().value())
                .put("range", range).put("period", request.period().wireValue()).toString();
    }

    HistoricalDataSnapshot decode(Listing listing, HistoryRequest request, String payload) {
        try {
            JsonNode root = json.readTree(payload);
            if (root == null || !root.isObject() || !root.path("aggregates").isArray()) {
                throw new IllegalStateException("Historienantwort enthält keine Aggregatliste.");
            }
            List<Candle> candles = new ArrayList<>();
            for (JsonNode item : root.path("aggregates")) {
                candles.add(decodeCandle(item));
            }
            return new HistoricalDataSnapshot(listing, request.period(), candles,
                    optionalInstant(root.path("expectedClosingTime")),
                    optionalInstant(root.path("lastAggregateEndTime")));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Historienantwort konnte nicht gelesen werden.", failure);
        }
    }

    private Candle decodeCandle(JsonNode item) {
        if (!item.path("time").isIntegralNumber() || !number(item, "open") || !number(item, "high")
                || !number(item, "low") || !number(item, "close") || !number(item, "volume")) {
            throw new IllegalStateException("Historienantwort enthält eine unvollständige Kerze.");
        }
        return new Candle(Instant.ofEpochMilli(item.path("time").longValue()),
                item.path("open").decimalValue(), item.path("high").decimalValue(),
                item.path("low").decimalValue(), item.path("close").decimalValue(),
                item.path("volume").decimalValue());
    }

    private boolean number(JsonNode node, String field) {
        return node.path(field).isNumber();
    }

    private Instant optionalInstant(JsonNode node) {
        return node.isIntegralNumber() ? Instant.ofEpochMilli(node.longValue()) : null;
    }
}
