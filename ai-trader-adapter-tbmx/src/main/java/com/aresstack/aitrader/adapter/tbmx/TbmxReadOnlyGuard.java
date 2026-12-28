package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.Set;

/**
 * Reject topics that could create, confirm, change or cancel orders.
 *
 * <p>The client is read-only until order placement has been verified and explicitly enabled.
 * Cost estimates stay allowed because they only reference an order type inside their parameters.
 */
final class TbmxReadOnlyGuard {
    private static final Set<String> ORDER_LIFECYCLE = Set.of(
            "simplecreateorder", "confirmorder", "changeorder", "cancelorder",
            // A price request creates a request in the customer's name; accepting it trades.
            "createquoterequest", "acceptquoterequest");
    private static final ObjectMapper JSON = new ObjectMapper();

    private TbmxReadOnlyGuard() {
    }

    /** True for a service this version never sends. */
    static boolean locked(String service) {
        return service != null && ORDER_LIFECYCLE.contains(service.toLowerCase(Locale.ROOT));
    }

    static void requireReadOnly(String topic) {
        String type = type(topic);
        if (ORDER_LIFECYCLE.contains(type.toLowerCase(Locale.ROOT))) {
            throw new IllegalStateException("Orderaufträge sind in dieser Version gesperrt: " + type);
        }
    }

    private static String type(String topic) {
        // Topics without a JSON type cannot address an order service.
        try {
            JsonNode node = topic == null ? null : JSON.readTree(topic);
            return node != null && node.isObject() ? node.path("type").asText("") : "";
        } catch (JsonProcessingException notJson) {
            return "";
        }
    }
}
