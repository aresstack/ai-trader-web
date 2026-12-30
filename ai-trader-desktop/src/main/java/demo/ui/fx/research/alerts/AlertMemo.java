package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** What the user chose last in the window of the alarms; the columns of the table keep themselves. */
final class AlertMemo {
    private final VersionedJsonFile file;
    private final Executor worker;
    private final Map<String, String> values = new TreeMap<>();

    AlertMemo(Path path, Executor worker) {
        file = new VersionedJsonFile(path, 1, "1.0.0", null);
        this.worker = worker;
        try {
            file.read().ifPresent(node -> node.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue().asText())));
        } catch (RuntimeException unreadable) {
            // Only how the window looked is lost.
        }
    }

    /** Empty while nothing was chosen. */
    synchronized String text(String key) {
        return values.getOrDefault(key, "");
    }

    synchronized void text(String key, String value) {
        if (value.equals(values.put(key, value))) return;
        try {
            worker.execute(this::save);
        } catch (RejectedExecutionException ending) {
            save();
        }
    }

    private synchronized void save() {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        values.forEach(node::put);
        try {
            file.write(node);
        } catch (RuntimeException unwritable) {
            // Asked for again after the next start; nothing else depends on it.
        }
    }
}
