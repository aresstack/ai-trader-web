package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Whose price answers a report that names no company. */
class StoryMarketsTest {
    private final StoryMarkets markets = new StoryMarkets(LeadIndexes.bundled());

    @Test void theLeadingIndexOfTheCountryAnswers() {
        assertEquals("S&P 500", market(story("Zinsen", Set.of("US"))));
        assertEquals("DAX", market(story("Politik", Set.of("DE"))));
        assertEquals("DAX", market(story("Zinsen", Set.of("EU"))), "the euro area has no index of its own here");
        assertEquals("DAX", market(story("Zinsen", Set.of("FR", "IT", "DE", "ES"))));
        assertEquals("CAC 40", market(story("Politik", Set.of("FR"))));
        assertEquals("S&P 500", market(story("Zölle", Set.of("CN", "US"))), "the others follow the American market");
    }

    @Test void aCompanyOrAnythingElseHasNoMarket() {
        assertEquals("", market(new NewsStory("s", List.of(REPORT), REPORT, REPORT.time(), "Zinsen", false, Set.of(), Set.of("US"), List.of("US000DEMO018"), Set.of(),
                Set.of(), 7, List.of())), "a company answers for itself");
        assertEquals("", market(story("Zahlen", Set.of("DE"))), "figures of a company nobody knows");
        assertEquals("", market(story("", Set.of("DE"))));
        assertEquals("", market(story("Krieg und Sicherheit", Set.of("UA"))), "no index is known there");
        assertEquals("", market(story("Zinsen", Set.of())));
    }

    private static final Instant TIME = Instant.parse("2026-12-15T09:00:00Z");
    private static final NewsReport REPORT = new NewsReport("r", "Erfundene Meldung", "", "de", TIME, NewsTimePrecision.EXACT, TIME, NewsKind.NEWS, List.of(), List.of(),
            List.of(), List.of());

    private String market(NewsStory story) {
        return markets.of(story).map(LeadIndex::name).orElse("");
    }

    private static NewsStory story(String label, Set<String> countries) {
        return new NewsStory("s", List.of(REPORT), REPORT, REPORT.time(), label, false, Set.of(label), countries, List.of(), Set.of(), Set.of(), 7, List.of());
    }
}
