package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.domain.events.EventKind;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The dates of a period laid over the world: which country publishes a figure, whose central bank decides, who votes.
 * Company dates are not placed, because the calendar knows a company by its ticker and not by where it sits.
 *
 * @param byCountry ISO code to the country's dates, earliest first
 * @param total     dates of the period, placed or not
 */
public record WorldEvents(Map<String, List<CalendarEntry>> byCountry, int total) {
    /** The dates that belong to a country rather than to a company. */
    public static final Set<EventKind> KINDS = Set.of(EventKind.ECONOMIC_RELEASE, EventKind.CENTRAL_BANK, EventKind.POLITICS);

    private static final Comparator<CalendarEntry> EARLIEST_FIRST = Comparator
            .comparing((CalendarEntry entry) -> entry.timing().date())
            .thenComparing(entry -> entry.timing().exactTime(), Comparator.nullsLast(Comparator.naturalOrder()));

    public WorldEvents {
        Map<String, List<CalendarEntry>> copy = new LinkedHashMap<>();
        byCountry.forEach((code, entries) -> copy.put(code, List.copyOf(entries)));
        byCountry = java.util.Collections.unmodifiableMap(copy);
    }

    public static WorldEvents none() {
        return new WorldEvents(Map.of(), 0);
    }

    /**
     * @param entries calendar entries of any kind and day
     * @param from    first day counted
     * @param to      last day counted
     */
    public static WorldEvents of(List<CalendarEntry> entries, HeadlinePlaces places, LocalDate from, LocalDate to) {
        Map<String, List<CalendarEntry>> byCountry = new LinkedHashMap<>();
        int total = 0;
        for (CalendarEntry entry : entries) {
            if (!KINDS.contains(entry.kind()) || !entry.timing().dated()) continue;
            LocalDate day = entry.timing().date();
            if (day.isBefore(from) || day.isAfter(to)) continue;
            total++;
            for (String code : countries(entry, places)) byCountry.computeIfAbsent(code, key -> new ArrayList<>()).add(entry);
        }
        byCountry.values().forEach(list -> list.sort(EARLIEST_FIRST));
        return new WorldEvents(byCountry, total);
    }

    /** The same from dates whose countries are known already. */
    public static WorldEvents of(List<WorldSituation.Release> releases) {
        Map<String, List<CalendarEntry>> byCountry = new LinkedHashMap<>();
        for (WorldSituation.Release release : releases) {
            for (String code : release.countries()) byCountry.computeIfAbsent(code, key -> new ArrayList<>()).add(release.entry());
        }
        byCountry.values().forEach(list -> list.sort(EARLIEST_FIRST));
        return new WorldEvents(byCountry, releases.size());
    }

    /** The countries a date belongs to. Sources name the country as a code ("US"), an abbreviation ("USA") or in words. */
    public static Set<String> countries(CalendarEntry entry, HeadlinePlaces places) {
        String country = entry.subject().country();
        Set<String> codes = places.tagged(List.of(country));
        return codes.isEmpty() ? places.countries(country) : codes;
    }

    /** The country's dates, earliest first; empty when there are none in the period. */
    public List<CalendarEntry> of(String countryCode) {
        return byCountry.getOrDefault(countryCode, List.of());
    }

    public int count(String countryCode) {
        return of(countryCode).size();
    }

    /** The number of dates of the country with the most, 0 when nothing is placed. */
    public int most() {
        return byCountry.values().stream().mapToInt(List::size).max().orElse(0);
    }
}
