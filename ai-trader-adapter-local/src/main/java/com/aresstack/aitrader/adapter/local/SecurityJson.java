package com.aresstack.aitrader.adapter.local;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * A security and its listing the way the local stores write them down: whole, so that a window can be opened and
 * a price asked for right after the start, before any search has answered. What is empty is left out.
 */
public final class SecurityJson {
    private SecurityJson() {
    }

    /** @return null for no security */
    public static ObjectNode write(Instrument instrument) {
        if (instrument == null) return null;
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        node.put("id", instrument.id()).put("name", instrument.name());
        put(node, "venue", instrument.venue());
        put(node, "currency", instrument.currency());
        put(node, "isin", instrument.isin());
        put(node, "wkn", instrument.wkn());
        put(node, "symbol", instrument.symbol());
        put(node, "type", instrument.type());
        put(node, "issuer", instrument.issuer());
        if (instrument.priceFactor() != null) node.put("priceFactor", instrument.priceFactor().toPlainString());
        ArrayNode exchanges = node.putArray("exchangeIds");
        instrument.exchangeIds().forEach(exchanges::add);
        return node;
    }

    /** @return null when nothing usable is written there */
    public static Instrument instrument(JsonNode node) {
        if (node == null || !node.path("id").isTextual()) return null;
        List<String> exchanges = new ArrayList<>();
        node.path("exchangeIds").forEach(id -> exchanges.add(id.asText()));
        return new Instrument(node.path("id").asText(), node.path("name").asText(""), node.path("venue").asText(""),
                node.path("currency").asText(""), node.path("isin").asText(""), node.path("wkn").asText(""),
                number(node.path("priceFactor"), BigDecimal.ONE), exchanges, node.path("symbol").asText(""),
                node.path("type").asText(""), node.path("issuer").asText(""));
    }

    /** @return null for no listing */
    public static ObjectNode write(Listing listing) {
        if (listing == null) return null;
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        node.put("id", listing.id().value()).put("instrumentId", listing.instrumentId()).put("exchangeId", listing.exchangeId());
        put(node, "venue", listing.venue());
        put(node, "currency", listing.currency());
        if (listing.priceFactor() != null) node.put("priceFactor", listing.priceFactor().toPlainString());
        return node;
    }

    /** @return null when nothing usable is written there */
    public static Listing listing(JsonNode node) {
        if (node == null || !node.path("id").isTextual() || !node.path("exchangeId").isTextual()) return null;
        return new Listing(new ListingId(node.path("id").asText()), node.path("instrumentId").asText(""), node.path("exchangeId").asText(),
                node.path("venue").asText(""), node.path("currency").asText(""), number(node.path("priceFactor"), BigDecimal.ONE));
    }

    /** The number written there as text or number, or the stand-in. */
    public static BigDecimal number(JsonNode node, BigDecimal otherwise) {
        if (node == null || node.isMissingNode() || node.isNull()) return otherwise;
        try {
            return new BigDecimal(node.asText());
        } catch (NumberFormatException damaged) {
            return otherwise;
        }
    }

    private static void put(ObjectNode node, String name, String value) {
        if (value != null && !value.isEmpty()) node.put(name, value);
    }
}
