package demo.ui.fx;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.prefs.Preferences;

public final class SelectionDefaults {
    private static final String PREFERRED_EXCHANGE = "preferredExchange";
    private static final String DEFAULT_EXCHANGE = "FRA";

    private SelectionDefaults() {
    }

    public static String preferredExchange() {
        return Preferences.userNodeForPackage(SelectionDefaults.class)
                .get(PREFERRED_EXCHANGE, DEFAULT_EXCHANGE);
    }

    public static void setPreferredExchange(String code) {
        String value = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        Preferences.userNodeForPackage(SelectionDefaults.class).put(PREFERRED_EXCHANGE, value);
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

    public static Optional<Listing> listing(List<Listing> values, String preferred) {
        if (values.isEmpty()) return Optional.empty();
        if (preferred != null && !preferred.trim().isEmpty()) {
            for (Listing value : values) {
                if (matches(preferred.trim(), value.exchangeId())) return Optional.of(value);
            }
        }
        return Optional.of(values.get(0));
    }

    private static boolean matches(String left, String right) {
        return right != null && left.equalsIgnoreCase(right.trim());
    }
}
