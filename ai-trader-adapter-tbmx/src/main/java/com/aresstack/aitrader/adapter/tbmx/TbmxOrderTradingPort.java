package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

/**
 * Place, change and cancel orders at the broker (services {@code simpleCreateOrder},
 * {@code changeOrder}, {@code cancelOrder}, {@code confirmOrder}).
 *
 * <p><b>Locked.</b> The connection refuses these services in {@link TbmxReadOnlyGuard} before a
 * frame is written, so on the real connection every binding call ends as "refused, nothing sent".
 * The request and answer handling behind the lock follows the provider's web client
 * (docs/analysis/2026-12-28-order-services-static.md) and is exercised with invented answers only;
 * no order was ever sent to learn the format.
 *
 * <p>Each request is written once. The protocol has no client request id, so the port remembers
 * which order an answered request produced; a request without an answer cannot be found again
 * and stays unclear until the order list shows it.
 */
public final class TbmxOrderTradingPort implements OrderTradingPort {
    static final String LOCKED = "Orderaufträge sind in dieser Version gesperrt. Es wurde nichts gesendet.";
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final TbmxOrderChannel channel;
    private final Duration answerTimeout;
    private final Map<String, String> orderByRequest = new ConcurrentHashMap<>();

    public TbmxOrderTradingPort(TbmxSnapshotClient client) {
        this(TbmxOrderChannel.of(client), Duration.ofSeconds(30));
    }

    TbmxOrderTradingPort(TbmxOrderChannel channel, Duration answerTimeout) {
        this.channel = channel;
        this.answerTimeout = answerTimeout;
    }

    /** True while the connection refuses binding order services. */
    public static boolean locked() {
        return TbmxReadOnlyGuard.locked("simpleCreateOrder");
    }

    @Override public Optional<BrokerOrder> order(AccountId account, String orderId) {
        JsonNode answer = read(orderId);
        JsonNode found = find(answer, orderId);
        return found == null ? Optional.empty() : Optional.of(TbmxAccountDataPort.decodeOrder(found, parent(answer, orderId)));
    }

    @Override public Optional<BrokerOrder> findByRequest(AccountId account, String requestId) {
        String orderId = orderByRequest.get(requestId);
        return orderId == null ? Optional.empty() : order(account, orderId);
    }

    @Override public BrokerOrder place(AccountId account, String requestId, OrderDraft draft) {
        Optional<String> unsupported = TbmxOrderTopics.unsupported(draft);
        if (unsupported.isPresent()) throw new OrderRejectedException(unsupported.get() + " Es wurde nichts gesendet.");
        return finish(account, requestId, null, send(TbmxOrderTopics.create(account, draft)), false);
    }

