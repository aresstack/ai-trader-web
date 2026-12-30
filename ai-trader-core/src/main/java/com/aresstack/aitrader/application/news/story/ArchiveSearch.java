package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.story.NewsDesk.Found;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Looks for words in the days that were put away, from the newest to the oldest. Reading a day takes a few
 * milliseconds, making stories of everything in it far longer; so stories are only made of the reports that say the words.
 */
final class ArchiveSearch {
    /** Whoever looks for a word that stands in so many reports does not read on to the oldest one. */
    static final int MOST = 3000;
    /** What was found is told so often while older days are still being read. */
    private static final Duration IN_BETWEEN = Duration.ofMillis(400);

    private final NewsArchive archive;
    private final StoryMaker maker;
    private final StoryText said;
    private final List<String> labels;

    /** @param maker one of its own, because two threads must not share it */
    ArchiveSearch(NewsArchive archive, StoryMaker maker, StoryText said) {
        this.archive = archive;
        this.maker = maker;
        this.said = said;
        this.labels = maker.labels().stream().map(SearchWords::plain).toList();
    }

    /**
     * @param until   the first day that does not count any more
     * @param from    the first day that counts
     * @param stories makes the stories of reports
     * @param ended   asked before every day; from then on nothing more is told
     * @param told    told in between and, with {@link Found#done}, at the end
     */
    void run(String text, LocalDate until, LocalDate from, Function<Collection<NewsReport>, List<NewsStory>> stories, BooleanSupplier ended, Consumer<Found> told) {
        SearchWords words = said.words(text);
        Map<String, NewsReport> found = new LinkedHashMap<>();
        LocalDate first = null;
        int known = 0;
        long at = System.nanoTime();
        for (LocalDate day = until.minusDays(1); !words.none() && !day.isBefore(from) && found.size() < MOST; day = day.minusDays(1)) {
            if (ended.getAsBoolean()) return;
            List<NewsReport> kept = archive.read(day);
            if (!kept.isEmpty()) first = day;
            for (NewsReport report : kept) if (says(report, words)) found.merge(report.id(), report, NewsReport::and);
            if (found.size() == known || System.nanoTime() - at < IN_BETWEEN.toNanos()) continue;
            told.accept(new Found(stories.apply(folded(found)), until, first, false));
            known = found.size();
            at = System.nanoTime();
        }
        if (!ended.getAsBoolean()) told.accept(new Found(stories.apply(folded(found)), until, first, true));
    }

    private static Collection<NewsReport> folded(Map<String, NewsReport> reports) {
        Twins.fold(reports);
        return reports.values();
    }

    private boolean says(NewsReport report, SearchWords words) {
        Set<String> companies = maker.companies(report);
        String text = said.of(report, companies);
        if (words.fit(text, companies)) return true;
        // What a story is about in one word counts too, but a headline has to be read in full for that.
        return words.fitWithAny(labels, text, companies)
                && words.fit(text + ' ' + SearchWords.plain(String.join(" ", maker.labels(report, said::german))), companies);
    }
}
