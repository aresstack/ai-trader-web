package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Industries in the words of the program: what a source of the calendar calls "Semiconductors" are the "Halbleiter" of
 * the {@link CompanyDirectory}. So a company nobody has classified yet stands beside those of its kind.
 */
public final class IndustryNames {
    /** Stands in the list where an own name does for what is no industry, e.g. funds. */
    private static final String NONE = "-";
    /** Own names by every other name, in small letters; from {@code industry-names.txt}. */
    private static final Map<String, String> NAMES = read();

    private IndustryNames() {
    }

    /** The own name of what somebody calls an industry; empty for a fund, which works in none, and for a name nobody knows. */
    public static String of(String name) {
        return name == null ? "" : NAMES.getOrDefault(key(name), "");
    }

    /** Whether the list says something about a name, if only that it is no industry. */
    static boolean known(String name) {
        return NAMES.containsKey(key(name));
    }

    private static String key(String name) {
        return name.strip().toLowerCase(Locale.ROOT);
    }

    private static Map<String, String> read() {
        Map<String, String> names = new HashMap<>();
        for (String own : CompanyDirectory.bundled().industries()) names.put(key(own), own);
        try (InputStream stream = Objects.requireNonNull(IndustryNames.class.getResourceAsStream("industry-names.txt"), "industry-names.txt");
             BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int colon = line.indexOf(':');
                String own = line.substring(0, colon).strip();
                for (String other : line.substring(colon + 1).split("\\|")) names.put(key(other), own.equals(NONE) ? "" : own);
            }
            return Map.copyOf(names);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
