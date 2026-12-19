package demo.ui.fx.informer;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Default criteria per finder and product type, e.g. "Emittent = Morgan Stanley, Restlaufzeit
 * ab 3 Monate" for warrants. Saved from a search tab ("Aktuelle Kriterien als Standard
 * speichern"), applied to every new tab, listed and resettable in the settings. Persisted as
 * {@code finder-defaults.json}; one instance for all panels like the other settings holders.
 */
public final class FinderDefaults {
    private static final FinderDefaults INSTANCE = new FinderDefaults();

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final List<Consumer<FinderDefaults>> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, Map<String, String>> values = Map.of();
    private volatile Path file;

    private FinderDefaults() {
    }

    public static FinderDefaults get() {
        return INSTANCE;
    }

    public synchronized void install(Path target) {
        file = target;
        values = load(target);
    }

    public Subscription onChange(Consumer<FinderDefaults> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** The stored criteria for a finder and product type, parameter name to value; empty without defaults. */
    public Map<String, String> defaults(FinderKind kind, String productType) {
        return values.getOrDefault(key(kind, productType), Map.of());
    }

    /** Every stored set keyed by "KIND/productType", for the settings view. */
    public Map<String, Map<String, String>> all() {
        return values;
    }

    public synchronized void save(FinderKind kind, String productType, Map<String, String> criteria) {
        Map<String, Map<String, String>> next = new TreeMap<>(values);
        Map<String, String> cleaned = new LinkedHashMap<>();
        if (criteria != null) criteria.forEach((name, value) -> {
            if (name != null && value != null && !value.isBlank()) cleaned.put(name, value.strip());
        });
        if (cleaned.isEmpty()) next.remove(key(kind, productType));
        else next.put(key(kind, productType), Collections.unmodifiableMap(cleaned));
        values = Collections.unmodifiableMap(next);
        persist();
    }

    public synchronized void clear(FinderKind kind, String productType) {
        save(kind, productType, Map.of());
    }

    public synchronized void clearAll() {
        values = Map.of();
        persist();
    }

    public static String key(FinderKind kind, String productType) {
        return kind.name() + "/" + (productType == null ? "" : productType);
    }

    /** "Optionsscheine" or "Zertifikate · HEBEL" for a stored key. */
    public static String describe(String key) {
        int slash = key.indexOf('/');
        String kindName = slash < 0 ? key : key.substring(0, slash);
        String type = slash < 0 ? "" : key.substring(slash + 1);
        String label;
        try {
            label = FinderKind.valueOf(kindName).label();
        } catch (IllegalArgumentException unknown) {
            label = kindName;
        }
        return type.isEmpty() ? label : label + " · " + type;
    }

    private void persist() {
        if (file != null) save(file, values);
        for (Consumer<FinderDefaults> listener : listeners) listener.accept(this);
    }

    static Map<String, Map<String, String>> load(Path target) {
        if (target == null || !Files.exists(target)) return Map.of();
        try {
            JsonNode node = new ObjectMapper().readTree(Files.readString(target));
            Map<String, Map<String, String>> result = new TreeMap<>();
            node.path("defaults").fields().forEachRemaining(entry -> {
                Map<String, String> criteria = new LinkedHashMap<>();
                entry.getValue().fields().forEachRemaining(field -> criteria.put(field.getKey(), field.getValue().asText()));
                if (!criteria.isEmpty()) result.put(entry.getKey(), Collections.unmodifiableMap(criteria));
            });
            return Collections.unmodifiableMap(result);
        } catch (IOException | RuntimeException failure) {
            return Map.of();
        }
    }

    private void save(Path target, Map<String, Map<String, String>> value) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1);
        ObjectNode defaults = node.putObject("defaults");
        value.forEach((key, criteria) -> {
            ObjectNode entry = defaults.putObject(key);
            criteria.forEach(entry::put);
        });
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, target);
        } catch (IOException failure) {
            // The defaults still apply for this run.
        }
    }
}
