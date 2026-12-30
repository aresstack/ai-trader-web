package com.aresstack.aitrader.adapter.local.backup;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * The settings that are not kept in the data folder but in the user's Java preferences (on Windows in the
 * registry): theme, chart, sound, login options and the like. No key is among them; keys are kept in KeePass only.
 */
public final class PreferencesCopy {
    /** Below these nodes everything belongs to this program. */
    private static final List<String> NODES = List.of("demo/ui/fx", "com/aresstack/aitrader");

    private final Preferences root;
    private final List<String> nodes;

    public PreferencesCopy() {
        this(Preferences.userRoot(), NODES);
    }

    PreferencesCopy(Preferences root, List<String> nodes) {
        this.root = Objects.requireNonNull(root, "root");
        this.nodes = List.copyOf(nodes);
    }

    /** Every value, by node and key. */
    ObjectNode read() throws BackingStoreException {
        ObjectNode all = VersionedJsonFile.mapper().createObjectNode();
        for (String node : nodes) {
            if (root.nodeExists(node)) read(node, root.node(node), all);
        }
        return all;
    }

    private static void read(String path, Preferences node, ObjectNode all) throws BackingStoreException {
        String[] keys = node.keys();
        if (keys.length > 0) {
            ObjectNode values = all.putObject(path);
            Arrays.sort(keys);
            for (String key : keys) {
                String value = node.get(key, null);
                if (value != null) values.put(key, value);
            }
        }
        String[] children = node.childrenNames();
        Arrays.sort(children);
        for (String child : children) read(path + "/" + child, node.node(child), all);
    }

    /** Replaces every value with those of a copy; nodes outside of this program's own are not touched. */
    void write(JsonNode all) throws BackingStoreException {
        for (String node : nodes) {
            if (root.nodeExists(node)) clear(root.node(node));
        }
        for (var entry : all.properties()) {
            String path = entry.getKey();
            if (nodes.stream().noneMatch(own -> path.equals(own) || path.startsWith(own + "/"))) continue;
            Preferences node = root.node(path);
            for (var value : entry.getValue().properties()) node.put(value.getKey(), value.getValue().asText());
        }
        root.flush();
    }

    private static void clear(Preferences node) throws BackingStoreException {
        node.clear();
        for (String child : node.childrenNames()) clear(node.node(child));
    }
}
