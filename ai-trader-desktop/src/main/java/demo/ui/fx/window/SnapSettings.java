package demo.ui.fx.window;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.SnapLayout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Which snap layout the zones show: a global default (2 × 2 unless changed), an own rows ×
 * columns grid, a layout remembered per perspective, and the gap between snapped windows (0 by
 * default, like FancyZones without spacing). Persisted as {@code snap-layout.json}; one
 * instance for the application like the other settings holders.
 */
public final class SnapSettings {
    private static final SnapSettings INSTANCE = new SnapSettings();
    public static final int DEFAULT_GAP = 0;
    public static final int MAX_GAP = 32;

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final List<Consumer<SnapSettings>> listeners = new CopyOnWriteArrayList<>();
    private volatile String defaultLayoutId = SnapLayout.defaultLayout().id();
    private volatile int customRows = 2;
    private volatile int customColumns = 2;
    private volatile int gap = DEFAULT_GAP;
    private volatile Map<String, String> perPerspective = Map.of();
    private volatile Path file;

    private SnapSettings() {
    }

    public static SnapSettings get() {
        return INSTANCE;
    }

    public synchronized void install(Path target) {
        file = target;
        load(target);
    }

    public Subscription onChange(Consumer<SnapSettings> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** The built-in layouts plus the user's own grid. */
    public List<SnapLayout> layouts() {
        List<SnapLayout> layouts = new ArrayList<>(SnapLayout.presets());
        layouts.add(SnapLayout.custom(customRows, customColumns));
        return layouts;
    }

    public SnapLayout layout(String id) {
        if (SnapLayout.CUSTOM_ID.equals(id)) return SnapLayout.custom(customRows, customColumns);
        return SnapLayout.preset(id).orElse(SnapLayout.defaultLayout());
    }

    public String defaultLayoutId() {
        return defaultLayoutId;
    }

    public int customRows() {
        return customRows;
    }

    public int customColumns() {
        return customColumns;
    }

    /** Pixels kept free on every side of a snapped window; 0 lets neighbours touch. */
    public int gap() {
        return gap;
    }

    /** The layout a perspective uses: its own choice, else the default. */
    public SnapLayout layoutFor(String perspectiveId) {
        String id = perspectiveId == null ? null : perPerspective.get(perspectiveId);
        return layout(id == null ? defaultLayoutId : id);
    }

    public String layoutIdFor(String perspectiveId) {
        return layoutFor(perspectiveId).id();
    }

    public synchronized void setDefault(String layoutId, int rows, int columns) {
        setDefault(layoutId, rows, columns, gap);
    }

    public synchronized void setDefault(String layoutId, int rows, int columns, int gapPixels) {
        defaultLayoutId = layoutId == null ? SnapLayout.defaultLayout().id() : layoutId;
        customRows = Math.max(1, Math.min(6, rows));
        customColumns = Math.max(1, Math.min(6, columns));
        gap = Math.max(0, Math.min(MAX_GAP, gapPixels));
        persist();
    }

    /** Remember a layout for one perspective; null removes the perspective's own choice. */
    public synchronized void setLayoutFor(String perspectiveId, String layoutId) {
        Map<String, String> next = new LinkedHashMap<>(perPerspective);
        if (layoutId == null) next.remove(perspectiveId);
        else next.put(perspectiveId, layoutId);
        perPerspective = Collections.unmodifiableMap(next);
        persist();
    }

    private void persist() {
        if (file != null) save(file);
        for (Consumer<SnapSettings> listener : listeners) listener.accept(this);
    }

    private void load(Path target) {
        defaultLayoutId = SnapLayout.defaultLayout().id();
        customRows = 2;
        customColumns = 2;
        gap = DEFAULT_GAP;
        perPerspective = Map.of();
        if (target == null || !Files.exists(target)) return;
        try {
            JsonNode node = json.readTree(Files.readString(target));
            String id = node.path("defaultLayout").asText(defaultLayoutId);
            defaultLayoutId = SnapLayout.CUSTOM_ID.equals(id) || SnapLayout.preset(id).isPresent() ? id : defaultLayoutId;
            customRows = Math.max(1, Math.min(6, node.path("customRows").asInt(2)));
            customColumns = Math.max(1, Math.min(6, node.path("customColumns").asInt(2)));
            gap = Math.max(0, Math.min(MAX_GAP, node.path("gap").asInt(DEFAULT_GAP)));
            Map<String, String> map = new LinkedHashMap<>();
            node.path("perPerspective").fields().forEachRemaining(entry -> map.put(entry.getKey(), entry.getValue().asText()));
            perPerspective = Collections.unmodifiableMap(map);
        } catch (IOException | RuntimeException failure) {
            // Unreadable settings mean the defaults.
        }
    }

    private void save(Path target) {
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1).put("defaultLayout", defaultLayoutId).put("customRows", customRows).put("customColumns", customColumns)
                .put("gap", gap);
        ObjectNode map = node.putObject("perPerspective");
        perPerspective.forEach(map::put);
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, target);
        } catch (IOException failure) {
            // The choice still applies for this run.
        }
    }
}
