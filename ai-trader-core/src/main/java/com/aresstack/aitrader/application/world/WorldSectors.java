package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.MarketMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The sectors laid over the world as layers: how many of the known companies of a country belong to which
 * sector. The globe shows either every country in the colour of its strongest sector, or one sector alone and
 * how strongly each country takes part in it.
 *
 * <p>The numbers count companies, not their size: a company is one that is a member of at least one collected
 * index, its country is the one its ISIN names, and its sectors are those of the sector indexes it belongs to.
 * A country with few listed companies in the collected indexes therefore looks weaker than it is, and a company
 * that is listed through a holding in another country counts there.</p>
 *
 * @param byCountry ISO code to sector to number of companies
 * @param companies ISO code to number of companies that have at least one sector
 */
public record WorldSectors(Map<String, Map<String, Integer>> byCountry, Map<String, Integer> companies) {
    /**
     * One sector of a country.
     *
     * @param count companies of the country in this sector
     * @param share their part of the country's companies with a sector, 0 to 1
     */
    public record Part(String sector, int count, double share) {
    }

    public WorldSectors {
        Map<String, Map<String, Integer>> copy = new LinkedHashMap<>();
        byCountry.forEach((code, sectors) -> copy.put(code, java.util.Collections.unmodifiableMap(new LinkedHashMap<>(sectors))));
        byCountry = java.util.Collections.unmodifiableMap(copy);
        companies = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(companies));
    }

    public static WorldSectors none() {
        return new WorldSectors(Map.of(), Map.of());
    }

    public static WorldSectors of(MarketMap map) {
        return of(map == null ? List.of() : map.companies());
    }

    /** A company without a country or without a sector is left out: it cannot be placed in a layer. */
    public static WorldSectors of(List<MarketMap.Company> all) {
        Map<String, Map<String, Integer>> byCountry = new LinkedHashMap<>();
        Map<String, Integer> companies = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (MarketMap.Company company : all) {
            if (company.country() == null || company.sectors().isEmpty() || !seen.add(company.isin())) continue;
            String code = company.country().code();
            companies.merge(code, 1, Integer::sum);
            Map<String, Integer> sectors = byCountry.computeIfAbsent(code, key -> new LinkedHashMap<>());
            for (String sector : new HashSet<>(company.sectors())) sectors.merge(sector, 1, Integer::sum);
        }
        return new WorldSectors(byCountry, companies);
    }

    public boolean isEmpty() {
        return byCountry.isEmpty();
    }

    /** All sectors, the one with the most companies worldwide first; equal ones by name. */
    public List<String> sectors() {
        Map<String, Integer> totals = new LinkedHashMap<>();
        byCountry.values().forEach(sectors -> sectors.forEach((sector, count) -> totals.merge(sector, count, Integer::sum)));
        List<String> names = new ArrayList<>(totals.keySet());
        names.sort(Comparator.comparing((String name) -> -totals.get(name)).thenComparing(Comparator.naturalOrder()));
        return names;
    }

    /** Companies of the country in the sector. */
    public int count(String country, String sector) {
        return byCountry.getOrDefault(country, Map.of()).getOrDefault(sector, 0);
    }

    /** The sectors of a country, the strongest first; equal ones by name. */
    public List<Part> of(String country) {
        int all = companies.getOrDefault(country, 0);
        List<Part> parts = new ArrayList<>();
        byCountry.getOrDefault(country, Map.of()).forEach((sector, count) ->
                parts.add(new Part(sector, count, all == 0 ? 0 : count / (double) all)));
        parts.sort(Comparator.comparing((Part part) -> -part.count()).thenComparing(Part::sector));
        return parts;
    }

    /** The strongest sector of a country; empty for a country without companies. */
    public Optional<Part> strongest(String country) {
        return of(country).stream().findFirst();
    }

    /**
     * How strongly a country takes part in a sector, 0 to 1: its companies in the sector against the country with
     * the most. Counts, not shares of the country: a layer shows where a sector sits in the world, and one
     * mining company in a country with two listed companies is not a mining nation.
     */
    public double strength(String country, String sector) {
        int most = 0;
        for (Map<String, Integer> sectors : byCountry.values()) most = Math.max(most, sectors.getOrDefault(sector, 0));
        return most == 0 ? 0 : count(country, sector) / (double) most;
    }

    /** The countries that take part in a sector, the one with the most companies first. */
    public List<String> countries(String sector) {
        List<String> codes = new ArrayList<>();
        byCountry.forEach((code, sectors) -> {
            if (sectors.getOrDefault(sector, 0) > 0) codes.add(code);
        });
        codes.sort(Comparator.comparing((String code) -> -count(code, sector)).thenComparing(Comparator.naturalOrder()));
        return codes;
    }
}
