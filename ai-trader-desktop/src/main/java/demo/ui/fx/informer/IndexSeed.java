package demo.ui.fx.informer;

import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPInputStream;

/**
 * The index data bundled with the application: a real Comdirect collection (catalog and one member
 * snapshot per index, with their original collection times) taken over from the stock project's
 * published data by {@code tools/index-seed/build_index_seed.py}. A fresh installation gets it so the
 * market overview is usable at once; the automatic update replaces it once it is older than its
 * freshness limit. Existing data is never touched.
 */
public final class IndexSeed {
    static final String RESOURCE = "index-seed.json.gz";
    private static final ObjectMapper JSON = new ObjectMapper();

    private IndexSeed() {
    }

    /** Store the bundled data if the store has no catalog yet; returns true when it did. */
    public static boolean installIfEmpty(IndexDataStore store) {
        if (store.loadCatalog().isPresent()) return false;
        Optional<Seed> seed = read();
        if (seed.isEmpty()) return false;
        for (IndexComposition composition : seed.get().compositions()) {
            if (store.compositionHistory(composition.indexIsin()).isEmpty()) store.appendComposition(composition);
        }
        store.saveCatalog(seed.get().catalog());
        return true;
    }

    /** The bundled catalog and member snapshots. */
    public record Seed(IndexCatalog catalog, List<IndexComposition> compositions) { }

    public static Optional<Seed> read() {
        try (InputStream raw = IndexSeed.class.getResourceAsStream(RESOURCE)) {
            if (raw == null) return Optional.empty();
            JsonNode root = JSON.readTree(new GZIPInputStream(raw));
            JsonNode catalogNode = root.path("catalog");
            List<MarketIndex> indexes = new ArrayList<>();
            for (JsonNode index : catalogNode.path("indexes")) {
                List<MarketIndex.IndexFilter> filters = new ArrayList<>();
                for (JsonNode filter : index.path("filters")) {
                    filters.add(new MarketIndex.IndexFilter(filter.path("kind").asText(), filter.path("value").asText(),
                            text(filter, "label")));
                }
                indexes.add(new MarketIndex(index.path("isin").asText(), index.path("name").asText(), index.path("url").asText(),
                        text(index, "region"), index.path("constituentCount").isInt() ? index.path("constituentCount").asInt() : null,
                        text(index, "notationId"), filters));
            }
            IndexCatalog catalog = new IndexCatalog(Instant.parse(catalogNode.path("collectedAt").asText()),
                    catalogNode.path("source").asText("Comdirect"), catalogNode.path("sourceUrl").asText(""), indexes);
            List<IndexComposition> compositions = new ArrayList<>();
            for (JsonNode node : root.path("compositions")) {
                List<IndexMember> members = new ArrayList<>();
                for (JsonNode member : node.path("members")) {
                    String isin = member.path(0).asText();
                    members.add(new IndexMember(isin, member.path(1).asText(null), member.path(2).asText(null),
                            member.path(3).asText(null), null));
                }
                IndexComposition.Status status;
                try {
                    status = IndexComposition.Status.valueOf(node.path("membershipStatus").asText());
                } catch (IllegalArgumentException unknown) {
                    status = IndexComposition.Status.UNAVAILABLE;
                }
                compositions.add(new IndexComposition(node.path("index").asText(), text(node, "indexName"),
                        Instant.parse(node.path("collectedAt").asText()), status,
                        node.path("expectedCount").isInt() ? node.path("expectedCount").asInt() : null, members, "Comdirect",
                        text(node, "error")));
            }
            return Optional.of(new Seed(catalog, compositions));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }
}
