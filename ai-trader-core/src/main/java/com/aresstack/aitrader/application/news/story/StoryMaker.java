package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.NewsRanking.Topic;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.news.HeadlineLanguage;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** Makes the stories out of the reports. Not for two threads at once: it remembers what it read out of each title. */
final class StoryMaker {
    /** A report tagged with more securities than this is an overview; its tags do not say what it is about. */
    private static final int FEW_TAGS = 5;
    /** Up to so many tags a report whose title names nobody is about each of them. */
    private static final int SOLE_TAGS = 2;
    private static final int REMEMBERED = 40_000;
    /** The category of the broker's site its editors choose the headlines of. */
    private static final String TOP_NEWS = "Top News";

    /** The filter's words for what is reported about companies; the themes of the world situation follow them. */
    static final String FIGURES = "Zahlen und Prognosen";
    static final String TAKEOVERS = "Übernahmen";
    static final String ANALYSTS = "Analysten";
    static final String AUTHORITIES = "Behörden und Gerichte";
    static final String BUSINESS = "Unternehmen";
    static final List<String> COMPANY_THEMES = List.of(FIGURES, TAKEOVERS, ANALYSTS, AUTHORITIES, BUSINESS);

    private record Key(String title, String publisher, List<String> countries) {
    }

    private final HeadlineReader reader;
    private final UnaryOperator<String> isins;
    private final Map<Key, HeadlineTraits> read = new HashMap<>();

    /** @param isins ISIN of the security behind an id a source tags; empty when there is none */
    StoryMaker(HeadlineReader reader, UnaryOperator<String> isins) {
        this.reader = reader;
        this.isins = isins;
    }

    /**
     * @param german the German version of a foreign title as far as there is one
     * @param stakes the user's shares by ISIN
     * @param moves  how far the price went on the first trading day after a story, in percent, as far as it is known
     * @return newest first
     */
    List<NewsStory> stories(Collection<NewsReport> reports, Function<String, Optional<String>> german, Map<String, StoryWeight.Stake> stakes,
                            Function<NewsStory, Optional<Double>> moves) {
        if (read.size() > REMEMBERED) read.clear();
        List<StoryBundler.Item> items = new ArrayList<>(reports.size());
        for (NewsReport report : reports) items.add(item(report, german));
        List<NewsStory> stories = new ArrayList<>();
        for (StoryBundler.Group group : StoryBundler.bundle(items, reader)) stories.add(story(group, stakes, moves));
        stories.sort(Comparator.comparing(NewsStory::time).reversed().thenComparing(NewsStory::id));
        return stories;
    }

    private StoryBundler.Item item(NewsReport report, Function<String, Optional<String>> german) {
        HeadlineTraits traits = traits(report.title(), report);
        HeadlineTraits translated = german.apply(report.title()).map(title -> traits(title, report)).orElse(null);
        Set<String> companies = new LinkedHashSet<>(traits.companies());
        if (translated != null) companies.addAll(translated.companies());
        if (companies.isEmpty() && report.instruments().size() <= SOLE_TAGS) companies.addAll(tagged(report));
        return new StoryBundler.Item(report, traits, translated, companies);
    }

    private HeadlineTraits traits(String title, NewsReport report) {
        return read.computeIfAbsent(new Key(title, report.publisher(), report.countries()), key -> reader.read(key.title(), key.publisher(), key.countries()));
    }

    private List<String> tagged(NewsReport report) {
        return report.instruments().stream().map(isins).filter(Objects::nonNull).filter(isin -> !isin.isBlank()).distinct().toList();
    }

    /** ISINs of the companies a report may be about: named in its title or tagged by a source. A quick look, without reading the title in full. */
    Set<String> companies(NewsReport report) {
        Set<String> found = new LinkedHashSet<>(reader.companies().named(HeadlineReader.plain(report.title())));
        found.addAll(tagged(report));
        report.links().stream().filter(link -> link.scope() == NewsScope.COMPANY && Isin.valid(link.key())).map(NewsLink::key).forEach(found::add);
        return found;
    }

    /** Every label a story can have. */
    List<String> labels() {
        List<String> labels = new ArrayList<>(reader.themes().world());
        for (Topic topic : Topic.values()) labels.add(topic.label());
        return labels;
    }

    /** The labels a story of this report may get. */
    Set<String> labels(NewsReport report, Function<String, Optional<String>> german) {
        StoryBundler.Item item = item(report, german);
        Set<String> labels = new LinkedHashSet<>(item.traits.themes());
        if (item.topic() != null) labels.add(item.topic().label());
        return labels;
    }

    private NewsStory story(StoryBundler.Group group, Map<String, StoryWeight.Stake> stakes, Function<NewsStory, Optional<Double>> moves) {
        List<StoryBundler.Item> items = group.items;
        Topic topic = items.stream().filter(item -> !item.traits.routine()).map(StoryBundler.Item::topic).filter(Objects::nonNull).min(Comparator.naturalOrder())
                .orElseGet(() -> items.stream().map(StoryBundler.Item::topic).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null));
        Set<String> world = new LinkedHashSet<>();
        items.forEach(item -> world.addAll(item.traits.themes()));
        StoryBundler.Item lead = lead(items, topic);

