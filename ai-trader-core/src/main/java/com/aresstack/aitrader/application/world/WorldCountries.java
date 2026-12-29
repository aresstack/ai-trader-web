package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.MarketRegion;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The countries by name and by the trading session they belong to, so a question about "Japan", "JP", "Asien" or
 * "Euroraum" finds the same countries the globe shows. The list is a text resource; the names a headline may use
 * for a country come from {@link HeadlinePlaces}.
 */
public final class WorldCountries {
    private static final String RESOURCE = "countries.tsv";

    /** @param name the country in German, as the user reads it */
    public record Country(String code, String name, MarketRegion region) {
    }

    /**
     * What a place named in words stands for.
     *
     * @param label the place as it is repeated in an answer, e.g. "Japan" or "Asien-Pazifik"
     * @param codes ISO codes of its countries; empty together with {@code known} false when the words name no place
     */
    public record Place(String label, Set<String> codes, boolean known) {
        /** True for the whole world, which leaves nothing out. */
        public boolean everywhere() {
            return known && codes.isEmpty();
        }

        public boolean holds(String code) {
            return everywhere() || codes.contains(code);
        }
    }

    private final Map<String, Country> byCode = new LinkedHashMap<>();
    private final HeadlinePlaces places;

    public static WorldCountries bundled(HeadlinePlaces places) {
        try (InputStream in = WorldCountries.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Länderliste fehlt: " + RESOURCE);
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) lines.add(line);
            }
            return new WorldCountries(lines, places);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** @param lines {@code code <tab> name <tab> region}; lines starting with {@code #} and blank lines are skipped */
    public WorldCountries(List<String> lines, HeadlinePlaces places) {
        this.places = places;
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length < 3) continue;
            byCode.put(parts[0].strip(), new Country(parts[0].strip(), parts[1].strip(), MarketRegion.valueOf(parts[2].strip())));
        }
    }

    public Optional<Country> country(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    /** The country's German name; the code itself for a country the list does not hold. */
    public String name(String code) {
        Country country = byCode.get(code);
        return country == null ? code : country.name();
    }

    public List<Country> in(MarketRegion region) {
        return byCode.values().stream().filter(country -> country.region() == region).toList();
    }

    /**
     * Understand a place given in words: nothing or "Welt" is everywhere, a region is all its countries, anything
     * else a country by code, by its German name or by a name headlines use for it.
     */
    public Place place(String words) {
        String text = words == null ? "" : words.strip();
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.isEmpty() || lower.equals("welt") || lower.equals("weltweit") || lower.equals("world") || lower.equals("alle")) {
            return new Place("weltweit", Set.of(), true);
        }
        for (MarketRegion region : MarketRegion.values()) {
            if (region.name().equalsIgnoreCase(text) || region.label().equalsIgnoreCase(text)) return region(region);
        }
        if (lower.startsWith("asien") || lower.contains("pazifik") || lower.equals("asia") || lower.equals("fernost")) {
            return region(MarketRegion.ASIA_PACIFIC);
        }
        if (lower.equals("amerika") || lower.equals("americas") || lower.equals("nordamerika") || lower.equals("südamerika")
                || lower.equals("lateinamerika")) {
            Place all = region(MarketRegion.AMERICAS);
            if (lower.equals("amerika") || lower.equals("americas")) return all;
            Set<String> part = new LinkedHashSet<>(all.codes());
            if (lower.equals("nordamerika")) part.retainAll(Set.of("US", "CA", "MX"));
            else part.removeAll(Set.of("US", "CA"));
            return new Place(text, part, true);
        }
        if (lower.equals("europa") || lower.equals("europe") || lower.equals("afrika") || lower.equals("africa")
                || lower.equals("nahost") || lower.equals("naher osten")) {
            return region(MarketRegion.EUROPE_AFRICA);
        }
        String upper = text.toUpperCase(Locale.ROOT);
        if (byCode.containsKey(upper)) return new Place(byCode.get(upper).name(), Set.of(upper), true);
        for (Country country : byCode.values()) {
            if (country.name().equalsIgnoreCase(text)) return new Place(country.name(), Set.of(country.code()), true);
        }
        // "Euroraum", "USA", "britisch": the names headlines use, the euro area spread over its members.
        Set<String> named = new LinkedHashSet<>(places.countries(text));
        if (named.isEmpty() && upper.length() == 2) named.addAll(places.tagged(List.of(upper)));
        if (named.isEmpty()) return new Place(text, Set.of(), false);
        return new Place(named.size() == 1 ? name(named.iterator().next()) : text, named, true);
    }

    private Place region(MarketRegion region) {
        Set<String> codes = new LinkedHashSet<>();
        for (Country country : in(region)) codes.add(country.code());
        return new Place(region.label(), codes, true);
    }
}
