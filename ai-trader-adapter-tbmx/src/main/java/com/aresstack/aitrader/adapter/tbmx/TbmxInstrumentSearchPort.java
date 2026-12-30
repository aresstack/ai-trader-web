package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class TbmxInstrumentSearchPort implements InstrumentSearchPort {
    private static final System.Logger LOG = System.getLogger(TbmxInstrumentSearchPort.class.getName());
    static final int MAX_RESOLVED_HITS = 100;
    private static final int PARALLEL_DETAIL_REQUESTS = 8;
    private static final int MAX_CACHED_INSTRUMENTS = 2_000;
    /** A hit whose details take longer does not hold up the others; the request itself only ends after 15 seconds. */
    private static final Duration DETAIL_PATIENCE = Duration.ofSeconds(5);

    private final TbmxSnapshotClient client;
    private final Duration patience;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Instrument> details = new ConcurrentHashMap<>();

    public TbmxInstrumentSearchPort(TbmxSnapshotClient client) {
        this(client, DETAIL_PATIENCE);
    }

    TbmxInstrumentSearchPort(TbmxSnapshotClient client, Duration patience) {
        this.client = client;
        this.patience = patience;
    }

    @Override public List<Instrument> search(String query) {
        return find(query).instruments();
    }

    @Override public InstrumentSearchResult find(String query) {
        if (query == null || query.isBlank()) return InstrumentSearchResult.of(List.of());
        List<String> ids = searchIds(query.strip());
        List<String> requested = ids.subList(0, Math.min(ids.size(), MAX_RESOLVED_HITS));
        List<Lookup> lookups = resolve(requested);
        List<Instrument> found = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        RuntimeException firstFailure = null;
        for (Lookup lookup : lookups) {
            if (lookup.instrument != null) {
                found.add(lookup.instrument);
                continue;
            }
            unresolved.add(lookup.id);
            reasons.add(lookup.id + " (" + reason(lookup.failure) + ")");
            if (firstFailure == null) firstFailure = lookup.failure;
        }
        if (!reasons.isEmpty()) {
            LOG.log(System.Logger.Level.INFO, "Suche \"" + query.strip() + "\": Treffer ohne Details: " + String.join(", ", reasons));
        }
        if (!requested.isEmpty() && found.isEmpty()) {
            if (firstFailure != null) throw firstFailure;
            throw new IllegalStateException("Es gibt Treffer, aber der Broker liefert keine Angaben dazu.");
        }
        return new InstrumentSearchResult(found, ids.size(), unresolved, ids.size() - requested.size());
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) return Optional.empty();
        Instrument cached = details.get(instrumentId);
        if (cached != null) return Optional.of(cached);
        return loadInstrument(instrumentId).map(this::remember);
    }

    private List<String> searchIds(String text) {
        String request = json.createObjectNode().put("type", "simpleSearch")
                .put("token", "-").put("text", text).toString();
        JsonNode ids = read(client.snapshot(request), "Die Antwort der Suche von comdirect ist unlesbar.");
        if (!ids.isArray()) throw new IllegalStateException("Die Antwort der Suche von comdirect ist unvollständig.");
        List<String> result = new ArrayList<>();
        for (JsonNode item : ids) {
            String id = item.isTextual() ? item.asText() : item.path("id").asText("");
            if (!id.isBlank() && !result.contains(id)) result.add(id);
        }
        return result;
    }

    private List<Lookup> resolve(List<String> ids) {
        long deadline = System.nanoTime() + patience.toNanos();
        Map<String, CompletableFuture<Lookup>> pending = ask(ids);
        List<Lookup> result = await(pending, deadline);
        List<String> missing = result.stream().filter(lookup -> lookup.instrument == null).map(Lookup::id).toList();
        if (!missing.isEmpty() && System.nanoTime() < deadline) {
            // The broker listed them itself, so an empty or refused answer is only believed the second time.
            pending.putAll(ask(missing));
            result = await(pending, deadline);
        }
        // With nothing to show yet, the slow answers are worth waiting for.
        return result.stream().anyMatch(lookup -> lookup.instrument != null) ? result : await(pending, Long.MAX_VALUE);
    }

    /** Asks for the details of all ids at once, in their order. */
    private Map<String, CompletableFuture<Lookup>> ask(List<String> ids) {
        Semaphore permits = new Semaphore(PARALLEL_DETAIL_REQUESTS);
        Map<String, CompletableFuture<Lookup>> pending = new LinkedHashMap<>();
        // Never interrupted: a late answer is kept for the next search, and an interrupted request can end the connection.
        for (String id : ids) pending.put(id, CompletableFuture.supplyAsync(() -> lookupWithPermit(id, permits), Thread::startVirtualThread));
        return pending;
    }

    private List<Lookup> await(Map<String, CompletableFuture<Lookup>> pending, long deadline) {
        List<Lookup> result = new ArrayList<>();
        pending.forEach((id, lookup) -> result.add(await(id, lookup, deadline)));
        return result;
    }

    private Lookup lookupWithPermit(String id, Semaphore permits) {
        Instrument cached = details.get(id);
        if (cached != null) return new Lookup(id, cached, null);
        permits.acquireUninterruptibly();
        try {
            return new Lookup(id, loadInstrument(id).map(this::remember).orElse(null), null);
        } catch (RuntimeException failure) {
            // Keep other hits when one detail request fails.
            return new Lookup(id, null, failure);
        } finally {
            permits.release();
        }
    }

    private Lookup await(String id, CompletableFuture<Lookup> pending, long deadline) {
        try {
            return deadline == Long.MAX_VALUE ? pending.get()
                    : pending.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException slow) {
            return new Lookup(id, null, new IllegalStateException("keine Antwort nach " + patience.toSeconds() + " Sekunden"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Suche abgebrochen.", interrupted);
        } catch (ExecutionException failed) {
            return new Lookup(id, null, new IllegalStateException("Näheres zu diesem Wertpapier ist gerade nicht zu bekommen.", failed.getCause()));
        }
    }

    /** Why a hit has no details, for the log only. */
    static String reason(RuntimeException failure) {
        if (failure == null) return "leere Antwort";
        String more = failure instanceof TbmxRequestRegistry.Refused refused ? refused.answer()
                : failure.getCause() == null ? null : failure.getCause().getMessage();
        String text = failure.getMessage() + (more == null || more.isBlank() ? "" : " " + more.strip());
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    private Instrument remember(Instrument instrument) {
        if (details.size() >= MAX_CACHED_INSTRUMENTS) details.clear();
        details.put(instrument.id(), instrument);
        return instrument;
    }

    private Optional<Instrument> loadInstrument(String id) {
        String request = json.createObjectNode().put("type", "instrument")
                .put("token", "-").put("id", id).toString();
        JsonNode node = read(client.snapshot(request), "Näheres zu diesem Wertpapier ist unlesbar.");
        // Skip unavailable details without discarding other valid search hits.
        if (node == null || node.isNull() || (node.isObject() && !node.path("id").isTextual())) {
            return Optional.empty();
        }
        if (!node.isObject()) throw new IllegalStateException("Näheres zu diesem Wertpapier ist unvollständig.");
        if (!id.equals(node.path("id").asText())) {
            throw new IllegalStateException("Näheres zu diesem Wertpapier ist unvollständig.", new IllegalStateException("Angaben zu " + node.path("id").asText()));
        }
        List<String> exchanges = new ArrayList<>();
        JsonNode exchangeIds = node.path("exchangeIds");
        if (exchangeIds.isArray()) {
            for (JsonNode exchange : exchangeIds) if (exchange.isTextual()) exchanges.add(exchange.asText());
        }
        // The details have no field for the ISIN; the id of a security is its ISIN.
        return Optional.of(InstrumentMasterData.withIsinFromId(new Instrument(node.path("id").asText(), node.path("name").asText(""),
                String.join(", ", exchanges), "", node.path("isin").asText(""),
                node.path("wkn").asText(""), decimal(node.get("priceFactor")), exchanges,
                node.path("homeSymbol").asText(""), CfiCategory.displayName(node.path("cfi").asText("")))));
    }

    private JsonNode read(String payload, String message) {
        try {
            return json.readTree(payload);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(message);
        }
    }

    private BigDecimal decimal(JsonNode node) {
        return node != null && node.isNumber() ? node.decimalValue() : null;
    }

    private record Lookup(String id, Instrument instrument, RuntimeException failure) {
    }
}
