package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.NewsCoverage;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import com.aresstack.aitrader.domain.NewsPeriod;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * UI-independent news filter of one news view: period, sources, countries/regions, free text and
 * optionally one instrument. Empty source or country sets mean "all". Headlines without the
 * respective metadata only pass a restricted set when it contains {@link #UNSPECIFIED}.
 *
 * @param instrumentId null for no instrument restriction
 */
public record NewsFilter(NewsPeriod period, Set<String> sources, Set<String> countries, String text,
                         String instrumentId) {
    /** Selectable value for headlines the provider sent without source or country. */
    public static final String UNSPECIFIED = "";

    public NewsFilter {
        period = period == null ? NewsPeriod.ALL : period;
        sources = sources == null ? Set.of() : Set.copyOf(sources);
        countries = countries == null ? Set.of() : Set.copyOf(countries);
        text = text == null ? "" : text.strip();
    }

    public static NewsFilter all() {
        return new NewsFilter(NewsPeriod.ALL, Set.of(), Set.of(), "", null);
    }

    public NewsFilter withPeriod(NewsPeriod value) {
        return new NewsFilter(value, sources, countries, text, instrumentId);
    }

    public NewsFilter withSources(Set<String> value) {
        return new NewsFilter(period, value, countries, text, instrumentId);
    }

    public NewsFilter withCountries(Set<String> value) {
        return new NewsFilter(period, sources, value, text, instrumentId);
    }

    public NewsFilter withText(String value) {
        return new NewsFilter(period, sources, countries, value, instrumentId);
    }

    public NewsFilter withInstrument(String value) {
        return new NewsFilter(period, sources, countries, text, value);
    }

    /** Apply to everything the provider delivered and report coverage and metadata gaps. */
    public NewsSelection apply(List<NewsHeadline> headlines, NewsHistoryMode mode, Instant now, ZoneId zone) {
        List<NewsHeadline> all = headlines == null ? List.of() : List.copyOf(headlines);
        Instant start = period.start(now, zone).orElse(null);
        String query = text.toLowerCase(Locale.ROOT);
        List<NewsHeadline> matches = all.stream().filter(item -> matches(item, start, query)).toList();
        int withoutSource = (int) all.stream().filter(item -> item.source().isBlank()).count();
        int withoutCountry = (int) all.stream().filter(item -> item.countryIds().isEmpty()).count();
        boolean untagged = instrumentId != null && !all.isEmpty()
                && all.stream().allMatch(item -> item.instrumentIds().isEmpty());
        return new NewsSelection(matches, NewsCoverage.of(all, mode), start, facet(all, true), facet(all, false),
                withoutSource, withoutCountry, untagged);
    }

    private boolean matches(NewsHeadline item, Instant start, String query) {
        if (start != null && item.time().isBefore(start)) return false;
        if (instrumentId != null && !item.mentions(instrumentId)) return false;
        if (!sources.isEmpty() && !sources.contains(item.source().isBlank() ? UNSPECIFIED : item.source())) return false;
        if (!countries.isEmpty() && (item.countryIds().isEmpty() ? !countries.contains(UNSPECIFIED)
                : item.countryIds().stream().noneMatch(countries::contains))) return false;
        return query.isEmpty() || item.headline().toLowerCase(Locale.ROOT).contains(query)
                || item.source().toLowerCase(Locale.ROOT).contains(query);
    }

    private static List<String> facet(List<NewsHeadline> headlines, boolean source) {
        TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (NewsHeadline item : headlines) {
            if (source) {
                if (!item.source().isBlank()) values.add(item.source());
            } else {
                item.countryIds().stream().filter(id -> !id.isBlank()).forEach(values::add);
            }
        }
        return List.copyOf(values);
    }
}
