package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Reject topics that could create, confirm, change or cancel orders.
 *
 * <p>The client is read-only until order placement has been verified and explicitly enabled.
 * Cost estimates stay allowed because they only reference an order type inside their parameters.
 *
 * <p>The known order services are refused by name. A service nobody has looked at yet is refused
 * when its name says that it does something, e.g. {@code modifyOrder}: a new reading service needs
 * no change here, a new binding one does not get through because it was forgotten.
 */
final class TbmxReadOnlyGuard {
    private static final Set<String> ORDER_LIFECYCLE = Set.of(
            "simplecreateorder", "confirmorder", "changeorder", "cancelorder",
            // A price request creates a request in the customer's name; accepting it trades.
            "createquoterequest", "acceptquoterequest");
    /** Words of a service that does something in the customer's name; no service this program reads from has one. */
    private static final Set<String> DOING = Set.of("create", "confirm", "change", "cancel", "accept", "place", "modify", "submit",
            "execute", "approve", "release", "update", "replace", "delete", "remove", "add", "set", "buy", "sell", "transfer");
    private static final ObjectMapper JSON = new ObjectMapper();

    private TbmxReadOnlyGuard() {
    }

    /** True for a service this version never sends. */
    static boolean locked(String service) {
        return service != null && (ORDER_LIFECYCLE.contains(service.toLowerCase(Locale.ROOT)) || doesSomething(service));
    }

    static void requireReadOnly(String topic) {
        String type = type(topic);
        if (locked(type)) throw new IllegalStateException("Orderaufträge sind in dieser Version gesperrt: " + type);
    }

    /** The same for a whole message as it goes out, e.g. {@code sub 4 {"type":"ticker"}}. */
    static void requireReadOnlyMessage(String message) {
        int topic = message.indexOf('{');
        if (topic >= 0) requireReadOnly(message.substring(topic));
    }

    /** Looks at the single words of a name: "simpleCreateOrder" creates, "instrumentExchange" does not change. */
    private static boolean doesSomething(String service) {
        return Arrays.stream(service.split("(?<=[a-z0-9])(?=[A-Z])|[^A-Za-z0-9]+"))
                .anyMatch(word -> DOING.contains(word.toLowerCase(Locale.ROOT)));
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
