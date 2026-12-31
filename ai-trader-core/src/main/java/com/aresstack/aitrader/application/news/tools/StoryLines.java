package com.aresstack.aitrader.application.news.tools;

import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsReport.Place;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryTimes;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Writes stories down for somebody who only reads text, such as an advisor: what a row of the window says, in one line. */
final class StoryLines {
    private static final int PUBLISHERS = 3, SECURITIES = 4, REPORTS = 8, TEASER = 300;
    private static final String BELOW = "\n    ";

    private final NewsDesk desk;
    private final NewsTools.Prices prices;
    private final StoryCodes codes;

    StoryLines(NewsDesk desk, NewsTools.Prices prices, StoryCodes codes) {
        this.desk = desk;
        this.prices = prices;
        this.codes = codes;
    }

    /**
     * One story: its short name, when and where it was reported, what happened, whom it concerns and why it matters; below
     * it the words of a foreign headline and the sentence a source adds.
     *
     * @param focus the security somebody asked about; {@link Focus#none()} for none
     * @param marks what else is to be said about it
     */
    String row(NewsStory story, Focus focus, List<String> marks) {
        List<String> parts = new ArrayList<>();
        parts.add("[" + codes.tell(story) + "] " + when(story.time(), story.lead().precision()));
        if (!story.publishers().isEmpty()) parts.add(some(story.publishers(), PUBLISHERS));
        parts.add(desk.headline(story));
        String kind = kind(story);
        if (!kind.isEmpty()) parts.add(kind);
        String securities = securities(story, focus);
        if (!securities.isEmpty()) parts.add("betrifft " + securities);
        if (story.important()) parts.add("wichtig" + (story.reasons().isEmpty() ? "" : ": " + String.join(", ", story.reasons())));
        if (doubtful(story, focus)) parts.add("Zuordnung unsicher: nur über den Firmennamen gefunden, kann ein anderes Unternehmen meinen");
        parts.addAll(marks);
        String teaser = story.teaser().replaceAll("\\s+", " ").strip();
        return String.join(" | ", parts) + (desk.headline(story).equals(story.title()) ? "" : BELOW + "Im Original: " + story.title())
                + (teaser.isEmpty() ? "" : BELOW + "Anriss: " + cut(teaser, TEASER));
    }

    /** Every report of the story on a line of its own, with who published it and where it can be read. */
    String reports(NewsStory story) {
        List<String> lines = new ArrayList<>();
        for (NewsReport report : story.reports()) {
            for (Place place : report.places()) {
                lines.add("- " + when(report.time(), report.precision()) + (place.publisher().isEmpty() ? "" : " | " + place.publisher())
                        + " | " + HeadlineReader.plain(report.title()) + (place.url().isEmpty() ? "" : " | " + place.url()));
            }
        }
        int more = lines.size() - REPORTS;
        return String.join("\n", lines.subList(0, Math.min(REPORTS, lines.size()))) + (more > 0 ? "\n- und " + more + " weitere" : "");
    }

    private String when(Instant time, NewsTimePrecision precision) {
        return (precision == NewsTimePrecision.OBSERVED ? "zuerst gesehen " : "") + StoryTimes.full(time, precision, desk.clock().instant(), desk.zone());
    }

    private static String kind(NewsStory story) {
        List<String> words = new ArrayList<>();
        if (!story.label().isEmpty()) words.add(story.label());
        if (story.mandatory()) words.add("Pflichtmitteilung");
        if (story.rumour()) words.add("Gerücht");
        return String.join(", ", words);
    }

    /** Whom it concerns, the security somebody asked about first, each with what its price made of the story as far as that is known. */
    private String securities(NewsStory story, Focus focus) {
        Map<String, String> names = new LinkedHashMap<>();
        if (focus.set() && focus.holds(story)) names.put(focus.isin().isEmpty() ? focus.instrumentId() : focus.isin(), focus.label());
        for (String isin : story.companies()) names.putIfAbsent(isin, desk.name(isin).orElse(isin));
        List<String> told = new ArrayList<>();
        names.forEach((isin, name) -> told.add(name + (told.size() < SECURITIES
                ? prices.after(story, isin).map(move -> " (" + move + ")").orElse("") : "")));
        return some(told, SECURITIES);
    }

    /** Whether nothing but a source that looks for a company by its name ties the story to the security. */
    private boolean doubtful(NewsStory story, Focus focus) {
        return !focus.isin().isEmpty() && story.reports().stream().noneMatch(report -> {
            List<NewsLink> links = report.links().stream().filter(link -> link.scope() == NewsScope.COMPANY).toList();
            return links.isEmpty() || links.stream().anyMatch(NewsLink::certain) || report.atBroker().isPresent()
                    || desk.companies().named(HeadlineReader.plain(report.title())).contains(focus.isin());
        });
    }

    private static String some(List<String> all, int most) {
        return String.join(", ", all.subList(0, Math.min(most, all.size()))) + (all.size() > most ? " und " + (all.size() - most) + " weitere" : "");
    }

    static String cut(String text, int most) {
        return text.length() <= most ? text : text.substring(0, most).stripTrailing() + " …";
    }
}
