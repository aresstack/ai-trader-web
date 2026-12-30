package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.domain.events.EventKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The dates of a period laid over the world: which country publishes a figure, whose central bank decides, who votes.
 * They are the dates as the calendar shows them, one per release with all its figures, named in German. Company dates are
 * not placed, because the calendar knows a company by its ticker and not by where it sits.
 *
 * @param byCountry ISO code to the country's dates, earliest first
 * @param total     dates of the period, placed or not
 */
public record WorldEvents(Map<String, List<CalendarItem>> byCountry, int total) {
    /** The dates that belong to a country rather than to a company. */
    public static final Set<EventKind> KINDS = Set.of(EventKind.ECONOMIC_RELEASE, EventKind.CENTRAL_BANK, EventKind.POLITICS);

    public WorldEvents {
        Map<String, List<CalendarItem>> copy = new LinkedHashMap<>();
        byCountry.forEach((code, items) -> copy.put(code, List.copyOf(items)));
        byCountry = Collections.unmodifiableMap(copy);
    }

    public static WorldEvents none() {
        return new WorldEvents(Map.of(), 0);
    }

    public static WorldEvents of(List<WorldSituation.Release> releases) {
        Map<String, Set<String>> countries = new HashMap<>();
        for (WorldSituation.Release release : releases) countries.put(release.entry().id(), release.countries());
        List<CalendarItem> items = new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(releases.stream().map(WorldSituation.Release::entry).toList());
        Map<String, List<CalendarItem>> byCountry = new LinkedHashMap<>();
        for (CalendarItem item : items) {
            Set<String> codes = new TreeSet<>();
            for (CalendarEntry entry : item.entries()) codes.addAll(countries.getOrDefault(entry.id(), Set.of()));
            for (String code : codes) byCountry.computeIfAbsent(code, any -> new ArrayList<>()).add(item);
        }
        return new WorldEvents(byCountry, items.size());
    }

    /** The countries a date belongs to. Sources name the country as a code ("US"), an abbreviation ("USA") or in words. */
    public static Set<String> countries(CalendarEntry entry, HeadlinePlaces places) {
        String country = entry.subject().country();
        Set<String> codes = places.tagged(List.of(country));
        return codes.isEmpty() ? places.countries(country) : codes;
    }

    /** The country's dates, earliest first; empty when there are none in the period. */
    public List<CalendarItem> of(String countryCode) {
        return byCountry.getOrDefault(countryCode, List.of());
    }

    /** The country's dates that count most, at most so many, earliest first. */
    public List<CalendarItem> foremost(String countryCode, int most) {
        return of(countryCode).stream().sorted(CalendarItems.BY_IMPORTANCE).limit(most).sorted(CalendarItems.BY_TIME).toList();
    }

    public int count(String countryCode) {
        return of(countryCode).size();
    }

    /** The number of dates of the country with the most, 0 when nothing is placed. */
    public int most() {
        return byCountry.values().stream().mapToInt(List::size).max().orElse(0);
    }
}
