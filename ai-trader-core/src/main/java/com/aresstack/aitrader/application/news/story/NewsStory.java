package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.news.NewsMerger;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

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
 * @param subjects    ISINs or ids of the securities it is about itself: named in a headline, or the only ones a report is tagged with
 * @param instruments ids or ISINs of all securities a source relates one of its reports to
 * @param weight      how much it matters; from {@link StoryWeight#IMPORTANT} on it counts as important
 * @param reasons     why it matters, in words for the user
 */
public record NewsStory(String id, List<NewsReport> reports, NewsReport lead, Instant time, String label, boolean rumour, Set<String> themes,
                        Set<String> countries, List<String> companies, Set<String> subjects, Set<String> instruments, int weight, List<String> reasons) {
    /** The category of the broker's site for notices a company has to publish at once. */
    private static final String NOTICES = "Adhoc";

    public NewsStory {
        reports = List.copyOf(reports);
        label = label == null ? "" : label;
        themes = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(themes));
        countries = Set.copyOf(countries);
        companies = List.copyOf(companies);
        subjects = Set.copyOf(subjects);
        instruments = Set.copyOf(instruments);
        reasons = List.copyOf(reasons);
    }

    /** Whether one of its reports is a notice the company had to publish at once. */
    public boolean mandatory() {
        return reports.stream().anyMatch(report -> NewsRanking.mandatory(report.title()) || report.categories().contains(NOTICES));
    }

    /** The categories the broker's site files its reports under, in its words. */
    public List<String> categories() {
        return reports.stream().flatMap(report -> report.categories().stream()).distinct().toList();
    }

    /** The short name of its first report, see {@link NewsReport#code}. */
    public String code() {
        return reports.getFirst().code();
    }

    /** The headline as its publisher wrote it, without the agency's label in front. */
    public String title() {
        return HeadlineReader.plain(lead.title());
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
        // The broker's public pages do not say which agency wrote a report.
        if (names.isEmpty() && reports.stream().anyMatch(NewsReport::fromPages)) return List.of(NewsMerger.COMDIRECT);
        return List.copyOf(names);
    }

    /** Where it can be read in the browser: where the leading report stands, otherwise at the first other place with an address. */
    public java.util.Optional<NewsReport.Place> page() {
        return lead.page().or(() -> reports.stream().flatMap(report -> report.page().stream()).findFirst());
    }

    /** What the sources say beyond the title: that of the leading report, otherwise the longest; empty when they only repeat the title. */
    public String teaser() {
        return Stream.concat(Stream.of(lead.teaser()), reports.stream().map(NewsReport::teaser).sorted(Comparator.comparingInt(String::length).reversed()))
                .filter(this::tellsMore).findFirst().orElse("");
    }

    private boolean tellsMore(String teaser) {
        return !teaser.isBlank() && !HeadlineReader.plain(teaser).equalsIgnoreCase(title());
    }

    /** Whether one of its reports has this id. */
    public boolean holds(String reportId) {
        return id.equals(reportId) || reports.stream().anyMatch(report -> report.id().equals(reportId));
    }

    /** The subscriptions that brought one of its reports, see {@link NewsReport#orders}. */
    public Set<String> orders() {
        Set<String> orders = new LinkedHashSet<>();
        for (NewsReport report : reports) orders.addAll(report.orders());
        return orders;
    }

    /** Whether it concerns the security with this id or ISIN. */
    public boolean concerns(String instrumentId, String isin) {
        return in(companies, instrumentId, isin) || in(instruments, instrumentId, isin);
    }

    /** Whether it is about this security itself and does not only mention it beside others. */
    public boolean about(String instrumentId, String isin) {
        return in(subjects, instrumentId, isin);
    }

    private static boolean in(Collection<String> securities, String instrumentId, String isin) {
        return securities.stream().anyMatch(id -> !id.isBlank() && (id.equalsIgnoreCase(instrumentId) || id.equalsIgnoreCase(isin)));
    }

    public boolean concernsAny(Collection<String> isins) {
        return companies.stream().anyMatch(isins::contains) || instruments.stream().anyMatch(isins::contains);
    }

    NewsStory with(int weight, List<String> reasons) {
        return new NewsStory(id, reports, lead, time, label, rumour, themes, countries, companies, subjects, instruments, weight, reasons);
    }
}
