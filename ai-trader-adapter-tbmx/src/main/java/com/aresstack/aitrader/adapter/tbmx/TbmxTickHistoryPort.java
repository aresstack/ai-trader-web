package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.NotConnected;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Single trades through the {@code tickHistory} service, as the broker's Time-&amp;-Sales widget
 * uses it: listing id, range {@code <start>/now} and a limit. Every update carries the complete
 * {@code ticks} list; the transport reconstructs text deltas before it reaches this port.
 *
 * <p>Only time, price and size are read, the fields the web widget evaluates. Entries without a
 * usable time or price are counted as incomplete instead of being guessed; a missing list is an
 * empty window, like in the web widget.
 */
public final class TbmxTickHistoryPort implements TickHistoryPort {
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final TbmxSharedSubscriptions shared;
    /**
     * Windows of at most {@value #SMALL} trades are a small question and a small answer. Where the
     * provider pushes nothing by itself they are asked again every few seconds, so that the running
     * candle of a chart keeps moving; a large window costs too much for that.
     */
    private final TbmxSharedSubscriptions small;
    static final int SMALL = 100;

    public TbmxTickHistoryPort(TbmxSnapshotClient client) {
        this.shared = client == null ? null : new TbmxSharedSubscriptions(client,
                java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(60));
        this.small = client == null ? null : new TbmxSharedSubscriptions(client,
                java.time.Duration.ofSeconds(2), java.time.Duration.ofSeconds(60));
    }

    @Override public Subscription subscribe(Listing listing, TickHistoryRequest request,
                                            Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError) {
        if (shared == null) throw new NotConnected();
        // Windows with the same listing and start share one server stream.
        AutoCloseable subscription = (request.limit() <= SMALL ? small : shared).subscribe(topic(listing, request),
                payload -> onSnapshot.accept(decode(listing, request, payload)), onError);
        return () -> {
            try {
                subscription.close();
            } catch (Exception failure) {
                throw new IllegalStateException("Time-&-Sales-Abonnement konnte nicht beendet werden.", failure);
            }
        };
    }

    String topic(Listing listing, TickHistoryRequest request) {
        return json.createObjectNode().put("type", "tickHistory").put("token", "-")
                .put("id", listing.id().value()).put("range", request.start() + "/now")
                .put("limit", request.limit()).toString();
    }

    TickHistorySnapshot decode(Listing listing, TickHistoryRequest request, String payload) {
        try {
            JsonNode root = json.readTree(payload);
            if (root == null || !root.isObject()) throw new IllegalStateException("Time-&-Sales-Antwort ist ungültig.");
            JsonNode list = root.path("ticks");
            if (!list.isMissingNode() && !list.isNull() && !list.isArray()) {
                throw new IllegalStateException("Time-&-Sales-Antwort enthält keine Umsatzliste.");
            }
            List<TradeTick> ticks = new ArrayList<>();
            int incomplete = 0;
            for (JsonNode item : list) {
                TradeTick tick = tick(item);
                if (tick == null) incomplete++;
                else ticks.add(tick);
            }
            return new TickHistorySnapshot(listing, request, ticks, incomplete, Instant.now());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Time-&-Sales-Antwort konnte nicht gelesen werden.", failure);
        }
    }

    private TradeTick tick(JsonNode item) {
        Instant time = time(item.path("time"));
        JsonNode price = item.path("price");
        if (time == null || !price.isNumber()) return null;
        JsonNode size = item.path("size");
        return new TradeTick(time, price.decimalValue(), size.isNumber() ? size.decimalValue() : null);
    }

    private static Instant time(JsonNode node) {
        if (node.isIntegralNumber()) return Instant.ofEpochMilli(node.longValue());
        if (node.isTextual()) {
            try {
                return Instant.parse(node.asText());
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
        return null;
    }
}
