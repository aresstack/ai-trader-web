package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * What the trading windows remember from one start to the next: the period, the strategy last
 * looked at, changed settings, a plan somebody has begun. Only what the user chose or entered,
 * never quotes. Used on the JavaFX thread; the file is written on the worker.
 */
public final class WindowMemory {
    private static final int SCHEMA = 1;
    private final VersionedJsonFile file;
    private final Executor worker;
    private final Map<String, JsonNode> values = new LinkedHashMap<>();
    private boolean loaded;

    /** @param path the document; {@code null} keeps everything in memory only */
    WindowMemory(Path path, Executor worker) {
        file = path == null ? null : new VersionedJsonFile(path, SCHEMA, TradingContracts.VERSION, null);
        this.worker = worker == null ? Runnable::run : worker;
    }

    static WindowMemory inMemory() {
        return new WindowMemory(null, null);
    }

    /** @return empty when nothing was kept or it no longer fits */
    synchronized <T> Optional<T> read(String key, Class<T> type) {
        load();
        JsonNode value = values.get(key);
        if (value == null) return Optional.empty();
        try {
            return Optional.ofNullable(VersionedJsonFile.mapper().treeToValue(value, type));
        } catch (JsonProcessingException | RuntimeException changed) {
            return Optional.empty();
        }
    }

    String text(String key, String fallback) {
        return read(key, String.class).orElse(fallback);
    }

    /** {@code null} forgets the entry. */
    synchronized void keep(String key, Object value) {
        load();
        JsonNode next = value == null ? null : VersionedJsonFile.mapper().valueToTree(value);
        if (next == null ? !values.containsKey(key) : next.equals(values.get(key))) return;
        if (next == null) values.remove(key);
        else values.put(key, next);
        if (file == null) return;
        ObjectNode root = VersionedJsonFile.mapper().createObjectNode();
        values.forEach(root::set);
        worker.execute(() -> write(root));
    }

    private synchronized void write(ObjectNode root) {
        try {
            file.write(root);
        } catch (RuntimeException notNow) {
            // A choice that could not be kept is asked for again; nothing else depends on it.
        }
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        if (file == null) return;
        try {
            file.read().ifPresent(data -> data.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue())));
        } catch (RuntimeException damaged) {
            // Starts without choices, like the first time.
        }
    }
}
