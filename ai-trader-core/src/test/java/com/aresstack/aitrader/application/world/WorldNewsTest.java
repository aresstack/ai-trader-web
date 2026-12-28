package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.NewsHeadline;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldNewsTest {
    private static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");
    private final HeadlinePlaces places = HeadlinePlaces.bundled();

    private static NewsHeadline headline(String id, String time, String title) {
        return new NewsHeadline(id, time == null ? null : Instant.parse(time), title, "Test", List.of(), List.of());
    }

    @Test
    void sortsEachCountrysHeadlinesNewestFirst() {
        WorldNews news = WorldNews.of(List.of(
                headline("1", "2026-12-24T05:00:00Z", "Japan raises forecast"),
                headline("2", "2026-12-24T07:00:00Z", "Tokyo stocks close higher"),
                headline("3", "2026-12-24T06:00:00Z", "Quarterly figures beat expectations")), places, null);

        assertEquals(List.of("2", "1"), news.of("JP").stream().map(NewsHeadline::id).toList());
        assertEquals(3, news.total());
        assertEquals(2, news.placed());
        assertEquals(2, news.most());
        assertEquals(0, news.count("DE"));
    }

    @Test
    void leavesOutWhatIsOlderThanThePeriodAndCountsNothingTwice() {
        WorldNews news = WorldNews.of(List.of(
                headline("1", "2026-12-20T05:00:00Z", "Japan raises forecast"),
                headline("2", "2026-12-24T07:00:00Z", "Tokyo stocks close higher"),
                headline("2", "2026-12-24T07:00:00Z", "Tokyo stocks close higher")), places,
                NOW.minusSeconds(48 * 3600));

        assertEquals(1, news.count("JP"));
        assertEquals(1, news.total());
    }

    @Test
    void keepsAHeadlineWithoutATime() {
        WorldNews news = WorldNews.of(List.of(headline("1", null, "Fed publishes minutes")), places,
                NOW.minusSeconds(3600));

        assertEquals(1, news.count("US"));
    }

    @Test
    void thePublisherPlacesAHeadlineThatNamesNoCountry() {
        WorldNews news = WorldNews.of(List.of(new NewsHeadline("1", NOW, "Agencies issue final rule",
                "Federal Reserve", List.of(), List.of())), places, null);

        assertEquals(1, news.count("US"));
    }

    @Test
    void nothingReportedIsAnEmptyWorld() {
        assertEquals(0, WorldNews.none().most());
        assertTrue(WorldNews.none().of("US").isEmpty());
    }

    @Test
    void lookingBackLeavesOutWhatCameLater() {
        List<NewsHeadline> all = List.of(
                headline("1", "2026-12-22T05:00:00Z", "Japan raises forecast"),
                headline("2", "2026-12-24T07:00:00Z", "Tokyo stocks close higher"),
                headline("3", null, "Japan without a time"));

        WorldNews then = WorldNews.of(all, places, Instant.parse("2026-12-20T00:00:00Z"), Instant.parse("2026-12-23T00:00:00Z"));

        assertEquals(List.of("1"), then.of("JP").stream().map(NewsHeadline::id).toList());
        assertEquals(1, then.total());
    }

    @Test
    void theBrokersCountryTagsPlaceAHeadlineThatNamesNoCountry() {
        WorldNews news = WorldNews.of(List.of(
                new NewsHeadline("1", NOW, "Quartalszahlen über den Erwartungen", "dpa-AFX", List.of(), List.of("DE", "276", "Europa")),
                new NewsHeadline("2", NOW, "Leitzins bleibt unverändert", "dpa-AFX", List.of(), List.of("EU"))), places, null);

        assertEquals(1, news.count("DE") - news.count("FR"));
        assertEquals(1, news.count("FR"));
        assertEquals(2, news.placed());
    }
}
