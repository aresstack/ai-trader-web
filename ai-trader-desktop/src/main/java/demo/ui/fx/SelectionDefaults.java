package demo.ui.fx;

import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Optional;
import java.util.prefs.Preferences;

public final class SelectionDefaults {
    /** Where the preferred venue was kept before it moved to the venue rules in {@code defaults.json}. */
    static final String FORMER_PREFERRED_EXCHANGE = "preferredExchange";

    private SelectionDefaults() {
    }

    /**
     * The preferred venue an earlier version stored; empty when there was none. Frankfurt counts as none: it stood in
     * the settings from the start and was stored with every other change, so it says nothing about a wish.
     */
    static String formerPreferredExchange() {
        String stored = Preferences.userNodeForPackage(SelectionDefaults.class).get(FORMER_PREFERRED_EXCHANGE, "").strip();
        return stored.equals("FRA") ? "" : stored;
    }

    public static Optional<Instrument> instrument(List<Instrument> values, String query) {
        if (values.isEmpty()) return Optional.empty();
        String key = query == null ? "" : query.trim();
        if (!key.isEmpty()) {
            for (Instrument value : values) {
                if (matches(key, value.id()) || matches(key, value.isin()) || matches(key, value.wkn())) {
                    return Optional.of(value);
                }
            }
        }
        return Optional.of(values.get(0));
    }

    private static boolean matches(String left, String right) {
        return right != null && left.equalsIgnoreCase(right.trim());
    }
}
