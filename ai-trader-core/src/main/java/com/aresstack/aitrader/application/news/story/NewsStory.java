package com.aresstack.aitrader.application.news.story;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One event with everything that was reported about it: one row of the news, however many publishers wrote it down.
 *
 * @param id          id of its first report; a later look at the same reports gives the same id
 * @param reports     every report, earliest first
 * @param lead        the report whose title stands for the story
 * @param time        when it became known: the first exact time among its reports
 * @param label       what it is about in one word, e.g. "Zahlen", "Übernahme", "Zinsen"; empty when nothing tells
 * @param rumour      true when it only passes on what somebody is said to know or plan
 * @param themes      the themes it can be filtered by
 * @param countries   ISO codes of the countries it concerns
 * @param companies   ISINs of the companies it concerns, those named in the headline first
 * @param instruments ids of all securities the broker tagged one of its reports with
 * @param weight      how much it matters; from {@link StoryWeight#IMPORTANT} on it counts as important
 * @param reasons     why it matters, in words for the user
 */
public record NewsStory(String id, List<NewsReport> reports, NewsReport lead, Instant time, String label, boolean rumour, Set<String> themes,
                        Set<String> countries, List<String> companies, Set<String> instruments, int weight, List<String> reasons) {
    public NewsStory {
        reports = List.copyOf(reports);
        label = label == null ? "" : label;
        themes = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(themes));
        countries = Set.copyOf(countries);
        companies = List.copyOf(companies);
        instruments = Set.copyOf(instruments);
        reasons = List.copyOf(reasons);
    }

    /** The headline as its publisher wrote it, without the agency's label in front. */
    public String title() {
        return HeadlineReader.plain(lead.title());
    }

    /** The parts of the world it concerns. */
    public Set<StoryRegion> regions() {
        return StoryRegion.of(countries);
    }

    public boolean important() {
        return weight >= StoryWeight.IMPORTANT;
    }

    /** When this program saw the first report of it. */
    public Instant seen() {
        return reports.stream().map(NewsReport::seen).min(Instant::compareTo).orElse(time);
    }

    /** The different publishers, in the order they reported. */
    public List<String> publishers() {
        Set<String> names = new LinkedHashSet<>();
        Set<String> known = new java.util.HashSet<>();
        for (NewsReport report : reports) {
            for (NewsReport.Carrier carrier : report.carriers()) {
                String name = carrier.publisher();
                if (!name.isEmpty() && known.add(name.toLowerCase(Locale.ROOT))) names.add(name);
            }
        }
        return List.copyOf(names);
    }

    /** What the sources say beyond the title: the longest such sentence, that of the leading report first. */
    public String teaser() {
        if (!lead.teaser().isEmpty()) return lead.teaser();
        return reports.stream().map(NewsReport::teaser).max(java.util.Comparator.comparingInt(String::length)).orElse("");
    }

    /** Whether one of its reports has this id. */
    public boolean holds(String reportId) {
        return id.equals(reportId) || reports.stream().anyMatch(report -> report.id().equals(reportId));
    }

    /** Whether it concerns the security with this id or ISIN. */
    public boolean concerns(String instrumentId, String isin) {
        if (isin != null && !isin.isBlank() && companies.contains(isin)) return true;
        if (instrumentId == null || instrumentId.isBlank()) return false;
        return companies.contains(instrumentId) || instruments.stream().anyMatch(id -> id.equalsIgnoreCase(instrumentId));
    }

    public boolean concernsAny(Collection<String> isins) {
        return companies.stream().anyMatch(isins::contains) || instruments.stream().anyMatch(isins::contains);
    }

    NewsStory with(int weight, List<String> reasons) {
        return new NewsStory(id, reports, lead, time, label, rumour, themes, countries, companies, instruments, weight, reasons);
    }
}
