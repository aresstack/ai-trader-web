package com.aresstack.aitrader.application.world;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the countries a headline is about by the names it uses: the country, its people, its capital, its central
 * bank, its leading index. That is how news gets onto the globe when the source does not say where it belongs,
 * which none of the additional sources do.
 *
 * <p>It reads names, not meaning. "Apple opens plant in India" is placed in India; a headline that names no place
 * is not placed at all, and one that names two is placed in both. A name also counts with a genitive s. The list of names is a text resource that can be
 * read and extended without touching code.
 */
public final class HeadlinePlaces {
    /** The euro area as a whole; {@link #countries} spreads it over its members. */
    public static final String EURO_AREA = "EU";
    private static final List<String> EURO_MEMBERS = List.of(
            "DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "PT", "GR", "FI", "LU");
    private static final String RESOURCE = "places.tsv";

    private record Name(String code, Pattern pattern) {
    }

    private final List<Name> names;

    /** The list shipped with the application. */
    public static HeadlinePlaces bundled() {
        try (InputStream in = HeadlinePlaces.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Ortsnamen fehlen: " + RESOURCE);
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return new HeadlinePlaces(lines);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /**
     * @param lines {@code code <tab> name|name|…}; {@code =Name} matches in exact case only, {@code name*} also
     *              with any ending; lines starting with {@code #} and blank lines are skipped
     */
    public HeadlinePlaces(List<String> lines) {
        List<Name> read = new ArrayList<>();
        for (String line : lines) {
            int tab = line.indexOf('\t');
            if (line.isBlank() || line.startsWith("#") || tab < 1) continue;
            String code = line.substring(0, tab).strip();
            for (String name : line.substring(tab + 1).split("\\|")) {
                String text = name.strip();
                if (text.isEmpty()) continue;
                boolean exactCase = text.startsWith("=");
                if (exactCase) text = text.substring(1);
                boolean anyEnding = text.endsWith("*");
                if (anyEnding) text = text.substring(0, text.length() - 1);
                if (text.isEmpty()) continue;
                // Whole words only: "US" is not part of "Airbus", "Iran" not part of "Miranda".
                // A name in free case may carry the genitive: "Japans Notenbank", "China's exports".
                String regex = "(?<![\\p{L}\\p{N}])" + Pattern.quote(text)
                        + (anyEnding ? "\\p{L}*" : exactCase ? "" : "(?:['’]?s)?") + "(?![\\p{L}\\p{N}])";
                read.add(new Name(code, Pattern.compile(regex,
                        exactCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)));
            }
        }
        this.names = List.copyOf(read);
    }

    /**
     * The countries a provider tagged a headline with. Only tags that are ISO alpha-2 codes are understood; what
     * else a provider sends (numbers, region names) is left out rather than guessed at.
     */
    public Set<String> tagged(List<String> countryIds) {
        Set<String> found = new LinkedHashSet<>();
        if (countryIds == null) return found;
        for (String id : countryIds) {
            String code = id == null ? "" : id.strip();
            if (code.length() == 2 && Character.isUpperCase(code.charAt(0)) && Character.isUpperCase(code.charAt(1))) found.add(code);
        }
        if (found.remove(EURO_AREA)) found.addAll(EURO_MEMBERS);
        return found;
    }

    /** The ISO codes of the countries the headline names, in the order of the list; empty when it names none. */
    public Set<String> countries(String headline) {
        Set<String> found = new LinkedHashSet<>();
        if (headline == null || headline.isBlank()) return found;
        for (Name name : names) {
            if (found.contains(name.code())) continue;
            if (name.pattern().matcher(headline).find()) found.add(name.code());
        }
        if (found.remove(EURO_AREA)) found.addAll(EURO_MEMBERS);
        return found;
    }
}
