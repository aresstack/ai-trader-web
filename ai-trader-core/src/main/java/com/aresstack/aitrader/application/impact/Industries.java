package com.aresstack.aitrader.application.impact;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The industries of the impact chain. They are finer than the usual eleven sectors, because an event rarely hits a
 * whole sector: dearer oil hurts airlines and helps producers. Foreign labels (broker, SEC) are recognised by words.
 */
public final class Industries {
    private final Map<String, Industry> byCode = new LinkedHashMap<>();

    public static Industries bundled() {
        return new Industries(TableFile.rows("industries.tsv", 3));
    }

    Industries(List<String[]> rows) {
        for (String[] row : rows) {
            byCode.put(row[0], new Industry(row[0], row[1], Arrays.stream(row[2].split("\\|")).map(String::strip)
                    .filter(word -> !word.isEmpty()).toList()));
        }
    }

    public Optional<Industry> find(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    public Collection<Industry> all() {
        return byCode.values();
    }

    public String label(String code) {
        Industry industry = byCode.get(code);
        return industry == null ? code : industry.label();
    }

    /** The industry a foreign label means: the longest known word it contains decides. */
    public Optional<Industry> named(String foreignLabel) {
        if (foreignLabel == null || foreignLabel.isBlank()) return Optional.empty();
        String label = foreignLabel.toLowerCase(Locale.ROOT);
        Industry best = null;
        int longest = 0;
        for (Industry industry : byCode.values()) {
            if (industry.label().equalsIgnoreCase(foreignLabel.strip())) return Optional.of(industry);
            for (String word : industry.words()) {
                if (word.length() > longest && label.contains(word.toLowerCase(Locale.ROOT))) {
                    longest = word.length();
                    best = industry;
                }
            }
        }
        return Optional.ofNullable(best);
    }
}
