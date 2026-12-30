package com.aresstack.aitrader.application.world;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    /** Since Bulgaria joined on 1 January 2026, see the press release of the European Central Bank of that day. */
    private static final List<String> EURO_MEMBERS = List.of(
            "DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "PT", "GR", "FI", "LU", "SK", "SI", "HR", "BG", "LT", "LV", "EE", "CY", "MT");
    private static final String RESOURCE = "places.tsv";

    private final WordFinder finder = new WordFinder();
    /** The country of each name, by the number the finder gave it. */
    private final List<String> codes = new ArrayList<>();
    /** The codes in the order of the list. */
    private final Set<String> order = new LinkedHashSet<>();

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
        for (String line : lines) {
            int tab = line.indexOf('\t');
            if (line.isBlank() || line.startsWith("#") || tab < 1) continue;
            String code = line.substring(0, tab).strip();
            order.add(code);
            for (String name : line.substring(tab + 1).split("\\|")) {
                if (name.isBlank()) continue;
                finder.add(name);
                codes.add(code);
            }
        }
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
        return spread(found);
    }

    /** The ISO codes of the countries the headline names, in the order of the list; empty when it names none. */
    public Set<String> countries(String headline) {
        Set<String> named = named(headline).keySet();
        Set<String> found = new LinkedHashSet<>();
        for (String code : order) if (named.contains(code)) found.add(code);
        return spread(found);
    }

    /**
     * The places a headline names with where they stand in it, in the order of the headline. The euro area stays
     * {@link #EURO_AREA} here: an event about Brussels is one event, not twenty-one.
     */
    public Map<String, List<WordFinder.Hit>> named(String headline) {
        Map<String, List<WordFinder.Hit>> found = new LinkedHashMap<>();
        for (WordFinder.Hit hit : finder.find(headline)) {
            found.computeIfAbsent(codes.get(hit.term()), key -> new ArrayList<>()).add(hit);
        }
        return found;
    }

    /** The countries on the map: the euro area is replaced by its members, everything else stays. */
    public static Set<String> spread(Collection<String> codes) {
        Set<String> found = new LinkedHashSet<>(codes);
        if (found.remove(EURO_AREA)) found.addAll(EURO_MEMBERS);
        return found;
    }

    /** The other way round, for whoever names or counts countries: where all members stand, the euro area stands for them. */
    public static Set<String> gather(Collection<String> codes) {
        Set<String> found = new LinkedHashSet<>(codes);
        if (!found.containsAll(EURO_MEMBERS)) return found;
        EURO_MEMBERS.forEach(found::remove);
        found.add(EURO_AREA);
        return found;
    }

    /** The countries with the euro as {@link #EURO_AREA} stands for them. */
    public static List<String> euroMembers() {
        return EURO_MEMBERS;
    }
}
