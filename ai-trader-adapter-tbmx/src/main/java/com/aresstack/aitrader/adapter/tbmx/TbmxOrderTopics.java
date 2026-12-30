package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * Request texts of the order services, as the provider's own web client builds them
 * (docs/analysis/2026-12-28-order-services-static.md). Building a text sends nothing.
 *
 * <p>Only forms whose encoding was read from that client are expressed. Everything else is
 * reported through {@link #unsupported} and never guessed.
 */
final class TbmxOrderTopics {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** The socket is authenticated as a whole; the token field only has to be present. */
    private static final String TOKEN = "-";

    private TbmxOrderTopics() {
    }

    /** Why a draft cannot be expressed with read-off parameters; empty when it can. */
    static Optional<String> unsupported(OrderDraft draft) {
        if (draft.type() == OrderDraft.Type.OCO) {
            return Optional.of("Die Kodierung von OCO-Orders ist nicht bestätigt.");
        }
        if (draft.followUp() != null) return Optional.of("Die Kodierung von Folgeorders ist nicht bestätigt.");
        if (draft.validity() == OrderDraft.Validity.END_OF_MONTH) {
            return Optional.of("Die Kodierung der Gültigkeit „Ultimo“ ist nicht bestätigt.");
        }
        if (draft.restriction() != OrderDraft.Restriction.NONE && draft.validity() != null
                && draft.validity() != OrderDraft.Validity.GOOD_FOR_DAY) {
            return Optional.of("Ausführungszusätze sind nur tagesgültig kodierbar.");
        }
        if (draft.type() == OrderDraft.Type.TRAILING_STOP) {
            // The client sends a first stop price with the distance; how it derives that price is not read off.
            return Optional.of("Die Kodierung des Anfangs-Stopps einer Trailing-Stop-Order ist nicht bestätigt.");
        }
        return Optional.empty();
    }

    /** Non-binding cost inquiry for a new order. */
    static String costs(OrderDraft draft) {
        ObjectNode parameters = JSON.createObjectNode().put("requestType", "simpleCreateOrder");
        Listing listing = draft.listing();
        parameters.put("type", side(draft.side())).put("exchangeId", listing.exchangeId())
                .put("instrumentId", listing.instrumentId()).put("size", plain(draft.quantity()));
        parameters.set("expiry", expiry(draft));
        parameters.put("mode", mode(draft.type()));
        prices(parameters, draft.limit(), draft.stop(), draft.trailingOffset());
        ObjectNode topic = JSON.createObjectNode().put("type", "costs").put("token", TOKEN);
        topic.set("parameters", parameters);
        return topic.toString();
    }

    /** Non-binding cost inquiry for a LiveTrading price request. */
    static String quoteCosts(Listing listing, OrderDraft.Side side, BigDecimal quantity) {
        ObjectNode parameters = JSON.createObjectNode().put("requestType", "createQuoteRequest")
                .put("type", side(side)).put("exchangeId", listing.exchangeId())
                .put("instrumentId", listing.instrumentId()).put("size", plain(quantity));
        ObjectNode topic = JSON.createObjectNode().put("type", "costs").put("token", TOKEN);
        topic.set("parameters", parameters);
        return topic.toString();
    }

    /** Binding: create an order. */
    static String create(AccountId account, OrderDraft draft) {
        Listing listing = draft.listing();
        ObjectNode parameters = JSON.createObjectNode().put("type", side(draft.side()))
                .put("instrumentId", listing.instrumentId()).put("exchangeId", listing.exchangeId())
                .put("size", plain(draft.quantity())).put("mode", mode(draft.type()));
        prices(parameters, draft.limit(), draft.stop(), draft.trailingOffset());
        parameters.set("expiry", expiry(draft));
        parameters.put("aon", draft.restriction() == OrderDraft.Restriction.FILL_OR_KILL);
        ObjectNode topic = JSON.createObjectNode().put("type", "simpleCreateOrder").put("token", TOKEN);
        topic.set("parameters", parameters);
        return topic.put("accountId", account.value()).toString();
    }

    /** Binding: change an order; {@code parameters} is the complete new order form. */
    static String change(String orderId, ObjectNode parameters) {
        ObjectNode topic = JSON.createObjectNode().put("type", "changeOrder").put("token", TOKEN).put("orderId", orderId);
        topic.set("parameters", parameters);
        return topic.toString();
    }

    /** Binding: answer the broker's request to confirm an order it holds back. */
    static String confirm(String orderId) {
        return JSON.createObjectNode().put("type", "confirmOrder").put("token", TOKEN).put("orderId", orderId).toString();
    }

    /** Binding: cancel an order. */
    static String cancel(String orderId) {
        return JSON.createObjectNode().put("type", "cancelOrder").put("token", TOKEN).put("orderId", orderId).toString();
    }

    /** Price request to the trading partner of a LiveTrading venue. Creates a request at the broker. */
    static String quoteRequest(AccountId account, Listing listing, OrderDraft.Side side, BigDecimal quantity) {
        ObjectNode parameters = JSON.createObjectNode().put("type", side(side))
                .put("instrumentId", listing.instrumentId()).put("exchangeId", listing.exchangeId()).put("size", plain(quantity));
        ObjectNode topic = JSON.createObjectNode().put("type", "createQuoteRequest").put("token", TOKEN)
                .put("accountId", account.value());
        topic.set("parameters", parameters);
        return topic.toString();
    }

    /** Binding: trade at the offered price. */
    static String acceptQuote(String orderId) {
        return JSON.createObjectNode().put("type", "acceptQuoteRequest").put("token", TOKEN).put("orderId", orderId).toString();
    }

    /** Read one order. */
    static String order(String orderId) {
        return JSON.createObjectNode().put("type", "order").put("token", TOKEN).put("orderId", orderId).toString();
    }

    /** Read the tradable venues with the order forms they accept. */
    static String tradeExchanges() {
        return JSON.createObjectNode().put("type", "tradeExchanges").put("token", TOKEN).toString();
    }

    /** Numbers go out in plain notation, never as 1E+2. */
    static BigDecimal plain(BigDecimal value) {
        return new BigDecimal(value.stripTrailingZeros().toPlainString());
    }

    static String side(OrderDraft.Side side) {
        return side == OrderDraft.Side.BUY ? "buy" : "sell";
    }

    static String mode(OrderDraft.Type type) {
        return switch (type) {
            case MARKET -> "market";
            case LIMIT -> "limit";
            case STOP -> "stopMarket";
            case STOP_LIMIT -> "stopLimit";
            case TRAILING_STOP -> "trailingStopMarket";
            case OCO -> throw new IllegalArgumentException("Die Kodierung von OCO-Orders ist nicht bestätigt.");
        };
    }

    /** The draft's type for a provider mode, or null for a mode this application does not model. */
    static OrderDraft.Type type(String mode) {
        if (mode == null) return null;
        return switch (mode) {
            case "market" -> OrderDraft.Type.MARKET;
            case "limit" -> OrderDraft.Type.LIMIT;
            case "stopMarket" -> OrderDraft.Type.STOP;
            case "stopLimit" -> OrderDraft.Type.STOP_LIMIT;
            case "trailingStopMarket" -> OrderDraft.Type.TRAILING_STOP;
            default -> null;
        };
    }

    /** A draft without a validity is priced and placed as valid for the day, the client's own default. */
    static ObjectNode expiry(OrderDraft draft) {
        ObjectNode expiry = JSON.createObjectNode();
        OrderDraft.Validity validity = draft.validity() == null ? OrderDraft.Validity.GOOD_FOR_DAY : draft.validity();
        switch (validity) {
            case GOOD_FOR_DAY -> expiry.put("type", draft.restriction() == OrderDraft.Restriction.NONE ? "gfd" : "ioc");
            case GOOD_TILL_CANCELLED -> expiry.put("type", "gtc");
            case GOOD_TILL_DATE -> expiry.put("type", "gtd")
                    .put("value", draft.validUntil().format(DateTimeFormatter.ISO_LOCAL_DATE));
            case END_OF_MONTH -> throw new IllegalArgumentException("Die Kodierung der Gültigkeit „Ultimo“ ist nicht bestätigt.");
        }
        return expiry;
    }

    static void prices(ObjectNode parameters, BigDecimal limit, BigDecimal stop, TrailingOffset offset) {
        if (limit != null) parameters.put("limit", plain(limit));
        if (stop != null) parameters.put("stop", plain(stop));
        if (offset != null) {
            parameters.set("stopOffset", JSON.createObjectNode().put("value", plain(offset.amount()))
                    .put("percent", offset.unit() == TrailingOffset.Unit.PERCENT));
        }
    }
}
