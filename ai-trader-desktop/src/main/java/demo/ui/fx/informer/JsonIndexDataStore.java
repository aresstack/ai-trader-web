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
import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * JSON files under the data directory: {@code informer/index-catalog.json} and one immutable
 * snapshot file per collection under {@code informer/index-memberships/<ISIN>/}. Nothing is
 * overwritten except the catalog; every snapshot carries its collection time, source and status.
 *
 * <p>The lists are read every week and rarely change. Of several equal snapshots in a row only the first and the last
 * are kept, so the files tell every change and how long each state lasted without growing without end. Only this
 * object writes the files, so what it has read once it keeps while there is memory for it.
 */
public final class JsonIndexDataStore implements IndexDataStore {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private record Stored(Path file, IndexComposition composition) {
    }

    private final Path root;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    /** Snapshots by index ISIN, the newest first. */
    private final Map<String, SoftReference<List<Stored>>> read = new HashMap<>();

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
        return stored(indexIsin).stream().map(Stored::composition).findFirst();
    }

    @Override public synchronized List<IndexComposition> compositionHistory(String indexIsin) {
        return stored(indexIsin).stream().map(Stored::composition).toList();
    }

    private Path directory(String indexIsin) {
        return root.resolve("index-memberships").resolve(indexIsin.toUpperCase(Locale.ROOT));
    }

    private List<Stored> stored(String indexIsin) {
        String key = indexIsin.toUpperCase(Locale.ROOT);
        SoftReference<List<Stored>> reference = read.get(key);
        List<Stored> known = reference == null ? null : reference.get();
        if (known != null) return known;
        List<Stored> history = readAll(directory(indexIsin));
        read.put(key, new SoftReference<>(history));
        return history;
    }

    private List<Stored> readAll(Path directory) {
        if (!Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            List<Stored> history = new ArrayList<>();
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
                readComposition(file).ifPresent(composition -> history.add(new Stored(file, composition)));
            }
            history.sort(Comparator.comparing((Stored stored) -> stored.composition().collectedAt()).reversed());
            return List.copyOf(history);
        } catch (IOException failure) {
            return List.of();
        }
    }

    /** Whether two snapshots say the same, whenever they were taken. */
    private static boolean same(IndexComposition one, IndexComposition other) {
        return one.status() == other.status() && Objects.equals(one.expectedCount(), other.expectedCount())
                && one.members().size() == other.members().size() && isins(one).equals(isins(other));
    }

    private static Set<String> isins(IndexComposition composition) {
        return composition.members().stream().map(member -> member.isin().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    @Override public synchronized void appendComposition(IndexComposition composition) {
        List<Stored> known = stored(composition.indexIsin());
        read.remove(composition.indexIsin().toUpperCase(Locale.ROOT));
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
        Path directory = directory(composition.indexIsin());
        Path file = directory.resolve(STAMP.format(composition.collectedAt()) + ".json");
        int suffix = 1;
        while (Files.exists(file)) file = directory.resolve(STAMP.format(composition.collectedAt()) + "-" + suffix++ + ".json");
        write(file, node);
        boolean third = known.size() > 1 && composition.collectedAt().isAfter(known.getFirst().composition().collectedAt())
                && same(composition, known.get(0).composition()) && same(composition, known.get(1).composition());
        if (third) {
            try {
                Files.deleteIfExists(known.getFirst().file());
            } catch (IOException stays) {
                // One file more than needed says nothing wrong.
            }
        }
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
