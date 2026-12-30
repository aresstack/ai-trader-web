package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the user chose last in a window about whole markets, by name: the market, the search, the period, how the window is
 * divided. Every open window of the kind writes here, the last choice counts for the next one that opens.
 */
public final class ViewMemory {
    private final VersionedJsonFile file;
    private final Executor worker;
    private final Map<String, String> values = new TreeMap<>();
    private final AtomicBoolean waiting = new AtomicBoolean();

    /** @param path null keeps everything for this session only */
    public ViewMemory(Path path, Executor worker) {
        this.file = path == null ? null : new VersionedJsonFile(path, 1, "view-memory/1", null);
        this.worker = worker;
        if (file == null) return;
        file.read().map(JsonNode::properties).ifPresent(all -> all.forEach(one -> {
            if (one.getValue().isTextual()) values.put(one.getKey(), one.getValue().asText());
        }));
    }

    public synchronized Optional<String> get(String name) {
        return Optional.ofNullable(values.get(name));
    }

    /** @param value null forgets it */
    public void put(String name, String value) {
        synchronized (this) {
            if (value == null ? values.remove(name) == null : value.equals(values.put(name, value))) return;
        }
        if (file == null || !waiting.compareAndSet(false, true)) return;
        try {
            worker.execute(this::write);
        } catch (RejectedExecutionException ending) {
            waiting.set(false);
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
}
