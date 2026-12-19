package demo.ui.fx.informer;

import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * JSON files under the data directory: {@code informer/index-catalog.json} and one immutable
 * snapshot file per collection under {@code informer/index-memberships/<ISIN>/}. Nothing is
 * overwritten except the catalog; every snapshot carries its collection time, source and status.
 */
public final class JsonIndexDataStore implements IndexDataStore {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private final Path root;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonIndexDataStore(Path root) {
        this.root = root;
    }

    @Override public synchronized Optional<IndexCatalog> loadCatalog() {
        Path file = root.resolve("index-catalog.json");
        if (!Files.exists(file)) return Optional.empty();
        try {
            JsonNode node = json.readTree(Files.readString(file));
            List<MarketIndex> indexes = new ArrayList<>();
            for (JsonNode index : node.path("indexes")) {
                List<MarketIndex.IndexFilter> filters = new ArrayList<>();
                for (JsonNode filter : index.path("filters")) {
                    filters.add(new MarketIndex.IndexFilter(filter.path("kind").asText(), filter.path("value").asText(),
                            filter.path("label").asText(null)));
                }
                indexes.add(new MarketIndex(index.path("isin").asText(), index.path("name").asText(), index.path("url").asText(),
                        text(index, "region"), index.path("constituentCount").isInt() ? index.path("constituentCount").asInt() : null,
                        text(index, "notationId"), filters));
            }
            return Optional.of(new IndexCatalog(Instant.parse(node.path("collectedAt").asText()), node.path("source").asText(),
                    node.path("sourceUrl").asText(), indexes));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    @Override public synchronized void saveCatalog(IndexCatalog catalog) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1).put("collectedAt", catalog.collectedAt().toString())
                .put("source", catalog.source()).put("sourceUrl", catalog.sourceUrl());
        ArrayNode indexes = node.putArray("indexes");
        for (MarketIndex index : catalog.indexes()) {
            ObjectNode written = indexes.addObject().put("isin", index.isin()).put("name", index.name()).put("url", index.url());
            if (index.region() != null) written.put("region", index.region());
            if (index.constituentCount() != null) written.put("constituentCount", index.constituentCount());
            if (index.notationId() != null) written.put("notationId", index.notationId());
            ArrayNode filters = written.putArray("filters");
            for (MarketIndex.IndexFilter filter : index.filters()) {
                filters.addObject().put("kind", filter.kind()).put("value", filter.value()).put("label", filter.label());
            }
        }
        write(root.resolve("index-catalog.json"), node);
    }

    @Override public synchronized Optional<IndexComposition> latestComposition(String indexIsin) {
        return compositionHistory(indexIsin).stream().findFirst();
    }

    @Override public synchronized List<IndexComposition> compositionHistory(String indexIsin) {
        Path directory = root.resolve("index-memberships").resolve(indexIsin.toUpperCase());
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            List<IndexComposition> history = new ArrayList<>();
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
                readComposition(file).ifPresent(history::add);
            }
            history.sort(Comparator.comparing(IndexComposition::collectedAt).reversed());
            return history;
        } catch (IOException failure) {
            return List.of();
        }
    }

    @Override public synchronized void appendComposition(IndexComposition composition) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1).put("index", composition.indexIsin()).put("indexName", composition.indexName())
                .put("collectedAt", composition.collectedAt().toString()).put("source", composition.source())
                .put("membershipStatus", composition.status().name()).put("memberCount", composition.members().size());
        if (composition.expectedCount() != null) node.put("expectedCount", composition.expectedCount());
        if (composition.error() != null) node.put("error", composition.error());
        ArrayNode members = node.putArray("members");
        for (IndexMember member : composition.members()) {
            ObjectNode written = members.addObject().put("isin", member.isin()).put("name", member.name());
            if (member.notationId() != null) written.put("notationId", member.notationId());
            if (member.notationIndexId() != null) written.put("notationIndexId", member.notationIndexId());
            if (!member.sourceUrl().isEmpty()) written.put("sourceUrl", member.sourceUrl());
        }
        Path directory = root.resolve("index-memberships").resolve(composition.indexIsin().toUpperCase());
        Path file = directory.resolve(STAMP.format(composition.collectedAt()) + ".json");
        int suffix = 1;
        while (Files.exists(file)) file = directory.resolve(STAMP.format(composition.collectedAt()) + "-" + suffix++ + ".json");
        write(file, node);
    }

    private Optional<IndexComposition> readComposition(Path file) {
        try {
            JsonNode node = json.readTree(Files.readString(file));
            List<IndexMember> members = new ArrayList<>();
            for (JsonNode member : node.path("members")) {
                members.add(new IndexMember(member.path("isin").asText(), text(member, "name"), text(member, "notationId"),
                        text(member, "notationIndexId"), text(member, "sourceUrl")));
            }
            IndexComposition.Status status;
            try {
                status = IndexComposition.Status.valueOf(node.path("membershipStatus").asText());
            } catch (IllegalArgumentException unknown) {
                status = IndexComposition.Status.UNAVAILABLE;
            }
            return Optional.of(new IndexComposition(node.path("index").asText(), text(node, "indexName"),
                    Instant.parse(node.path("collectedAt").asText()), status,
                    node.path("expectedCount").isInt() ? node.path("expectedCount").asInt() : null, members,
                    node.path("source").asText(""), text(node, "error")));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private void write(Path file, ObjectNode node) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Indexdaten konnten nicht gespeichert werden.", failure);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }
}
