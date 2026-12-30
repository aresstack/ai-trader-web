package com.aresstack.aitrader.application.news.story;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The same report read at two places: in a feed, and on the broker's public pages, which say less about it. */
final class Twins {
    /** Two reports with the same title are the same report when they are no further apart than this. */
    static final Duration APART = Duration.ofHours(2);

    private final Map<String, List<NewsReport>> titles = new HashMap<>();

    /** @param reports those a page may have a twin among; the ones that are known from pages only do not count */
    Twins(Collection<NewsReport> reports) {
        for (NewsReport report : reports) if (!report.fromPages()) titles.computeIfAbsent(plain(report), key -> new ArrayList<>(1)).add(report);
    }

    /** The same report from a source that says more about it than the page this one was read on. */
    Optional<NewsReport> of(NewsReport page) {
        return titles.getOrDefault(plain(page), List.of()).stream().filter(other -> apart(page, other).compareTo(APART) <= 0)
                .min(Comparator.comparing(other -> apart(page, other)));
    }

    /**
     * Adds every report that is known from pages only to its twin, whose text can be read here.
     *
     * @param reports by their ids
     * @return the reports that took one in
     */
    static List<NewsReport> fold(Map<String, NewsReport> reports) {
        List<NewsReport> alone = reports.values().stream().filter(NewsReport::fromPages).toList();
        if (alone.isEmpty()) return List.of();
        Twins known = new Twins(reports.values());
        List<NewsReport> changed = new ArrayList<>();
        for (NewsReport page : alone) {
            known.of(page).ifPresent(twin -> {
                reports.remove(page.id());
                // Another page may have added to it a moment ago.
                reports.put(twin.id(), reports.get(twin.id()).also(page));
                changed.add(twin);
            });
        }
        return changed;
    }

    private static String plain(NewsReport report) {
        return HeadlineReader.plain(report.title()).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", "");
    }

    private static Duration apart(NewsReport one, NewsReport other) {
        return Duration.between(one.time(), other.time()).abs();
    }
}