    @Override public BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change) {
        ObjectNode parameters = changedForm(orderId, change);
        return finish(account, requestId, orderId, send(TbmxOrderTopics.change(orderId, parameters)), false);
    }

    @Override public BrokerOrder cancel(AccountId account, String requestId, String orderId) {
        return finish(account, requestId, orderId, send(TbmxOrderTopics.cancel(orderId)), true);
    }

    @Override public BrokerOrder confirmHeld(AccountId account, String requestId, String orderId) {
        return finish(account, requestId, orderId, send(TbmxOrderTopics.confirm(orderId)), false);
    }

    /** The order's current form with the requested values replaced; the service takes the whole form. */
    ObjectNode changedForm(String orderId, OrderChange change) {
        JsonNode order = find(read(orderId), orderId);
        JsonNode state = order == null ? null : TbmxAccountDataPort.orderState(order);
        if (state == null || !state.path("size").isNumber() || !state.path("mode").isTextual() || !state.path("expiry").isObject()) {
            throw new OrderRejectedException("Die aktuelle Orderform ist nicht lesbar. Es wurde nichts gesendet.");
        }
        ObjectNode parameters = JSON.createObjectNode();
        parameters.set("size", state.path("size"));
        parameters.set("mode", state.path("mode"));
        for (String name : List.of("limit", "stop", "stopOffset")) {
            if (state.has(name) && !state.path(name).isNull()) parameters.set(name, state.path(name));
        }
        parameters.set("expiry", state.path("expiry"));
        parameters.put("aon", state.path("aon").asBoolean(false));
        if (state.path("phase").isTextual()) parameters.set("phase", state.path("phase"));
        if (change.quantity() != null) parameters.put("size", TbmxOrderTopics.plain(change.quantity()));
        if (change.limit() != null) parameters.put("limit", TbmxOrderTopics.plain(change.limit()));
        if (change.stop() != null) parameters.put("stop", TbmxOrderTopics.plain(change.stop()));
        if (change.validUntil() != null) {
            parameters.set("expiry", JSON.createObjectNode().put("type", "gtd")
                    .put("value", change.validUntil().format(DateTimeFormatter.ISO_LOCAL_DATE)));
        }
        return parameters;
    }

    private TbmxOrderAction send(String topic) {
        try {
            return TbmxOrderAction.await(channel, topic, answerTimeout.toMillis());
        } catch (TimeoutException open) {
            throw new OrderTimeoutException("keine abschließende Antwort (" + open.getMessage() + ")");
        } catch (IllegalStateException refused) {
            // Thrown before anything was written: the lock, or no connection.
            throw new OrderRejectedException(locked() ? LOCKED : refused.getMessage() + " Es wurde nichts gesendet.");
        }
    }

    private BrokerOrder finish(AccountId account, String requestId, String knownOrderId, TbmxOrderAction action, boolean cancelling) {
        String orderId = action.orderId() == null ? knownOrderId : action.orderId();
        if (orderId != null) orderByRequest.put(requestId, orderId);
        String notices = action.messages();
        switch (action.status()) {
            case FAILED -> throw new OrderRejectedException(notices.isBlank() ? "Der Broker hat die Anfrage abgelehnt." : notices);
            case CONFIRMATION_NEEDED -> {
                if (orderId == null) throw new OrderTimeoutException("Bestätigung verlangt, aber ohne Orderkennung");
                throw new ConfirmationRequiredException(orderId, notices.isBlank() ? "Der Broker verlangt eine Bestätigung." : notices);
            }
            case SUCCEEDED -> {
                if (orderId == null) throw new OrderTimeoutException("Erfolg gemeldet, aber ohne Orderkennung");
                try {
                    Optional<BrokerOrder> order = order(account, orderId);
                    if (order.isPresent()) return order.get();
                } catch (RuntimeException unreadable) {
                    // The request is through; only the look at the order failed.
                }
                // A cancellation the order list has not confirmed yet counts as requested, not as done.
                return new BrokerOrder(orderId, OrderLifecycleStatus.UNKNOWN,
                        cancelling ? OrderActionState.REQUEST_PENDING : OrderActionState.NONE, List.of());
            }
            default -> throw new OrderTimeoutException("der Broker meldet einen unklaren Stand"
                    + (notices.isBlank() ? "" : ": " + notices));
        }
    }

    private JsonNode read(String orderId) {
        String payload = channel.snapshot(TbmxOrderTopics.order(orderId));
        try {
            JsonNode root = JSON.readTree(payload);
            return root == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : root;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Die Order konnte nicht gelesen werden.");
        }
    }

    /** The order with this id: the answer itself, an entry of a list, or a leg of a pair. */
    private static JsonNode find(JsonNode root, String orderId) {
        if (root.isArray()) {
            for (JsonNode entry : root) {
                JsonNode found = find(entry, orderId);
                if (found != null) return found;
            }
            return null;
        }
        if (!root.isObject()) return null;
        if (orderId.equals(root.path("id").asText(null))) return root;
        for (JsonNode leg : root.path("legs")) {
            if (orderId.equals(leg.path("id").asText(null))) return leg;
        }
        return null;
    }

    private static JsonNode parent(JsonNode root, String orderId) {
        if (root.isArray()) {
            for (JsonNode entry : root) {
                JsonNode found = parent(entry, orderId);
                if (found != null) return found;
            }
            return null;
        }
        for (JsonNode leg : root.path("legs")) {
            if (orderId.equals(leg.path("id").asText(null))) return root;
        }
        return null;
    }
}
