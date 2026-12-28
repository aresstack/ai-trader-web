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

    /** Candle lists are large: a silent stream is asked again after a minute, at most every five while nothing changes. */
    private final TbmxSharedSubscriptions shared;

    public TbmxHistoricalDataPort(TbmxSnapshotClient client) {
        this.client = client;
        this.shared = client == null ? null : new TbmxSharedSubscriptions(client,
                java.time.Duration.ofSeconds(60), java.time.Duration.ofMinutes(5));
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
                listing.id().value(), listing.venue(), request.start() != null ? request.start() : request.startDate(), request.period().wireValue());
        java.util.concurrent.atomic.AtomicInteger updates = new java.util.concurrent.atomic.AtomicInteger();
        AutoCloseable stream = shared.subscribe(topic, payload -> {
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
        return () -> {
            try {
                stream.close();
            } catch (Exception failure) {
                throw new IllegalStateException("Historienabonnement konnte nicht beendet werden.", failure);
            }
        };
    }

    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.tbmx.history");

    private String topic(Listing listing, HistoryRequest request) {
        String range = request.startInstant(ZoneId.systemDefault()).toString() + "/now";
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
            Instant lastEnd = optionalInstant(root.path("lastAggregateEndTime"));
            return new HistoricalDataSnapshot(listing, delivered(request.period(), candles, lastEnd), candles,
                    optionalInstant(root.path("expectedClosingTime")), lastEnd);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Historienantwort konnte nicht gelesen werden.", failure);
        }
    }

    /** So many candles on a coarser grid are no coincidence of a thinly traded instrument. */
    static final int ENOUGH_FOR_THE_GRID = 8;

    /**
     * The period the candles really have. The provider answers a range that is too long for the
     * requested period with coarser candles and does not say so. Outside the trading hours the
     * end of the last candle shows it: a quarter-hour candle ends 15 minutes after it starts.
     * While the market is open that end is simply now, so the candles themselves have to show it:
     * all of them start on the grid of a coarser period and no two are closer than that period.
     * Anything that does not clearly name a coarser period leaves the requested one.
     */
    static com.aresstack.aitrader.domain.AggregationPeriod delivered(com.aresstack.aitrader.domain.AggregationPeriod requested,
            List<Candle> candles, Instant lastEnd) {
        if (candles.isEmpty()) return requested;
        if (lastEnd != null) {
            java.time.Duration length = java.time.Duration.between(candles.get(candles.size() - 1).time(), lastEnd).plusMillis(1);
            com.aresstack.aitrader.domain.AggregationPeriod actual = com.aresstack.aitrader.domain.AggregationPeriod.ofLength(length);
            if (actual != null && actual.length().compareTo(requested.length()) > 0) return actual;
        }
        if (candles.size() < ENOUGH_FOR_THE_GRID || requested == com.aresstack.aitrader.domain.AggregationPeriod.ONE_DAY) return requested;
        long closest = Long.MAX_VALUE;
        for (int i = 1; i < candles.size(); i++) {
            long gap = candles.get(i).time().toEpochMilli() - candles.get(i - 1).time().toEpochMilli();
            if (gap > 0) closest = Math.min(closest, gap);
        }
        if (closest == Long.MAX_VALUE || closest <= requested.length().toMillis()) return requested;
        com.aresstack.aitrader.domain.AggregationPeriod coarsest = null;
        for (com.aresstack.aitrader.domain.AggregationPeriod period : com.aresstack.aitrader.domain.AggregationPeriod.values()) {
            if (period.length().compareTo(requested.length()) <= 0) continue;
            if (period == com.aresstack.aitrader.domain.AggregationPeriod.ONE_DAY) {
                // Daily candles start at the local midnight and lie 23 hours or more apart.
                ZoneId zone = ZoneId.systemDefault();
                boolean days = closest >= java.time.Duration.ofHours(23).toMillis() && candles.stream().allMatch(candle ->
                        candle.time().atZone(zone).toLocalTime().equals(java.time.LocalTime.MIDNIGHT));
                if (days) coarsest = period;
            } else {
                long step = period.length().toMillis();
                if (closest >= step && candles.stream().allMatch(candle -> candle.time().toEpochMilli() % step == 0)) coarsest = period;
            }
        }
        return coarsest == null ? requested : coarsest;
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
