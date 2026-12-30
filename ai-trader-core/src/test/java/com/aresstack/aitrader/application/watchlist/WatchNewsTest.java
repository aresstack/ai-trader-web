package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.ENTRY;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WatchNewsTest {
    private final Instant[] now = {EVENING.toInstant()};
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now[0]; }
    };
    private final AtomicInteger asked = new AtomicInteger();
    private List<NewsHeadline> feed = List.of();
    private final WatchNews news = new WatchNews(from -> {
        asked.incrementAndGet();
        return feed;
    }, clock, Runnable::run, Duration.ofMinutes(4));

    private static NewsHeadline headline(String id, long minutesAgo, String text, String... instruments) {
        return new NewsHeadline(id, EVENING.toInstant().minus(Duration.ofMinutes(minutesAgo)), text, "Agentur", List.of(instruments));
    }

    private List<WatchHint> hints() {
        return news.hints(new Watched(ENTRY, null, null, null, List.of(), now[0].atZone(BERLIN)));
    }

    @Test void aHeavyHeadlineOfTheLastHourAsksForAttention() {
        feed = List.of(headline("1", 20, "Demo Corp senkt Prognose nach schwachem Quartal", "DEMO"),
                headline("2", 5, "Other AG meldet Zahlen", "OTHER"));
        news.follow(List.of(ENTRY));
        WatchHint hint = hints().getFirst();
        assertEquals("Neue Prognose vor 20 Min.", hint.text());
        assertTrue(hint.attention());
        assertEquals("Demo Corp senkt Prognose nach schwachem Quartal (Agentur)", hint.detail());
        assertEquals(new WorkspaceCommand.OpenNewsArticle("1"), hint.open());
        now[0] = now[0].plus(Duration.ofHours(3));
        assertEquals("Neue Prognose vor 3 Std.", hints().getFirst().text());
        assertFalse(hints().getFirst().attention());
    }

    @Test void aForeignHeadlineIsSaidInTheUsersLanguageAsSoonAsItIsKnown() {
        feed = List.of(headline("1", 20, "Demo Corp cuts its forecast after a weak quarter", "DEMO"));
        news.follow(List.of(ENTRY));
        AtomicInteger told = new AtomicInteger();
        news.onChange(told::incrementAndGet);
        news.language(original -> original.startsWith("Demo Corp cuts") ? "Demo Corp senkt die Prognose" : original);
        assertEquals(1, told.get(), "the list draws itself again");
        assertEquals("Demo Corp senkt die Prognose", news.words(news.latest(ENTRY).orElseThrow()));
        assertEquals("Demo Corp senkt die Prognose (Agentur)", hints().getFirst().detail());
    }

    @Test void aTopicThatWouldBeARiddleIsOnlyAReport() {
        feed = List.of(headline("1", 20, "Demo Corp erhöht Dividende und startet Rückkauf", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals("Meldung vor 20 Min.", hints().getFirst().text());
    }

    @Test void anIndexMakesNoForecastsWhateverTheHeadlinesSay() {
        WatchlistEntry index = new WatchlistEntry("Demo-Index", new Listing(new ListingId("IDX.IX"), "IDX", "IX", "Indizes", "PKT", null));
        feed = List.of(headline("1", 20, "Ausblick für den Demo-Index: Experten heben Prognose für das neue Jahr", "IDX"));
        news.follow(List.of(index));
        assertEquals(List.of(), news.hints(new Watched(index, null, null, null, List.of(), now[0].atZone(BERLIN))));
        assertTrue(news.latest(index).isPresent(), "the headline itself can still be read");
    }

    @Test void whatSaysNothingIsNoHint() {
        feed = List.of(headline("1", 5, "10 Aktien, die Sie jetzt kaufen sollten", "DEMO"),
                headline("2", 5, "DAX: Börsentag auf einen Blick", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals(List.of(), hints());
    }

    @Test void oneLookServesTheWholeListAndIsRepeatedOnlyNowAndThen() {
        news.follow(List.of(ENTRY));
        assertEquals(1, asked.get());
        hints();
        hints();
        news.follow(List.of(ENTRY));
        assertEquals(1, asked.get(), "drawing the list costs nothing");
        now[0] = now[0].plus(Duration.ofMinutes(5));
        hints();
        assertEquals(2, asked.get());
        news.online(false);
        now[0] = now[0].plus(Duration.ofMinutes(5));
        hints();
        assertEquals(2, asked.get(), "without a connection nobody asks");
        news.online(true);
        assertEquals(3, asked.get());
        news.follow(List.of());
        now[0] = now[0].plus(Duration.ofMinutes(5));
        hints();
        assertEquals(3, asked.get(), "nobody watches, nobody asks");
    }

    @Test void aFailedLookKeepsWhatIsKnown() {
        feed = List.of(headline("1", 20, "Demo Corp übernimmt Konkurrenten", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals("Übernahme vor 20 Min.", hints().getFirst().text());
        feed = null;
        now[0] = now[0].plus(Duration.ofMinutes(5));
        assertEquals("Übernahme vor 25 Min.", hints().getFirst().text());
    }

    @Test void timesAreRoundedTheWayOneSaysThem() {
        assertEquals("gerade eben", WatchNews.ago(EVENING.toInstant(), EVENING));
        assertEquals("vor 59 Min.", WatchNews.ago(EVENING.minusMinutes(59).toInstant(), EVENING));
        assertEquals("vor 14 Std.", WatchNews.ago(EVENING.withHour(4).toInstant(), EVENING), "still today");
        assertEquals("gestern", WatchNews.ago(EVENING.minusHours(20).toInstant(), EVENING));
    }
}
