package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The news of a period laid over the world: which headlines belong to which country. The globe colours a country
 * by how much is reported about it and lists its headlines when it is chosen.
 *
 * @param byCountry ISO code to the country's headlines, newest first
 * @param total     headlines of the period, placed or not
 * @param placed    headlines that name at least one country
 */
public record WorldNews(Map<String, List<NewsHeadline>> byCountry, int total, int placed) {
    private static final Comparator<NewsHeadline> NEWEST_FIRST = Comparator.comparing(
            (NewsHeadline headline) -> headline.time() == null ? Instant.MIN : headline.time()).reversed();

    public WorldNews {
        Map<String, List<NewsHeadline>> copy = new LinkedHashMap<>();
        byCountry.forEach((code, headlines) -> copy.put(code, List.copyOf(headlines)));
        byCountry = java.util.Collections.unmodifiableMap(copy);
    }

    public static WorldNews none() {
        return new WorldNews(Map.of(), 0, 0);
    }

    /**
     * @param since headlines older than this are left out; a headline without a time is kept, because the
     *              additional sources often give only a day
     */
    public static WorldNews of(List<NewsHeadline> headlines, HeadlinePlaces places, Instant since) {
        return of(headlines, places, since, null);
    }

    /**
     * The news of the period between two moments, for looking at the world as it was.
     *
     * @param until headlines newer than this are left out; null for no upper bound. A headline without a time
     *              is kept only without an upper bound, because nobody knows whether it was out by then.
     */
    public static WorldNews of(List<NewsHeadline> headlines, HeadlinePlaces places, Instant since, Instant until) {
        Map<String, List<NewsHeadline>> byCountry = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        int total = 0;
        int placed = 0;
        for (NewsHeadline headline : headlines) {
            if (headline.time() != null && since != null && headline.time().isBefore(since)) continue;
            if (until != null && (headline.time() == null || headline.time().isAfter(until))) continue;
            if (!seen.add(headline.id())) continue;
            total++;
            Set<String> countries = countries(headline, places);
            if (countries.isEmpty()) continue;
            placed++;
            for (String code : countries) byCountry.computeIfAbsent(code, key -> new ArrayList<>()).add(headline);
        }
        byCountry.values().forEach(list -> list.sort(NEWEST_FIRST));
        return new WorldNews(byCountry, total, placed);
    }

    /**
     * The countries a headline belongs to. The publisher places a headline too: a Federal Reserve release is about
     * the United States even when its title only says "Agencies issue final rule".
     */
    public static Set<String> countries(NewsHeadline headline, HeadlinePlaces places) {
        Set<String> countries = places.countries(headline.headline());
        countries.addAll(places.countries(headline.source()));
        countries.addAll(places.tagged(headline.countryIds()));
        return countries;
    }

    /** The country's headlines, newest first; empty when nothing is reported about it. */
    public List<NewsHeadline> of(String countryCode) {
        return byCountry.getOrDefault(countryCode, List.of());
    }

    public int count(String countryCode) {
        return of(countryCode).size();
    }

    /** The number of headlines of the country with the most, 0 when nothing is placed. */
    public int most() {
        return byCountry.values().stream().mapToInt(List::size).max().orElse(0);
    }
}
