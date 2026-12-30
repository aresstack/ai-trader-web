package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Value;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Comdirect Informer collector: the stock project's Python extraction and validation rules run
 * in embedded GraalPy, the browser is Playwright, and the results arrive here as JSON that is
 * mapped onto the core's index records. Public data only; no broker session is involved.
 */
public final class InformerCollector implements IndexCatalogPort, IndexMembersPort, AutoCloseable {
    public static final String SOURCE = "Comdirect";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path pythonHome;
    private final Supplier<BrowserBridge> browsers;
    /** Held while a script runs. */
    private final ReentrantLock running = new ReentrantLock();
    private volatile boolean closed;
    private PythonRuntime python;
    private Value bridge;

    /**
     * @param pythonHome directory the Python sources are unpacked to
     * @param browsers   supplies a fresh browser per collection; it is closed afterwards
     */
    public InformerCollector(Path pythonHome, Supplier<BrowserBridge> browsers) {
        this.pythonHome = pythonHome;
        this.browsers = browsers;
    }

    private Value bridge() {
        if (bridge == null) {
            try {
                python = PythonRuntime.start(pythonHome);
            } catch (IOException failure) {
                throw new IllegalStateException("Python-Laufzeit konnte nicht vorbereitet werden.", failure);
            }
            bridge = python.module("informer_bridge");
        }
        return bridge;
    }

    /** Progress object handed to Python; the public method is what the script calls. */
    public static final class ProgressAdapter {
        private final Progress progress;

        ProgressAdapter(Progress progress) {
            this.progress = progress;
        }

        @HostAccess.Export
        public void report(int step, int total, String label, int collected) {
            progress.report(step, total, label, collected);
        }
    }

    @Override public IndexCatalog collectCatalog(Progress progress) {
        try (BrowserBridge browser = browsers.get()) {
            String json = call("collect_catalog", browser, "https://www.comdirect.de/inf/maerkte/indizes.html",
                    new ProgressAdapter(progress == null ? Progress.NONE : progress)).asString();
            JsonNode root = JSON.readTree(json);
            List<MarketIndex> indexes = new ArrayList<>();
            for (JsonNode node : root.path("indexes")) {
                List<MarketIndex.IndexFilter> filters = new ArrayList<>();
                for (JsonNode filter : node.path("matchedFilters")) {
                    filters.add(new MarketIndex.IndexFilter(filter.path("kind").asText(), filter.path("value").asText(),
                            filter.path("label").asText(null)));
                }
                indexes.add(new MarketIndex(node.path("isin").asText(), node.path("name").asText(), node.path("url").asText(),
                        text(node, "region"), node.path("constituentCount").isInt() ? node.path("constituentCount").asInt() : null,
                        text(node, "notationId"), filters));
            }
            return new IndexCatalog(Instant.now(), SOURCE, root.path("sourceUrl").asText(), indexes);
        } catch (IOException failure) {
            throw new IllegalStateException("Indexkatalog konnte nicht gelesen werden.", failure);
        }
    }

    @Override public IndexComposition collectMembers(MarketIndex index) {
        try (BrowserBridge browser = browsers.get()) {
            ObjectNode request = JSON.createObjectNode().put("name", index.name()).put("url", index.url());
            if (index.constituentCount() != null) request.put("constituentCount", index.constituentCount());
            String json = call("collect_members", browser, request.toString()).asString();
            return composition(JSON.readTree(json), index);
        } catch (IOException failure) {
            throw new IllegalStateException("Indexmitglieder konnten nicht gelesen werden.", failure);
        }
    }

    @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
        try {
            String json = call("compare_compositions", snapshot(from).toString(), snapshot(to).toString()).asString();
            JsonNode report = JSON.readTree(json);
            List<IndexMember> added = new ArrayList<>();
            for (JsonNode node : report.path("addedMembers")) {
                added.add(to.member(node.path("instrumentId").asText()).orElse(
                        new IndexMember(node.path("instrumentId").asText(), text(node, "name"), null, null, null)));
            }
            List<IndexMember> removed = new ArrayList<>();
            for (JsonNode node : report.path("removedMembers")) {
                removed.add(from.member(node.path("instrumentId").asText()).orElse(
                        new IndexMember(node.path("instrumentId").asText(), text(node, "name"), null, null, null)));
            }
            return new IndexComposition.Change(from.indexIsin(), from.collectedAt(), to.collectedAt(), added, removed,
                    report.path("unchangedMembershipCount").asInt());
        } catch (IOException failure) {
            throw new IllegalStateException("Vergleich konnte nicht gelesen werden.", failure);
        }
    }

    private Value call(String function, Object... arguments) {
        running.lock();
        try {
            if (closed) throw new IllegalStateException("Das Programm wird beendet.");
            return bridge().getMember(function).execute(arguments);
        } catch (PolyglotException failure) {
            throw new IllegalStateException(failure.getMessage() == null ? "Python-Fehler" : failure.getMessage().strip(), failure);
        } finally {
            running.unlock();
            if (closed) close();
        }
    }

    static IndexComposition composition(JsonNode node, MarketIndex index) {
        List<IndexMember> members = new ArrayList<>();
        for (JsonNode member : node.path("members")) {
            members.add(new IndexMember(member.path("isin").asText(), text(member, "name"), text(member, "notationId"),
                    text(member, "notationIndexId"), text(member, "sourceUrl")));
        }
        IndexComposition.Status status;
        try {
            status = IndexComposition.Status.valueOf(node.path("membershipStatus").asText("UNAVAILABLE"));
        } catch (IllegalArgumentException unknown) {
            status = IndexComposition.Status.UNAVAILABLE;
        }
        Instant collectedAt = node.path("collectedAt").isTextual() ? Instant.parse(node.path("collectedAt").asText()) : Instant.now();
        return new IndexComposition(index.isin(), index.name(), collectedAt, status,
                node.path("expectedCount").isInt() ? node.path("expectedCount").asInt() : index.constituentCount(),
                members, SOURCE, text(node, "error"));
    }

    /** The comparison script expects the public snapshot shape of the original collector. */
    static ObjectNode snapshot(IndexComposition composition) {
        ObjectNode node = JSON.createObjectNode();
        node.put("index", composition.indexIsin()).put("indexName", composition.indexName())
                .put("collectedAt", composition.collectedAt().toString())
                .put("membershipStatus", composition.status().name());
        if (composition.expectedCount() != null) node.put("expectedCount", composition.expectedCount());
        ArrayNode members = node.putArray("members");
        for (IndexMember member : composition.members()) {
            members.addObject().put("isin", member.isin()).put("name", member.name());
        }
        return node;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }

    /** Does not wait for a script that still reads web pages, which can take minutes; it lets go of Python itself when it is done. */
    @Override public void close() {
        closed = true;
        if (!running.tryLock()) return;
        try {
            if (python != null) python.close();
            python = null;
            bridge = null;
        } finally {
            running.unlock();
        }
    }
}
