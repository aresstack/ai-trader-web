package demo.ui.fx.settings;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/**
 * Preferences that live only as long as the test run. A test class that stores settings names this class in the
 * system property {@code java.util.prefs.PreferencesFactory} before anything reads one, so that running it never
 * changes the settings of the person at the computer.
 */
public final class MemoryPreferences implements PreferencesFactory {
    /** Apart from the factory, because creating a node already fixes which factory the JVM uses. */
    private static final class Roots {
        static final Preferences USER = new Store(null, "");
        static final Preferences SYSTEM = new Store(null, "");
    }

    /** Call first thing in a test class, in a static initializer. */
    public static void use() {
        System.setProperty("java.util.prefs.PreferencesFactory", MemoryPreferences.class.getName());
        if (Preferences.userRoot() != Roots.USER) throw new IllegalStateException("The computer's own preferences are already in use.");
    }

    /** Forgets everything, as on a computer the application never ran on. */
    static void forget() throws BackingStoreException {
        forget(Roots.USER);
    }

    private static void forget(Preferences node) throws BackingStoreException {
        node.clear();
        for (String child : node.childrenNames()) forget(node.node(child));
    }

    @Override public Preferences userRoot() {
        return Roots.USER;
    }

    @Override public Preferences systemRoot() {
        return Roots.SYSTEM;
    }

    private static final class Store extends AbstractPreferences {
        private final Map<String, String> values = new ConcurrentHashMap<>();
        private final Map<String, Store> children = new ConcurrentHashMap<>();

        Store(AbstractPreferences parent, String name) {
            super(parent, name);
        }

        @Override protected void putSpi(String key, String value) {
            values.put(key, value);
        }

        @Override protected String getSpi(String key) {
            return values.get(key);
        }

        @Override protected void removeSpi(String key) {
            values.remove(key);
        }

        @Override protected void removeNodeSpi() {
            values.clear();
        }

        @Override protected String[] keysSpi() {
            return values.keySet().toArray(String[]::new);
        }

        @Override protected String[] childrenNamesSpi() {
            return children.keySet().toArray(String[]::new);
        }

        @Override protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, key -> new Store(this, key));
        }

        @Override protected void syncSpi() {
        }

        @Override protected void flushSpi() {
        }
    }
}
