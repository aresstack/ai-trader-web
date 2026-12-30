package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.port.AccessKeyVault;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** A KeePass in memory that can be closed, or not coupled at all. */
public final class TestVault implements AccessKeyVault {
    public final Map<String, String> keys = new ConcurrentHashMap<>();
    private volatile Missing state;

    public void open() {
        state = null;
    }

    public void closed() {
        state = Missing.CLOSED;
    }

    public void uncoupled() {
        state = Missing.NOT_PAIRED;
    }

    /** The same KeePass as the program couples with it. */
    public KeePassAccess.Coupling coupling() {
        return new KeePassAccess.Coupling(() -> state != Missing.NOT_PAIRED, () -> {
            open();
            return List.copyOf(keys.keySet());
        }, () -> {
            if (state != null) throw new IllegalStateException("KeePass-Einträge konnten nicht geladen werden.");
            return List.copyOf(keys.keySet());
        }, this::uncoupled);
    }

    @Override public Optional<String> read(String entry) {
        return find(entry).key();
    }

    @Override public Finding find(String entry) {
        if (state != null) return Finding.none(state);
        String key = keys.get(entry);
        return key == null ? Finding.none(Missing.NO_ENTRY) : Finding.of(key);
    }

    @Override public void store(String entry, String location, String key) {
        if (state == Missing.NOT_PAIRED) throw new IllegalStateException("KeePass ist nicht gekoppelt.");
        if (state != null) throw new IllegalStateException("KeePass antwortet nicht.");
        keys.put(entry, key);
    }
}