        Set<String> companies = new LinkedHashSet<>(lead.companies);
        items.forEach(item -> companies.addAll(item.companies));
        Set<String> instruments = new HashSet<>();
        Set<String> subjects = new HashSet<>();
        for (StoryBundler.Item item : items) {
            instruments.addAll(item.report.instruments());
            item.report.links().stream().filter(link -> link.scope() == NewsScope.COMPANY && Isin.valid(link.key())).map(NewsLink::key).forEach(instruments::add);
            if (item.report.instruments().size() <= FEW_TAGS) companies.addAll(tagged(item.report));
            subjects.addAll(item.companies);
            // Nothing named and one or two tags: these are what it is about, also where a tag stands for no company, e.g. gold.
            if (item.traits.companies().isEmpty() && item.report.instruments().size() <= SOLE_TAGS) subjects.addAll(item.report.instruments());
        }
        List<Company> known = companies.stream().map(reader.companies()::find).flatMap(Optional::stream).toList();

        // "Prognose" in a headline of the central bank is no company's forecast.
        boolean aboutCompany = topic != null && (!companies.isEmpty() || world.isEmpty());
        String theme = world.stream().max(Comparator.comparingInt(StoryWeight::of)).orElse("");
        String label = aboutCompany ? topic.label() : theme;
        Set<String> themes = new LinkedHashSet<>();
        if (aboutCompany) themes.add(themeOf(topic));
        else if (!companies.isEmpty()) themes.add(BUSINESS);
        themes.remove("");
        themes.addAll(world);
        items.stream().limit(1).flatMap(item -> item.companies.stream()).limit(2).forEach(isin -> themes.addAll(reader.themesOf(isin)));

        Set<String> countries = new LinkedHashSet<>();
        items.forEach(item -> countries.addAll(item.traits.countries()));
        known.stream().limit(2).map(Company::home).filter(home -> !home.isEmpty()).forEach(countries::add);
        if (countries.isEmpty()) items.forEach(item -> countries.addAll(markets(item.report)));
        Set<StoryRegion> regions = StoryRegion.of(countries);

        boolean rumour = items.stream().filter(item -> item == lead || item.topic() == topic).allMatch(item -> item.traits.rumour());
        List<NewsReport> reports = items.stream().map(item -> item.report).toList();
        NewsStory story = new NewsStory(reports.getFirst().id(), reports, lead.report, time(reports), label, rumour, themes, countries, List.copyOf(companies),
                subjects, instruments, 0, List.of());
        StoryWeight.Verdict verdict = StoryWeight.of(new StoryWeight.Facts(aboutCompany ? topic : null, theme,
                items.stream().anyMatch(item -> item.traits.decided()), items.stream().anyMatch(item -> item.traits.mandatory()),
                items.stream().allMatch(item -> item.traits.routine() || item.traits.market()), rumour, story.categories().contains(TOP_NEWS), story.publishers().size(), known, regions,
                companies.stream().map(stakes::get).filter(Objects::nonNull).toList(), moves.apply(story)));
        return story.with(verdict.weight(), verdict.reasons());
    }

    /**
     * The report whose title stands for the story: one that says what happened, in German if there is one, and among
     * those the broker's, because its text can be read here; of several the newest, which knows the most.
     */
    private static StoryBundler.Item lead(List<StoryBundler.Item> items, Topic topic) {
        List<StoryBundler.Item> telling = items.stream().filter(item -> item.topic() == topic && !item.traits.routine()).toList();
        return (telling.isEmpty() ? items : telling).stream().min(Comparator
                .comparing((StoryBundler.Item item) -> !german(item.report))
                .thenComparing(item -> item.traits.rumour())
                .thenComparing(item -> item.report.carriers().stream().noneMatch(carrier -> carrier.provider().equals(NewsMerger.COMDIRECT)))
                .thenComparing(item -> item.report.time(), Comparator.reverseOrder())).orElseThrow();
    }

    private static boolean german(NewsReport report) {
        return report.language().toLowerCase(java.util.Locale.ROOT).startsWith("de") || HeadlineLanguage.of(report.title()).equals("de")
                || report.language().isEmpty() && NewsRanking.german(report.title());
    }

    /** The first exact time; a source that only gives a day must not date the story back to midnight. */
    private static Instant time(List<NewsReport> reports) {
        return reports.stream().filter(report -> report.precision() == NewsTimePrecision.EXACT).map(NewsReport::time).min(Instant::compareTo)
                .orElseGet(() -> reports.getFirst().time());
    }

    private static Set<String> markets(NewsReport report) {
        Set<String> countries = new HashSet<>();
        for (NewsLink link : report.links()) if (link.scope() == NewsScope.MARKET && link.key().length() == 2) countries.add(link.key());
        return HeadlinePlaces.spread(countries);
    }

    private static String themeOf(Topic topic) {
        return switch (topic) {
            case RESULTS, FORECAST -> FIGURES;
            case TAKEOVER -> TAKEOVERS;
            case ADVICE -> ANALYSTS;
            case APPROVAL, LEGAL, RECALL -> AUTHORITIES;
            default -> BUSINESS;
        };
    }

    Companies companies() {
        return reader.companies();
    }

    /** The ISIN of the security behind an id a source uses; empty when there is none. */
    String isin(String id) {
        String isin = id == null ? null : isins.apply(id);
        return isin == null ? "" : isin;
    }
}
