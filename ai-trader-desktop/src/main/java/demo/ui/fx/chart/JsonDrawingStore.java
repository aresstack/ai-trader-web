package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStore;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Versioned JSON file with the drawings of every chart, keyed by instrument and venue.
 *
 * <p>Anchors are stored as ISO instants and prices. A drawing that cannot be read is skipped
 * rather than losing the whole file; drawings of tools this build does not know are kept.
 */
public final class JsonDrawingStore implements DrawingStore {
    private static final Logger LOG = Logger.getLogger(JsonDrawingStore.class.getName());
    private static final int SCHEMA_VERSION = 1;

    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private Map<String, List<Drawing>> cache;

    public JsonDrawingStore(Path file) {
        this.file = file;
    }

    @Override public synchronized List<Drawing> load(DrawingScope scope) {
        return List.copyOf(all().getOrDefault(scope.key(), List.of()));
    }

    @Override public synchronized void save(DrawingScope scope, List<Drawing> drawings) {
        Map<String, List<Drawing>> all = all();
        if (drawings.isEmpty()) all.remove(scope.key());
        else all.put(scope.key(), List.copyOf(drawings));
        write(all);
    }

    private Map<String, List<Drawing>> all() {
        if (cache == null) cache = read();
        return cache;
    }

    private Map<String, List<Drawing>> read() {
        Map<String, List<Drawing>> result = new LinkedHashMap<>();
        if (!Files.exists(file)) return result;
        try {
            JsonNode root = json.readTree(Files.readString(file));
            root.path("charts").fields().forEachRemaining(chart -> {
                List<Drawing> drawings = new ArrayList<>();
                for (JsonNode node : chart.getValue()) {
                    try {
                        drawings.add(drawing(node));
                    } catch (RuntimeException invalid) {
                        LOG.log(Level.WARNING, "Zeichnung übersprungen: " + invalid.getMessage());
                    }
                }
                if (!drawings.isEmpty()) result.put(chart.getKey(), drawings);
            });
            return result;
        } catch (IOException failure) {
            throw new IllegalStateException("Zeichnungen konnten nicht geladen werden.", failure);
        }
    }

    private static Drawing drawing(JsonNode node) {
        List<ChartPoint> anchors = new ArrayList<>();
        for (JsonNode anchor : node.path("anchors")) {
            anchors.add(new ChartPoint(Instant.parse(anchor.path("time").asText()), anchor.path("price").asDouble(Double.NaN)));
        }
        JsonNode style = node.path("style");
        LineDash dash;
        try {
            dash = LineDash.valueOf(style.path("dash").asText("SOLID"));
        } catch (IllegalArgumentException unknown) {
            dash = LineDash.SOLID;
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        node.path("attributes").fields().forEachRemaining(entry -> attributes.put(entry.getKey(), entry.getValue().asText()));
        return new Drawing(node.path("id").asText(), node.path("tool").asText(), anchors,
                new DrawingStyle(style.path("colour").asText(""), style.path("width").asDouble(DrawingStyle.DEFAULT.width()), dash),
                attributes);
    }

    private void write(Map<String, List<Drawing>> all) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        ObjectNode charts = root.putObject("charts");
        all.forEach((key, drawings) -> {
            ArrayNode list = charts.putArray(key);
            for (Drawing drawing : drawings) {
                ObjectNode node = list.addObject().put("id", drawing.id()).put("tool", drawing.tool());
                ArrayNode anchors = node.putArray("anchors");
                for (ChartPoint anchor : drawing.anchors()) {
                    anchors.addObject().put("time", anchor.time().toString()).put("price", anchor.price());
                }
                node.putObject("style").put("colour", drawing.style().colour()).put("width", drawing.style().width())
                        .put("dash", drawing.style().dash().name());
                if (!drawing.attributes().isEmpty()) {
                    ObjectNode attributes = node.putObject("attributes");
                    drawing.attributes().forEach(attributes::put);
                }
            }
        });
        Path parent = file.toAbsolutePath().getParent();
        Path temporary = null;
        try {
            Files.createDirectories(parent);
            temporary = Files.createTempFile(parent, "drawings-", ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            demo.ui.fx.workspace.AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Zeichnungen konnten nicht gespeichert werden.", failure);
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
        }
    }
}
