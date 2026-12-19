package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsHistoryMode;
import com.aresstack.aitrader.domain.NewsPeriod;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic headlines only; no provider content. */
class NewsFilterTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, ZONE).toInstant();
    private static final Instant MIDNIGHT = ZonedDateTime.of(2026, 12, 19, 0, 0, 0, 0, ZONE).toInstant();

    private final NewsHeadline today = new NewsHeadline("1", MIDNIGHT, "Synthetic DAX", "dpa", List.of("SAP"), List.of("DE"));
    private final NewsHeadline beforeMidnight = new NewsHeadline("2", MIDNIGHT.minusMillis(1), "Synthetic Wall Street", "Reuters",
            List.of(), List.of("US", "CA"));
    private final NewsHeadline untagged = new NewsHeadline("3", MIDNIGHT.minusSeconds(3 * 86400), "Synthetic Notiz", "", List.of(), List.of());
    private final List<NewsHeadline> all = List.of(today, beforeMidnight, untagged);

    private List<String> ids(NewsFilter filter) {
        return filter.apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE).matches().stream().map(NewsHeadline::id).toList();
    }

    @Test void periodBoundaryIsInclusiveAtLocalMidnight() {
        assertEquals(List.of("1"), ids(NewsFilter.all().withPeriod(NewsPeriod.TODAY)));
        assertEquals(List.of("1", "2"), ids(NewsFilter.all().withPeriod(NewsPeriod.SINCE_YESTERDAY)));
        assertEquals(List.of("1", "2", "3"), ids(NewsFilter.all().withPeriod(NewsPeriod.ONE_WEEK)));
        assertEquals(List.of("1", "2", "3"), ids(NewsFilter.all()));
    }

    @Test void filtersSourcesAndCountriesIncludingMissingMetadata() {
        assertEquals(List.of("2"), ids(NewsFilter.all().withSources(Set.of("Reuters"))));
        assertEquals(List.of("1", "3"), ids(NewsFilter.all().withSources(Set.of("dpa", NewsFilter.UNSPECIFIED))));
        assertEquals(List.of("2"), ids(NewsFilter.all().withCountries(Set.of("CA"))), "any country tag matches");
        assertEquals(List.of("1"), ids(NewsFilter.all().withCountries(Set.of("DE"))), "untagged headlines are not guessed");
        assertEquals(List.of("1", "3"), ids(NewsFilter.all().withCountries(Set.of("DE", NewsFilter.UNSPECIFIED))));
        NewsSelection selection = NewsFilter.all().apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        assertEquals(List.of("dpa", "Reuters"), selection.sources());
        assertEquals(List.of("CA", "DE", "US"), selection.countries());
        assertEquals(1, selection.withoutSource());
        assertEquals(1, selection.withoutCountry());
    }

    @Test void keepsTextAndInstrumentFilter() {
        assertEquals(List.of("2"), ids(NewsFilter.all().withText("  wall ")));
        assertEquals(List.of("1"), ids(NewsFilter.all().withText("DPA")), "text also matches the source");
        assertEquals(List.of("1"), ids(NewsFilter.all().withInstrument("sap")));
        assertFalse(NewsFilter.all().withInstrument("SAP").apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE)
                .instrumentTagsMissing());
        assertTrue(NewsFilter.all().withInstrument("SAP").apply(List.of(beforeMidnight, untagged),
                NewsHistoryMode.SNAPSHOT, NOW, ZONE).instrumentTagsMissing());
    }

    @Test void noHitsAndEmptyDeliveryAreDistinguishable() {
        NewsSelection noHits = NewsFilter.all().withText("nicht vorhanden").apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        assertTrue(noHits.matches().isEmpty());
        assertEquals(3, noHits.coverage().total());
        NewsSelection empty = NewsFilter.all().withPeriod(NewsPeriod.TODAY).apply(List.of(), NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        assertTrue(empty.coverage().empty());
        assertNull(empty.coverage().oldest());
        assertFalse(empty.periodExceedsCoverage(), "no data means no coverage claim");
        assertTrue(NewsFilter.all().withSources(Set.of("dpa")).apply(null, NewsHistoryMode.SNAPSHOT, NOW, ZONE)
                .matches().isEmpty());
    }

    @Test void reportsCoverageAndWhetherPeriodReachesBeyondIt() {
        NewsSelection month = NewsFilter.all().withPeriod(NewsPeriod.ONE_MONTH).apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        assertEquals(untagged.time(), month.coverage().oldest());
        assertEquals(today.time(), month.coverage().newest());
        assertEquals(NewsHistoryMode.SNAPSHOT, month.coverage().mode());
        assertTrue(month.periodExceedsCoverage(), "older news were not delivered and are not invented");
        assertFalse(NewsFilter.all().withPeriod(NewsPeriod.TODAY).apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE)
                .periodExceedsCoverage());
        assertFalse(NewsFilter.all().apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE).periodExceedsCoverage());
    }

    @Test void refreshedDeliveryKeepsFilterAndUpdatesCoverage() {
        NewsFilter filter = NewsFilter.all().withSources(Set.of("dpa"));
        NewsHeadline fresh = new NewsHeadline("4", NOW, "Synthetic update", "dpa", List.of(), List.of("DE"));
        NewsSelection before = filter.apply(all, NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        NewsSelection after = filter.apply(List.of(fresh, today), NewsHistoryMode.SNAPSHOT, NOW, ZONE);
        assertEquals(1, before.matches().size());
        assertEquals(List.of("4", "1"), after.matches().stream().map(NewsHeadline::id).toList());
        assertEquals(NOW, after.coverage().newest());
        assertEquals(2, after.coverage().total());
    }
}
