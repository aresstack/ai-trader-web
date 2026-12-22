package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.feeds.FeedCatalog;
import com.aresstack.aitrader.adapter.feeds.FeedSource;
import demo.ui.fx.workspace.AtomicFiles;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which feeds are read: the user's choice among the bundled ones plus feeds entered by address,
 * stored in {@code feeds.json}. Without a file the bundled defaults apply, so news arrive without
 * any setup.
 */
public final class FeedSettings {
    /** A feed the user entered: {@code label} may be empty. */
    public record Own(String label, String address) {
    }

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path file;
    private final List<FeedSource> bundled;
    private final Map<String, Boolean> chosen = new LinkedHashMap<>();
    private final List<Own> own = new ArrayList<>();

    FeedSettings(Path file) {
        this(file, FeedCatalog.bundled());
    }

    FeedSettings(Path file, List<FeedSource> bundled) {
        this.file = file;
        this.bundled = List.copyOf(bundled);
        if (file == null || !Files.isRegularFile(file)) return;
        try {
            JsonNode root = json.readTree(file.toFile());
            root.path("feeds").fields().forEachRemaining(entry -> chosen.put(entry.getKey(), entry.getValue().asBoolean()));
            for (JsonNode node : root.path("own")) {
                Own entry = new Own(node.path("label").asText(""), node.path("address").asText(""));
                try {
                    FeedSource.own(entry.label(), entry.address());
                    own.add(entry);
                } catch (IllegalArgumentException invalid) {
                    // An address that is no longer acceptable is dropped instead of being read.
                }
            }
        } catch (IOException | RuntimeException damaged) {
            // Start with the defaults; the next change writes a fresh file.
        }
    }

    public List<FeedSource> bundled() {
        return bundled;
    }

    public synchronized boolean enabled(FeedSource source) {
        return chosen.getOrDefault(source.id(), source.onByDefault());
    }

    public synchronized List<Own> own() {
        return List.copyOf(own);
    }

    /** The feeds to read now. */
    public synchronized List<FeedSource> active() {
        List<FeedSource> result = new ArrayList<>();
        for (FeedSource source : bundled) if (enabled(source)) result.add(source);
        for (Own entry : own) result.add(FeedSource.own(entry.label(), entry.address()));
        return result;
    }

    /**
     * @param enabled choice per bundled feed id
     * @param feeds   the user's own feeds; an invalid address is refused and nothing is changed
     */
    public synchronized void save(Map<String, Boolean> enabled, List<Own> feeds) {
        for (Own entry : feeds) FeedSource.own(entry.label(), entry.address());
        chosen.clear();
        chosen.putAll(enabled);
        own.clear();
        own.addAll(feeds);
        if (file == null) return;
        try {
            ObjectNode root = json.createObjectNode();
            root.put("schema", 1);
            ObjectNode values = root.putObject("feeds");
            chosen.forEach(values::put);
            ArrayNode list = root.putArray("own");
            for (Own entry : own) list.addObject().put("label", entry.label()).put("address", entry.address());
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            java.util.logging.Logger.getLogger(FeedSettings.class.getName()).warning("Feed-Auswahl konnte nicht gespeichert werden.");
        }
    }

    /** One feed per line: an address, optionally preceded by a name and {@code |}. */
    public static List<Own> parse(String text) {
        List<Own> result = new ArrayList<>();
        for (String line : (text == null ? "" : text).split("\\R")) {
            String value = line.strip();
            if (value.isEmpty()) continue;
            int bar = value.lastIndexOf('|');
            Own entry = bar < 0 ? new Own("", value) : new Own(value.substring(0, bar).strip(), value.substring(bar + 1).strip());
            FeedSource.own(entry.label(), entry.address());
            result.add(entry);
        }
        return result;
    }

    public static String format(List<Own> feeds) {
        StringBuilder text = new StringBuilder();
        for (Own entry : feeds) {
            if (text.length() > 0) text.append('\n');
            text.append(entry.label().isBlank() ? "" : entry.label() + " | ").append(entry.address());
        }
        return text.toString();
    }
}
