package com.aresstack.aitrader.adapter.tbmx;

import java.util.Locale;
import java.util.Map;

/**
 * Derives a display category from an ISO 10962 CFI code.
 *
 * <p>Only the published category and group letters are interpreted. Unknown or malformed
 * codes yield an empty category instead of a guessed instrument type.
 */
final class CfiCategory {
    private static final Map<String, String> GROUPS = Map.of(
            "RW", "Optionsschein",
            "RF", "Mini-Future",
            "DE", "Strukturiertes Produkt",
            "DS", "Strukturiertes Produkt",
            "TI", "Index");
    private static final Map<Character, String> CATEGORIES = Map.ofEntries(
            Map.entry('E', "Aktie"),
            Map.entry('C', "Fonds"),
            Map.entry('D', "Anleihe"),
            Map.entry('R', "Bezugs-/Optionsrecht"),
            Map.entry('O', "Option"),
            Map.entry('F', "Future"),
            Map.entry('S', "Swap"),
            Map.entry('I', "Spot"),
            Map.entry('J', "Forward"),
            Map.entry('T', "Referenzinstrument"));

    private CfiCategory() {
    }

    static String displayName(String cfi) {
        if (cfi == null || cfi.strip().length() != 6) return "";
        String code = cfi.strip().toUpperCase(Locale.ROOT);
        if (code.startsWith("MRI")) return "Index";
        String group = GROUPS.get(code.substring(0, 2));
        if (group != null) return group;
        return CATEGORIES.getOrDefault(code.charAt(0), "");
    }
}
