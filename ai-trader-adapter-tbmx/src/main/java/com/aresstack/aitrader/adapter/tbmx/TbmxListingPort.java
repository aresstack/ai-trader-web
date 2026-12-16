package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

public final class TbmxListingPort implements ListingPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public TbmxListingPort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        List<Listing> listings = new ArrayList<>();
        for (String exchangeId : instrument.exchangeIds()) {
            String id = listingId(instrument.id(), exchangeId);
            String topic = json.createObjectNode().put("type", "instrumentExchange")
                    .put("token", "-").put("id", id).toString();
            listings.add(decode(instrument, exchangeId, id, client.snapshot(topic)));
        }
        return java.util.Collections.unmodifiableList(new ArrayList<>(listings));
    }

    String listingId(String instrumentId, String exchangeId) {
        if (instrumentId == null || instrumentId.trim().isEmpty()
                || exchangeId == null || exchangeId.trim().isEmpty()) {
            throw new IllegalArgumentException("Instrument and exchange identifiers are required.");
        }
        return instrumentId + "." + exchangeId;
    }

    Listing decode(Instrument instrument, String exchangeId, String id, String payload) {
        try {
            JsonNode node = json.readTree(payload);
            if (node == null || !node.isObject()) {
                throw new IllegalStateException("Handelsplatzdetails fehlen.");
            }
            JsonNode currency = node.path("currency");
            String currencyId = currency.isObject() ? currency.path("id").asText("") : currency.asText("");
            JsonNode exchange = node.path("exchange");
            String venue = exchange.isTextual() ? exchange.asText() : exchange.path("name").asText("");
            return new Listing(new ListingId(id), instrument.id(), exchangeId, venue,
                    currencyId, instrument.priceFactor());
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Handelsplatzdetails konnten nicht gelesen werden.", failure);
        }
    }
}
