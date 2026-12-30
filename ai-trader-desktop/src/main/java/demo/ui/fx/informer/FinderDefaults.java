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
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The criteria "Alle Kriterien" begins with, per finder and product type, e.g. "Call · 3 Monate bis 1 Jahr" for
 * warrants. Kept from the menu of the window ("Kriterien als Standard merken"), listed and forgotten in the settings.
 * Persisted as {@code finder-defaults.json}; one instance for all panels like the other settings holders.
 */
public final class FinderDefaults {
    private static final FinderDefaults INSTANCE = new FinderDefaults();

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final List<Consumer<FinderDefaults>> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, Map<String, String>> values = Map.of();
    /** The same in the words of the form, which only the window knows. */
    private volatile Map<String, String> words = Map.of();
    private volatile Path file;

    private FinderDefaults() {
    }

    public static FinderDefaults get() {
        return INSTANCE;
    }

    public synchronized void install(Path target) {
        file = target;
        values = load(target);
        words = loadWords(target);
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

    /** One line for the settings: "Zertifikate: Hebel (Knock-Out) · Bull · 3 Monate bis 1 Jahr". */
    public String line(String key) {
        String said = words.getOrDefault(key, "");
        if (!said.isEmpty()) return kindLabel(key) + ": " + said;
        int count = values.getOrDefault(key, Map.of()).size();
        return describe(key) + ": " + (count == 1 ? "1 Kriterium" : count + " Kriterien");
    }

    /** @param said the criteria in the words of the form, without the name of the finder */
    public synchronized void save(FinderKind kind, String productType, Map<String, String> criteria, String said) {
        Map<String, Map<String, String>> next = new TreeMap<>(values);
        Map<String, String> phrases = new TreeMap<>(words);
        Map<String, String> cleaned = new LinkedHashMap<>();
        if (criteria != null) criteria.forEach((name, value) -> {
            if (name != null && value != null && !value.isBlank()) cleaned.put(name, value.strip());
        });
        String key = key(kind, productType);
        if (cleaned.isEmpty()) next.remove(key);
        else next.put(key, Collections.unmodifiableMap(cleaned));
        if (cleaned.isEmpty() || said == null || said.isBlank()) phrases.remove(key);
        else phrases.put(key, said.strip());
        values = Collections.unmodifiableMap(next);
        words = Collections.unmodifiableMap(phrases);
        persist();
    }

    public synchronized void clear(FinderKind kind, String productType) {
        save(kind, productType, Map.of(), "");
    }

    public synchronized void clearAll() {
        values = Map.of();
        words = Map.of();
        persist();
    }

    public static String key(FinderKind kind, String productType) {
        return kind.name() + "/" + (productType == null ? "" : productType);
    }

    /** "Optionsscheine" or "Zertifikate · Hebel" for a stored key. */
    public static String describe(String key) {
        String type = key.substring(key.indexOf('/') + 1);
        return type.isEmpty() || type.equals(key) ? kindLabel(key) : kindLabel(key) + " · " + type.charAt(0) + type.substring(1).toLowerCase(Locale.GERMAN);
    }

    private static String kindLabel(String key) {
        int slash = key.indexOf('/');
        String kind = slash < 0 ? key : key.substring(0, slash);
        try {
            return FinderKind.valueOf(kind).label();
        } catch (IllegalArgumentException unknown) {
            return kind;
        }
    }

    private void persist() {
        if (file != null) save(file, values, words);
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

    private static Map<String, String> loadWords(Path target) {
        if (target == null || !Files.exists(target)) return Map.of();
        try {
            Map<String, String> result = new TreeMap<>();
            new ObjectMapper().readTree(Files.readString(target)).path("words").fields()
                    .forEachRemaining(entry -> result.put(entry.getKey(), entry.getValue().asText()));
            return Collections.unmodifiableMap(result);
        } catch (IOException | RuntimeException failure) {
            return Map.of();
        }
    }

    private void save(Path target, Map<String, Map<String, String>> value, Map<String, String> said) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1);
        ObjectNode defaults = node.putObject("defaults");
        value.forEach((key, criteria) -> {
            ObjectNode entry = defaults.putObject(key);
            criteria.forEach(entry::put);
        });
        ObjectNode phrases = node.putObject("words");
        said.forEach(phrases::put);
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
