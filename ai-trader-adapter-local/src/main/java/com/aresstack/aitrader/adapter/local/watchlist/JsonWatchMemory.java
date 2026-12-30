package com.aresstack.aitrader.adapter.local.watchlist;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.watchlist.StarLists;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.watchlist.WishPrices;
import com.aresstack.aitrader.application.watchlist.smart.EntryFinder;
import com.aresstack.aitrader.application.watchlist.smart.RecentlyViewed;
import com.aresstack.aitrader.application.watchlist.smart.SmartLists;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the watchlists remember between two runs of the program, each in a JSON file of its own: the securities looked at last,
 * the lists the user has hidden, the standard list, the prices he waits for, and on which venue the broker offers a security.
 * An entry this version cannot read is left out.
 */
public final class JsonWatchMemory {
    /** A security with the venue its price comes from; the group belongs to the list and is not kept. */
    private record Stored(String name, String isin, String wkn, Listing listing, Instant at) {
        static Stored of(WatchlistEntry entry, Instant at) {
            return new Stored(entry.instrumentName(), entry.isin(), entry.wkn(), entry.listing(), at);
        }

        WatchlistEntry entry() {
            return new WatchlistEntry(name, listing, "", isin, wkn);
        }
    }

    private static final ObjectMapper MAPPER = mapper();

    private JsonWatchMemory() {
    }

    private static ObjectMapper mapper() {
        ObjectMapper mapper = VersionedJsonFile.mapper().copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // Factors as text: a number in JSON would come back as 1.0 for 1.
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        return mapper;
    }

    private static VersionedJsonFile file(Path file) {
        return new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    private static Optional<Stored> read(JsonNode node) {
        return read(node, Stored.class).filter(stored -> stored.name() != null && stored.listing() != null);
    }

    private static <T> Optional<T> read(JsonNode node, Class<T> type) {
        try {
            return Optional.of(MAPPER.treeToValue(node, type));
        } catch (JsonProcessingException unreadable) {
            System.getLogger(JsonWatchMemory.class.getName()).log(System.Logger.Level.DEBUG, "Eintrag nicht gelesen: {0}", unreadable.getOriginalMessage());
            return Optional.empty();
        }
    }

    /** The securities the user looked at last. */
    public static RecentlyViewed.Store recent(Path path) {
        VersionedJsonFile file = file(path);
        return new RecentlyViewed.Store() {
            @Override public List<WatchlistEntry> load() {
                List<WatchlistEntry> entries = new ArrayList<>();
                file.read().ifPresent(root -> root.forEach(node -> read(node).map(Stored::entry).ifPresent(entries::add)));
                return entries;
            }

            @Override public void save(List<WatchlistEntry> entries) {
                ArrayNode root = MAPPER.createArrayNode();
                entries.forEach(entry -> root.add(MAPPER.valueToTree(Stored.of(entry, null))));
                file.write(root);
            }
        };
    }

    /** The lists the user does not want to see. */
    public static SmartLists.Store hidden(Path path) {
        VersionedJsonFile file = file(path);
        return new SmartLists.Store() {
            @Override public Set<String> load() {
                Set<String> hidden = new LinkedHashSet<>();
                file.read().ifPresent(root -> root.path("hidden").forEach(id -> hidden.add(id.asText())));
                return hidden;
            }

            @Override public void save(Set<String> hidden) {
                ObjectNode root = MAPPER.createObjectNode();
                ArrayNode ids = root.putArray("hidden");
                hidden.stream().sorted().forEach(ids::add);
                file.write(root);
            }
        };
    }

    /** The list every star of the program puts a value on. */
    public static StarLists.Store standard(Path path) {
        VersionedJsonFile file = file(path);
        return new StarLists.Store() {
            @Override public Optional<String> load() {
                return file.read().map(root -> root.path("list").asText("")).filter(id -> !id.isBlank());
            }

            @Override public void save(Optional<String> id) {
                ObjectNode root = MAPPER.createObjectNode();
                id.ifPresent(list -> root.put("list", list));
                file.write(root);
            }
        };
    }

    /** The prices the user waits for. */
    public static WishPrices.Store wishes(Path path) {
        VersionedJsonFile file = file(path);
        return new WishPrices.Store() {
            @Override public List<WishPrice> load() {
                List<WishPrice> wishes = new ArrayList<>();
                file.read().ifPresent(root -> root.forEach(node -> read(node, WishPrice.class).ifPresent(wishes::add)));
                return wishes;
            }

            @Override public void save(List<WishPrice> wishes) {
                ArrayNode root = MAPPER.createArrayNode();
                wishes.forEach(wish -> root.add(MAPPER.valueToTree(wish)));
                file.write(root);
            }
        };
    }

    /** Where the broker trades a security, by its key; it can be asked again at any time. */
    public static EntryFinder.Store found(Path path) {
        VersionedJsonFile file = file(path);
        return new EntryFinder.Store() {
            @Override public Map<String, EntryFinder.Found> load() {
                Map<String, EntryFinder.Found> found = new LinkedHashMap<>();
                for (Map.Entry<String, JsonNode> each : file.read().map(JsonNode::properties).orElse(Set.of())) {
                    read(each.getValue()).filter(stored -> stored.at() != null)
                            .ifPresent(stored -> found.put(each.getKey(), new EntryFinder.Found(stored.entry(), stored.at())));
                }
                return found;
            }

            @Override public void save(Map<String, EntryFinder.Found> found) {
                ObjectNode root = MAPPER.createObjectNode();
                found.forEach((key, answer) -> root.set(key, MAPPER.valueToTree(Stored.of(answer.entry(), answer.at()))));
                file.write(root);
            }
        };
    }
}
