package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.news.NewsInGerman;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Everything a story can be found by: what its row and its reports say, a foreign headline also in German, and its
 * companies by name and ISIN, also where a headline calls them differently or not at all.
 */
public final class StoryText {
    private final NewsInGerman german;
    private final Function<String, Set<String>> named;
    private final Function<String, Optional<String>> names;

    /**
     * @param german    German versions of foreign headlines, so a German word finds an English story
     * @param companies the companies headlines name
     * @param names     what the user calls the security with an ISIN; empty for one nobody has a name for
     */
    public StoryText(NewsInGerman german, Companies companies, Function<String, Optional<String>> names) {
        this(german, companies::named, isin -> names.apply(isin).or(() -> companies.find(isin).map(Company::name)));
    }

    private StoryText(NewsInGerman german, Function<String, Set<String>> named, Function<String, Optional<String>> names) {
        this.german = german;
        this.named = named;
        this.names = names;
    }

    /** Only what is written, without the names of the companies. */
    public static StoryText written(NewsInGerman german) {
        return new StoryText(german, text -> Set.of(), isin -> Optional.empty());
    }

    SearchWords words(String typed) {
        return SearchWords.of(typed, named);
    }

    /** The German version of a foreign headline; empty when there is none. */
    Optional<String> german(String title) {
        return german.headline(title);
    }

    /** What a story says, as {@link SearchWords#plain} writes it. */
    String of(NewsStory story) {
        StringBuilder said = new StringBuilder(story.label()).append(' ').append(String.join(" ", story.publishers()));
        for (NewsReport report : story.reports()) add(said, report);
        add(said, story.companies());
        return SearchWords.plain(said.toString());
    }

    /**
     * What a single report says, before anybody made a story of it.
     *
     * @param companies ISINs of the companies it is about
     */
    String of(NewsReport report, Collection<String> companies) {
        StringBuilder said = new StringBuilder();
        for (NewsReport.Carrier carrier : report.carriers()) said.append(carrier.publisher()).append(' ');
        add(said, report);
        add(said, companies);
        return SearchWords.plain(said.toString());
    }

    private void add(StringBuilder said, NewsReport report) {
        said.append(' ').append(report.title()).append(' ').append(report.teaser());
        german(report.title()).ifPresent(title -> said.append(' ').append(title));
    }

    private void add(StringBuilder said, Collection<String> companies) {
        for (String isin : companies) {
            said.append(' ').append(isin);
            names.apply(isin).ifPresent(name -> said.append(' ').append(name));
        }
    }
}
