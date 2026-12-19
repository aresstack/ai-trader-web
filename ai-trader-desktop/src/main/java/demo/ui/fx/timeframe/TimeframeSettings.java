package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import com.aresstack.aitrader.application.port.Subscription;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The current timeframe preferences for every multi-timeframe panel, persisted as
 * {@code timeframes.json} in the data directory. One instance like the theme manager: a change
 * in the settings dialog reaches every open panel at once. Without an installed file (tests)
 * the defaults apply and nothing is written.
 */
public final class TimeframeSettings {
    private static final TimeframeSettings INSTANCE = new TimeframeSettings();

    private final List<Consumer<TimeframePreferences>> listeners = new CopyOnWriteArrayList<>();
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private volatile TimeframePreferences preferences = TimeframePreferences.defaults();
    private volatile Path file;

    private TimeframeSettings() {
    }

    public static TimeframeSettings get() {
        return INSTANCE;
    }

    /** Read the stored preferences and remember where to write changes. */
    public synchronized void install(Path target) {
        file = target;
        preferences = load(target);
    }

    public TimeframePreferences preferences() {
        return preferences;
    }

    public Subscription onChange(Consumer<TimeframePreferences> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Apply and persist; listeners are told even when nothing changed, so a dialog's OK always refreshes. */
    public synchronized void update(TimeframePreferences next) {
        preferences = next == null ? TimeframePreferences.defaults() : next;
        if (file != null) save(file, preferences);
        for (Consumer<TimeframePreferences> listener : listeners) listener.accept(preferences);
    }

    static TimeframePreferences load(Path target) {
        if (target == null || !Files.exists(target)) return TimeframePreferences.defaults();
        try {
            JsonNode node = new ObjectMapper().readTree(Files.readString(target));
            Set<Timeframe> enabled = EnumSet.noneOf(Timeframe.class);
            if (node.path("enabled").isArray()) {
                for (JsonNode entry : node.path("enabled")) timeframe(entry.asText()).ifPresent(enabled::add);
            } else {
                enabled = EnumSet.allOf(Timeframe.class);
            }
            Map<Timeframe, String> colours = new EnumMap<>(Timeframe.class);
            node.path("colours").fields().forEachRemaining(entry ->
                    timeframe(entry.getKey()).ifPresent(timeframe -> colours.put(timeframe, entry.getValue().asText())));
            Set<com.aresstack.aitrader.analysis.reference.AnalysisLayer> layers;
            if (node.path("layers").isArray()) {
                layers = EnumSet.noneOf(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class);
                for (JsonNode entry : node.path("layers")) {
                    try {
                        layers.add(com.aresstack.aitrader.analysis.reference.AnalysisLayer.valueOf(entry.asText()));
                    } catch (IllegalArgumentException unknown) {
                        // A layer that no longer exists is dropped.
                    }
                }
            } else {
                layers = com.aresstack.aitrader.analysis.reference.AnalysisLayer.defaults();
            }
            // A file that disables everything is treated as damaged; the defaults are better than an empty chart.
            return enabled.isEmpty() ? TimeframePreferences.defaults() : new TimeframePreferences(enabled, colours, layers);
        } catch (IOException | RuntimeException failure) {
            return TimeframePreferences.defaults();
        }
    }

    private static java.util.Optional<Timeframe> timeframe(String name) {
        try {
            return java.util.Optional.of(Timeframe.valueOf(name));
        } catch (IllegalArgumentException unknown) {
            // A timeframe that no longer exists is simply dropped.
            return java.util.Optional.empty();
        }
    }

    private void save(Path target, TimeframePreferences value) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1);
        ArrayNode enabled = node.putArray("enabled");
        for (Timeframe timeframe : Timeframe.values()) {
            if (value.enabled(timeframe)) enabled.add(timeframe.name());
        }
        ObjectNode colours = node.putObject("colours");
        value.colours().forEach((timeframe, colour) -> colours.put(timeframe.name(), colour));
        ArrayNode layers = node.putArray("layers");
        for (com.aresstack.aitrader.analysis.reference.AnalysisLayer layer : com.aresstack.aitrader.analysis.reference.AnalysisLayer.values()) {
            if (value.layer(layer)) layers.add(layer.name());
        }
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, target);
        } catch (IOException failure) {
            // The preference still applies for this run; the next successful save persists it.
        }
    }
}
