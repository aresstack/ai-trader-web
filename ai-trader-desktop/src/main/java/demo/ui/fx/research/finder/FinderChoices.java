package demo.ui.fx.research.finder;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.informer.FinderDefaults;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** What the user chose last in the product search, on disk: the issuer and how the window looks. */
public final class FinderChoices {
    private static final String ISSUER = "issuer";

    private final VersionedJsonFile file;
    private final Executor worker;
    private final Map<String, String> values = new TreeMap<>();
    /** What is chosen while somebody only shows the search; null while it is the user who chooses. */
    private Map<String, String> shown;

    public FinderChoices(Path path, Executor worker) {
        this.file = new VersionedJsonFile(path, 1, "1.0.0", null);
        this.worker = worker;
        file.read().ifPresent(node -> node.fields().forEachRemaining(entry -> values.put(entry.getKey(), entry.getValue().asText())));
    }

    /** The issuer chosen last. Before the first choice it is the one saved as default criterion for warrants, if any; empty for all. */
    public String issuer() {
        return get(ISSUER, FinderDefaults.get().defaults(FinderKind.WARRANTS, "").getOrDefault("ID_GROUP_ISSUER", ""));
    }

    public void issuer(String name) {
        put(ISSUER, name);
    }

    public synchronized String get(String key, String otherwise) {
        return (shown == null ? values : shown).getOrDefault(key, otherwise);
    }

    public synchronized void put(String key, String value) {
        if (shown != null) {
            shown.put(key, value);
            return;
        }
        if (value.equals(values.put(key, value))) return;
        try {
            worker.execute(this::save);
        } catch (RejectedExecutionException ending) {
            save();
        }
    }

    /**
     * From now on these choices apply and nothing is written down, for somebody who only shows the search.
     *
     * @param choices null for the user's own again
     * @return what was shown until now; null when it was the user's own
     */
    synchronized Map<String, String> show(Map<String, String> choices) {
        Map<String, String> before = shown;
        shown = choices == null ? null : new TreeMap<>(choices);
        return before;
    }

    synchronized boolean isShown() {
        return shown != null;
    }

    /** All that is chosen. */
    synchronized Map<String, String> all() {
        return Map.copyOf(shown == null ? values : shown);
    }

    private synchronized void save() {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        values.forEach(node::put);
        file.write(node);
    }
}
