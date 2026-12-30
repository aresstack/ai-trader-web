package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.port.Subscription;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the user chose last in the windows about whole markets, by name: the market, the search, the period, how the window
 * is divided. Every window keeps its own choices ({@link #window}); one that opens for the first time begins with the last
 * choice of any.
 */
public final class ViewMemory {
    /** Stands between a name and the window that keeps it for itself. */
    private static final char OF = '@';
    /** The choices of single windows that are kept; those of windows long gone make room. */
    private static final int OWN = 240;

    private final VersionedJsonFile file;
    private final Executor worker;
    /** In the order in which they were chosen, the newest last. */
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    /** The windows that kept something in an earlier session, by the ids they had then, the one used last at the end. */
    private final Set<String> earlier = new LinkedHashSet<>();
    private final AtomicBoolean waiting = new AtomicBoolean();

    /** @param path null keeps everything for this session only */
    public ViewMemory(Path path, Executor worker) {
        this.file = path == null ? null : new VersionedJsonFile(path, 1, "view-memory/1", null);
        this.worker = worker;
        if (file == null) return;
        file.read().map(JsonNode::properties).ifPresent(all -> all.forEach(one -> {
            if (one.getValue().isTextual()) values.put(one.getKey(), one.getValue().asText());
        }));
        for (String name : values.keySet()) {
            int of = name.indexOf(OF);
            if (of < 0) continue;
            earlier.remove(name.substring(of + 1));
            earlier.add(name.substring(of + 1));
        }
    }

    /**
     * The windows of the desk get new ids at every start, counted in the order in which they are loaded. A window therefore takes
     * over what one of its kind kept in an earlier session: the one with the same id, which is right as long as none was opened or
     * closed in between, else the one that was used last. Each is taken over once.
     */
    private synchronized void inherit(String id) {
        if (id.isEmpty() || earlier.isEmpty()) return;
        String kind = kind(id), before = earlier.remove(id) ? id : earlier.stream().filter(one -> kind(one).equals(kind)).reduce((one, later) -> later).orElse(null);
        if (before == null || before.equals(id)) return;
        earlier.remove(before);
        for (String name : List.copyOf(values.keySet())) {
            if (name.endsWith(OF + before)) values.put(name.substring(0, name.indexOf(OF) + 1) + id, values.remove(name));
        }
    }

    private static String kind(String id) {
        int number = id.lastIndexOf('-');
        return number < 0 ? id : id.substring(0, number);
    }

    public synchronized Optional<String> get(String name) {
        return Optional.ofNullable(values.get(name));
    }

    /** @param value null forgets it */
    public void put(String name, String value) {
        synchronized (this) {
            String before = values.remove(name);
            if (value != null) values.put(name, value);
            if (java.util.Objects.equals(before, value)) return;
            forgetOldest();
        }
        if (file == null || !waiting.compareAndSet(false, true)) return;
        try {
            worker.execute(this::write);
        } catch (RejectedExecutionException ending) {
            waiting.set(false);
        }
    }

    private void forgetOldest() {
        long own = values.keySet().stream().filter(name -> name.indexOf(OF) >= 0).count();
        for (Iterator<String> names = values.keySet().iterator(); own > OWN && names.hasNext(); ) {
            if (names.next().indexOf(OF) < 0) continue;
            names.remove();
            own--;
        }
    }

    private void write() {
        waiting.set(false);
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        synchronized (this) {
            values.forEach(root::put);
        }
        file.write(root);
    }

    /**
     * What one window keeps for itself, also over a restart. The tabs of a window share it, so a market chosen in one of
     * them is the market of the others too.
     *
     * @param panelId the window's id; a tab's begins with that of its window and a colon. Null for a view without a window
     */
    public Window window(String panelId) {
        int tab = panelId == null ? -1 : panelId.indexOf(':');
        return windows.computeIfAbsent(panelId == null ? "" : tab < 0 ? panelId : panelId.substring(0, tab), id -> {
            inherit(id);
            return new Window(id);
        });
    }

    /** The choices of one window. */
    public final class Window {
        private final String id;
        private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

        private Window(String id) {
            this.id = id;
        }

        /** The window's own choice, before its first one the last choice of any window. */
        public Optional<String> get(String name) {
            return (id.isEmpty() ? Optional.<String>empty() : ViewMemory.this.get(name + OF + id)).or(() -> ViewMemory.this.get(name));
        }

        public void put(String name, String value) {
            boolean other = !get(name).equals(Optional.ofNullable(value));
            if (!id.isEmpty()) ViewMemory.this.put(name + OF + id, value);
            ViewMemory.this.put(name, value);
            if (other) listeners.forEach(Runnable::run);
        }

        /** What only this window has kept; empty for one that opens for the first time. */
        public Optional<String> own(String name) {
            return ViewMemory.this.get(name + OF + id);
        }

        /** Keeps something for this window alone, e.g. the selected row; no other window begins with it. */
        public void keep(String name, String value) {
            ViewMemory.this.put(name + OF + id, value);
        }

        /** Called on the thread that chose something else in this window, whichever of its tabs it was. */
        public Subscription onChange(Runnable changed) {
            listeners.add(changed);
            return () -> listeners.remove(changed);
        }
    }
}
