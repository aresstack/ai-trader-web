package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryWeight;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Whose price answers a report that names no company: the leading index of the country it is about, e.g. the S&P 500 for a
 * decision of the Fed and the DAX for one of the ECB.
 */
public final class StoryMarkets {
    private static final String GERMANY = "DE";
    /** Of several countries the one whose market the others follow. */
    private static final List<String> LEADING = List.of("US", GERMANY, HeadlinePlaces.EURO_AREA, "CN", "JP");

    private final Map<String, LeadIndex> indexes = new LinkedHashMap<>();

    /** @param indexes one per country; the German one also stands for the euro area where that has none of its own */
    public StoryMarkets(Collection<LeadIndex> indexes) {
        indexes.forEach(index -> this.indexes.putIfAbsent(index.countryCode(), index));
        LeadIndex german = this.indexes.get(GERMANY);
        if (german != null) this.indexes.putIfAbsent(HeadlinePlaces.EURO_AREA, german);
    }

    /** Empty for a report about a company, for one that moves no market by its theme, and where no index of the country is known. */
    public Optional<LeadIndex> of(NewsStory story) {
        if (!story.companies().isEmpty() || !StoryWeight.world(story.label())) return Optional.empty();
        return Stream.concat(LEADING.stream(), indexes.keySet().stream()).filter(story.countries()::contains).filter(indexes::containsKey).findFirst().map(indexes::get);
    }
}
