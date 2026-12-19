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
 * <p>Anchors are stored as ISO instants and prices. A drawing that cannot be read, or that has the
 * wrong number of anchors for a known tool, is skipped rather than losing the whole file; drawings
 * of tools this build does not know are kept.
 *
 * <p>{@link #save} updates the in-memory state at once, so a following {@link #load} always sees it,
 * and writes the file on a background thread; several quick saves collapse into one write.
 */
public final class JsonDrawingStore implements DrawingStore {
    private static final Logger LOG = Logger.getLogger(JsonDrawingStore.class.getName());
    private static final int SCHEMA_VERSION = 1;

    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final com.aresstack.aitrader.analysis.drawing.DrawingTools tools;
    private final java.util.concurrent.ExecutorService writer = java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "drawing-store");
        thread.setDaemon(true);
        return thread;
    });
    private final Object fileLock = new Object();
    private Map<String, List<Drawing>> cache;
    private long savedVersion;
    private long writtenVersion;

    public JsonDrawingStore(Path file) {
        this(file, ChartDrawingTools.create());
    }

    public JsonDrawingStore(Path file, com.aresstack.aitrader.analysis.drawing.DrawingTools tools) {
        this.file = file;
        this.tools = tools;
    }

    @Override public synchronized List<Drawing> load(DrawingScope scope) {
        return List.copyOf(all().getOrDefault(scope.key(), List.of()));
    }

    @Override public synchronized void save(DrawingScope scope, List<Drawing> drawings) {
        Map<String, List<Drawing>> all = all();
        if (drawings.isEmpty()) all.remove(scope.key());
        else all.put(scope.key(), List.copyOf(drawings));
        long version = ++savedVersion;
        Map<String, List<Drawing>> snapshot = new LinkedHashMap<>(all);
        writer.submit(() -> writeIfLatest(version, snapshot));
    }

    /** Wait until every save so far is on disk, e.g. before exit and in tests. */
    public void flush() {
        try {
            writer.submit(() -> { }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            throw new IllegalStateException("Zeichnungen konnten nicht gespeichert werden.", failure);
        }
    }

    private void writeIfLatest(long version, Map<String, List<Drawing>> snapshot) {
        synchronized (this) {
            if (version != savedVersion) return;
        }
        synchronized (fileLock) {
            if (version <= writtenVersion) return;
            try {
                write(snapshot);
                writtenVersion = version;
            } catch (RuntimeException failure) {
                LOG.log(Level.WARNING, "Zeichnungen konnten nicht gespeichert werden.", failure);
            }
        }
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
                        drawings.add(validated(drawing(node)));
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

    /** A known tool must get exactly the anchors it draws with; unknown tools are kept as they are. */
    private Drawing validated(Drawing drawing) {
        tools.find(drawing.tool()).ifPresent(tool -> {
            if (tool.anchorCount() > 0 && drawing.anchors().size() != tool.anchorCount()) {
                throw new IllegalArgumentException(drawing.tool() + " braucht " + tool.anchorCount() + " Ankerpunkte");
            }
        });
        return drawing;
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
