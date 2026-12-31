package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class TbmxListingPort implements ListingPort {
    private static final System.Logger LOG = System.getLogger(TbmxListingPort.class.getName());
    private static final Duration QUICK = Duration.ofSeconds(3);
    private final TbmxSnapshotClient client;
    private static final int MAX_CACHED_LISTINGS = 2_000;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Listing> cache = new ConcurrentHashMap<>();

    public TbmxListingPort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        List<String> exchangeIds = instrument.exchangeIds();
        List<Listing> listings = new ArrayList<>();
        RuntimeException firstFailure = null;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Listing>> pending = new ArrayList<>();
            for (String exchangeId : exchangeIds) pending.add(executor.submit(() -> listing(instrument, exchangeId)));
            for (int k = 0; k < pending.size(); k++) {
                try {
                    listings.add(pending.get(k).get());
                } catch (ExecutionException failed) {
                    // Keep reachable venues when a single venue cannot be described; the windows say which one is missing.
                    RuntimeException failure = runtime(failed.getCause());
                    if (firstFailure == null) firstFailure = failure;
                    LOG.log(System.Logger.Level.WARNING, "Handelsplatz " + listingId(instrument.id(), exchangeIds.get(k)) + " fehlt: "
                            + TbmxInstrumentSearchPort.reason(failure));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Handelsplatzabruf abgebrochen.", interrupted);
                }
            }
        }
        if (listings.isEmpty() && firstFailure != null) throw firstFailure;
        return List.copyOf(listings);
    }

    private Listing listing(Instrument instrument, String exchangeId) {
        String id = listingId(instrument.id(), exchangeId);
        Listing cached = cache.get(id);
        if (cached != null) return cached;
        String topic = json.createObjectNode().put("type", "instrumentExchange")
                .put("token", "-").put("id", id).toString();
        Listing loaded;
        long asked = System.nanoTime();
        try {
            loaded = decode(instrument, exchangeId, id, client.snapshot(topic));
        } catch (RuntimeException refused) {
            // The broker named the venue itself, so a quick refusal is only believed the second time.
            if (System.nanoTime() - asked > QUICK.toNanos()) throw refused;
            loaded = decode(instrument, exchangeId, id, client.snapshot(topic));
        }
        if (cache.size() >= MAX_CACHED_LISTINGS) cache.clear();
        cache.put(id, loaded);
        return loaded;
    }

    private static RuntimeException runtime(Throwable cause) {
        return cause instanceof RuntimeException runtime ? runtime
                : new IllegalStateException("Handelsplatzdetails nicht verfügbar.", cause);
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
