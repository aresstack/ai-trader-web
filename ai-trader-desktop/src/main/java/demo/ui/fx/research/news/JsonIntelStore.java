package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.insider.InsiderStore;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Local files for the additional market information: the last valid news lists with their first
 * observations, and the insider reports per symbol. One JSON file per listing below the given
 * folder; a damaged or missing file is treated as "nothing stored". Only public data is stored.
 */
final class JsonIntelStore {
    private static final int NEWS_LIMIT = 600;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path folder;

    JsonIntelStore(Path folder) {
        this.folder = folder;
    }

    ExternalNewsStore news() {
        return new ExternalNewsStore() {
            @Override public Optional<Listing> read(String key) {
                return load("news", key).map(root -> {
                    List<ExternalNewsItem> items = new ArrayList<>();
                    for (JsonNode node : root.path("items")) {
                        try {
                            items.add(item(node));
                        } catch (RuntimeException damaged) {
                            // A single unreadable entry does not cost the rest of the list.
                        }
                    }
                    return new Listing(Instant.parse(root.path("fetchedAt").asText()), items);
                });
            }

            @Override public void write(String key, Listing listing) {
                ObjectNode root = json.createObjectNode();
                root.put("schema", 1);
                root.put("fetchedAt", listing.fetchedAt().toString());
                ArrayNode items = root.putArray("items");
                listing.items().stream().limit(NEWS_LIMIT).forEach(item -> items.add(node(item)));
                save("news", key, root);
            }
        };
    }

    InsiderStore insider() {
        return new InsiderStore() {
            @Override public Optional<Snapshot> read(String symbol) {
                return load("insider", symbol).map(root -> {
                    List<InsiderTransaction> lines = new ArrayList<>();
                    for (JsonNode node : root.path("lines")) {
                        try {
                            lines.add(line(node));
                        } catch (RuntimeException damaged) {
                            // see above
                        }
                    }
                    return new Snapshot(root.path("provider").asText(""), Instant.parse(root.path("fetchedAt").asText()), lines);
                });
            }

            @Override public void write(String symbol, Snapshot snapshot) {
                ObjectNode root = json.createObjectNode();
                root.put("schema", 1);
                root.put("provider", snapshot.provider());
                root.put("fetchedAt", snapshot.fetchedAt().toString());
                ArrayNode lines = root.putArray("lines");
                snapshot.lines().forEach(line -> lines.add(node(line)));
                save("insider", symbol, root);
            }
        };
    }

    private Optional<JsonNode> load(String kind, String key) {
        Path file = file(kind, key);
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            JsonNode root = json.readTree(file.toFile());
            Instant.parse(root.path("fetchedAt").asText());
            return Optional.of(root);
        } catch (IOException | RuntimeException damaged) {
            return Optional.empty();
        }
    }

    private synchronized void save(String kind, String key, JsonNode root) {
        Path file = file(kind, key);
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            // The list stays usable for this session; only the memory across restarts is lost.
            java.util.logging.Logger.getLogger(JsonIntelStore.class.getName())
                    .warning("Liste konnte nicht gespeichert werden: " + file.getFileName());
        }
    }

    private Path file(String kind, String key) {
        return folder.resolve(kind).resolve(key.replaceAll("[^A-Za-z0-9._-]+", "_") + ".json");
    }

    private ObjectNode node(ExternalNewsItem item) {
        ObjectNode node = json.createObjectNode();
        node.put("provider", item.provider()).put("kind", item.kind().name()).put("title", item.title())
                .put("publisher", item.publisher()).put("language", item.language()).put("url", item.url());
        if (item.publishedAt() != null) node.put("publishedAt", item.publishedAt().toString());
        if (item.publishedDay() != null) node.put("publishedDay", item.publishedDay().toString());
        node.put("firstSeen", item.firstSeen().toString());
        if (!item.summary().isEmpty()) node.put("summary", item.summary());
        ArrayNode links = node.putArray("links");
        for (NewsLink link : item.links()) {
            links.addObject().put("scope", link.scope().name()).put("key", link.key()).put("certain", link.certain());
        }
        return node;
    }

    private static ExternalNewsItem item(JsonNode node) {
        List<NewsLink> links = new ArrayList<>();
        for (JsonNode link : node.path("links")) {
            links.add(new NewsLink(NewsScope.valueOf(link.path("scope").asText()), link.path("key").asText(""),
                    link.path("certain").asBoolean(false)));
        }
        return new ExternalNewsItem(node.path("provider").asText(), NewsKind.valueOf(node.path("kind").asText("NEWS")),
                node.path("title").asText(), node.path("publisher").asText(""), node.path("language").asText(""),
                node.path("url").asText(), instant(node, "publishedAt"), day(node, "publishedDay"),
                Instant.parse(node.path("firstSeen").asText()), links, node.path("summary").asText(""));
    }

    private ObjectNode node(InsiderTransaction line) {
        ObjectNode node = json.createObjectNode();
        node.put("filingId", line.filingId()).put("line", line.line()).put("symbol", line.symbol())
                .put("person", line.person()).put("personId", line.personId()).put("role", line.role())
                .put("type", line.type().name()).put("code", line.code()).put("currency", line.currency())
                .put("publishedAt", line.publishedAt().toString()).put("sourceUrl", line.sourceUrl())
                .put("correction", line.correction()).put("derivative", line.derivative());
        number(node, "shares", line.shares());
        number(node, "price", line.price());
        number(node, "value", line.value());
        number(node, "sharesAfter", line.sharesAfter());
        if (line.transactionDate() != null) node.put("transactionDate", line.transactionDate().toString());
        if (line.correctsFiledOn() != null) node.put("correctsFiledOn", line.correctsFiledOn().toString());
        return node;
    }

    private static InsiderTransaction line(JsonNode node) {
        return new InsiderTransaction(node.path("filingId").asText(), node.path("line").asInt(1), node.path("symbol").asText(""),
                node.path("person").asText(), node.path("personId").asText(""), node.path("role").asText(""),
                InsiderTransactionType.valueOf(node.path("type").asText("UNKNOWN")), node.path("code").asText(""),
                decimal(node, "shares"), decimal(node, "price"), decimal(node, "value"), node.path("currency").asText(""),
                decimal(node, "sharesAfter"), day(node, "transactionDate"), Instant.parse(node.path("publishedAt").asText()),
                node.path("sourceUrl").asText(""), node.path("correction").asBoolean(false), day(node, "correctsFiledOn"),
                node.path("derivative").asBoolean(false));
    }

    private static void number(ObjectNode node, String name, BigDecimal value) {
        if (value != null) node.put(name, value.toPlainString());
    }

    private static BigDecimal decimal(JsonNode node, String name) {
        return node.hasNonNull(name) ? new BigDecimal(node.path(name).asText()) : null;
    }

    private static Instant instant(JsonNode node, String name) {
        return node.hasNonNull(name) ? Instant.parse(node.path(name).asText()) : null;
    }

    private static LocalDate day(JsonNode node, String name) {
        return node.hasNonNull(name) ? LocalDate.parse(node.path(name).asText()) : null;
    }
}
