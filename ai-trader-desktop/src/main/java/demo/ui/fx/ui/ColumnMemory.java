package demo.ui.fx.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

/**
 * What the user has made of the application's tables: the order, the widths, the shown and hidden columns and the
 * sorting, per kind of table. One file {@code table-columns.json}; one instance for the application like the other
 * settings holders.
 */
public final class ColumnMemory {
    private static final ColumnMemory INSTANCE = new ColumnMemory();
    /** Several changes in a row, e.g. while a divider is dragged, are written once. */
    private static final long QUIET_MILLIS = 700;

    /**
     * @param order    the columns from left to right, empty for the table's own order
     * @param widths   only the widths the user has set himself
     * @param hidden   columns the user has switched off
     * @param shown    columns the user has switched on although they are off at first
     * @param sort     column by column, the first one counts most; empty for the table's own sorting
     */
    public record Layout(List<String> order, Map<String, Double> widths, Set<String> hidden, Set<String> shown, List<Sort> sort) {
        public static final Layout NONE = new Layout(List.of(), Map.of(), Set.of(), Set.of(), List.of());

        public Layout {
            order = List.copyOf(order);
            widths = Map.copyOf(widths);
            hidden = Set.copyOf(hidden);
            shown = Set.copyOf(shown);
            sort = List.copyOf(sort);
        }

        public Layout withOrder(List<String> next) {
            return new Layout(next, widths, hidden, shown, sort);
        }

        /** A width of 0 gives the column its automatic width back. */
        public Layout withWidth(String column, double width) {
            Map<String, Double> next = new LinkedHashMap<>(widths);
            if (width > 0) next.put(column, width);
            else next.remove(column);
            return new Layout(order, next, hidden, shown, sort);
        }

        public Layout withShown(String column, boolean visible) {
            Set<String> off = new LinkedHashSet<>(hidden), on = new LinkedHashSet<>(shown);
            if (visible) {
                off.remove(column);
                on.add(column);
            } else {
                on.remove(column);
                off.add(column);
            }
            return new Layout(order, widths, off, on, sort);
        }

        public Layout withSort(List<Sort> next) {
            return new Layout(order, widths, hidden, shown, next);
        }
    }

    public record Sort(String column, boolean descending) {
    }

    /** Where one table keeps what the user has made of it; a window with settings of its own brings its own. */
    public interface Store {
        /** For a table that keeps nothing. */
        Store NONE = new Store() {
            @Override public Layout load() {
                return Layout.NONE;
            }

            @Override public void save(Layout layout) {
            }
        };

        Layout load();

        void save(Layout layout);
    }

    /** The place of one kind of table in this memory. */
    public Store table(String name) {
        return new Store() {
            @Override public Layout load() {
                return of(name);
            }

            @Override public void save(Layout layout) {
                change(name, before -> layout);
            }
        };
    }

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Map<String, Layout> tables = new TreeMap<>();
    private Path file;
    private ScheduledExecutorService writer;
    private ScheduledFuture<?> pending;

    private ColumnMemory() {
    }

    public static ColumnMemory get() {
        return INSTANCE;
    }

    /** Where the choices are kept; without a file they last as long as the application runs. */
    public synchronized void install(Path target) {
        file = target;
        tables.clear();
        if (target == null || !Files.exists(target)) return;
        try {
            json.readTree(Files.readString(target)).path("tables").fields().forEachRemaining(entry -> tables.put(entry.getKey(), read(entry.getValue())));
        } catch (IOException | RuntimeException unreadable) {
            // Unreadable choices mean the tables as they come.
        }
    }

    public synchronized Layout of(String table) {
        return tables.getOrDefault(table, Layout.NONE);
    }

    public synchronized void change(String table, UnaryOperator<Layout> change) {
        Layout before = of(table);
        Layout next = change.apply(before);
        if (next.equals(before)) return;
        if (next.equals(Layout.NONE)) tables.remove(table);
        else tables.put(table, next);
        if (file == null) return;
        if (writer == null) {
            writer = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "table-columns");
                thread.setDaemon(true);
                return thread;
            });
        }
        if (pending != null) pending.cancel(false);
        pending = writer.schedule(this::write, QUIET_MILLIS, TimeUnit.MILLISECONDS);
    }

    /** Write what is still waiting, e.g. when the application ends. */
    public synchronized void flush() {
        if (pending == null) return;
        pending.cancel(false);
        write();
    }

    private synchronized void write() {
        pending = null;
        Path target = file;
        if (target == null) return;
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", 1);
        ObjectNode all = root.putObject("tables");
        tables.forEach((name, layout) -> {
            ObjectNode node = all.putObject(name);
            if (!layout.order().isEmpty()) layout.order().forEach(node.putArray("order")::add);
            if (!layout.widths().isEmpty()) {
                ObjectNode widths = node.putObject("widths");
                new TreeMap<>(layout.widths()).forEach((column, width) -> widths.put(column, Math.round(width)));
            }
            if (!layout.hidden().isEmpty()) layout.hidden().stream().sorted().forEach(node.putArray("hidden")::add);
            if (!layout.shown().isEmpty()) layout.shown().stream().sorted().forEach(node.putArray("shown")::add);
            if (!layout.sort().isEmpty()) {
                ArrayNode sort = node.putArray("sort");
                layout.sort().forEach(by -> sort.addObject().put("column", by.column()).put("descending", by.descending()));
            }
        });
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, target);
        } catch (IOException failure) {
            // The choice still applies for this run.
        }
    }

    private static Layout read(JsonNode node) {
        Map<String, Double> widths = new LinkedHashMap<>();
        node.path("widths").fields().forEachRemaining(entry -> {
            if (entry.getValue().asDouble() > 0) widths.put(entry.getKey(), entry.getValue().asDouble());
        });
        List<Sort> sort = new ArrayList<>();
        node.path("sort").forEach(by -> sort.add(new Sort(by.path("column").asText(), by.path("descending").asBoolean())));
        return new Layout(texts(node.path("order")), widths, new LinkedHashSet<>(texts(node.path("hidden"))),
                new LinkedHashSet<>(texts(node.path("shown"))), sort);
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(text -> texts.add(text.asText()));
        return texts;
    }
}
