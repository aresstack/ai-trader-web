package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.news.InventedNews;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.news.NewsEntry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private final InventedNews all = new InventedNews();
    private final Map<String, Instrument> underlyings = new HashMap<>();
    private final WatchNews news = new WatchNews(all, instrument -> underlyings.getOrDefault(instrument.id(), instrument), clock, Runnable::run, Duration.ofSeconds(20));

    private static NewsEntry headline(String id, long minutesAgo, String text, String... instruments) {
        return InventedNews.entry(id, EVENING.toInstant().minus(Duration.ofMinutes(minutesAgo)), text, "Agentur", instruments);
    }

    private List<WatchHint> hints() {
        return news.hints(new Watched(ENTRY, null, null, null, List.of(), now[0].atZone(BERLIN)));
    }

    @Test void aHeavyHeadlineOfTheLastHourAsksForAttention() {
        all.entries = List.of(headline("1", 20, "Demo Corp senkt Prognose nach schwachem Quartal", "DEMO"),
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
        all.entries = List.of(headline("1", 20, "Demo Corp cuts its forecast after a weak quarter", "DEMO"));
        news.follow(List.of(ENTRY));
        AtomicInteger told = new AtomicInteger();
        news.onChange(told::incrementAndGet);
        news.language(original -> original.startsWith("Demo Corp cuts") ? "Demo Corp senkt die Prognose" : original);
        assertEquals(1, told.get(), "the list draws itself again");
        assertEquals("Demo Corp senkt die Prognose", news.words(news.latest(ENTRY).orElseThrow()));
        assertEquals("Demo Corp senkt die Prognose (Agentur)", hints().getFirst().detail());
    }

    @Test void aTopicThatWouldBeARiddleIsOnlyAReport() {
        all.entries = List.of(headline("1", 20, "Demo Corp erhöht Dividende und startet Rückkauf", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals("Meldung vor 20 Min.", hints().getFirst().text());
    }

    @Test void anIndexMakesNoForecastsWhateverTheHeadlinesSay() {
        WatchlistEntry index = new WatchlistEntry("Demo-Index", new Listing(new ListingId("IDX.IX"), "IDX", "IX", "Indizes", "PKT", null));
        all.entries = List.of(headline("1", 20, "Ausblick für den Demo-Index: Experten heben Prognose für das neue Jahr", "IDX"));
        news.follow(List.of(index));
        assertEquals(List.of(), news.hints(new Watched(index, null, null, null, List.of(), now[0].atZone(BERLIN))));
        assertTrue(news.latest(index).isPresent(), "the headline itself can still be read");
    }

    @Test void whatSaysNothingIsNoHint() {
        all.entries = List.of(headline("1", 5, "10 Aktien, die Sie jetzt kaufen sollten", "DEMO"),
                headline("2", 5, "DAX: Börsentag auf einen Blick", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals(List.of(), hints());
    }

    @Test void whatComesInIsThereAtOnceButNotLookedThroughWithEveryStep() {
        AtomicInteger told = new AtomicInteger();
        news.onChange(told::incrementAndGet);
        news.follow(List.of(ENTRY));
        assertEquals(1, told.get());
        assertEquals(1, all.watching, "while somebody watches the program reads its sources more often");
        hints();
        news.follow(List.of(ENTRY));
        assertEquals(1, told.get(), "drawing the list costs nothing");
        now[0] = now[0].plusSeconds(30);
        all.told(headline("1", 1, "Demo Corp übernimmt Konkurrenten", "DEMO"));
        assertEquals("Übernahme vor 1 Min.", hints().getFirst().text());
        assertEquals(2, told.get());
        now[0] = now[0].plusSeconds(5);
        all.told(headline("2", 0, "Demo Corp senkt Prognose nach schwachem Quartal", "DEMO"));
        assertEquals(2, told.get(), "a moment later");
        now[0] = now[0].plusSeconds(20);
        assertEquals("Neue Prognose", hints().getFirst().text().substring(0, 13), "the next drawing brings it");
        news.follow(List.of());
        assertEquals(0, all.watching);
        now[0] = now[0].plusSeconds(60);
        all.told();
        assertEquals(3, told.get(), "nobody watches, nobody looks");
        assertEquals(List.of(), all.asked, "no source was ever asked for a value of its own");
    }

    @Test void aFailedLookKeepsWhatIsKnown() {
        all.entries = List.of(headline("1", 20, "Demo Corp übernimmt Konkurrenten", "DEMO"));
        news.follow(List.of(ENTRY));
        assertEquals("Übernahme vor 20 Min.", hints().getFirst().text());
        all.failure = new IllegalStateException("Kein Stand.");
        now[0] = now[0].plus(Duration.ofMinutes(5));
        all.told();
        assertEquals("Übernahme vor 25 Min.", hints().getFirst().text());
    }

    /** Whoever holds a warrant wants to know what happens to the share it is on. */
    @Test void aWarrantHasTheNewsOfItsUnderlying() {
        all.entries = List.of(headline("1", 20, "Demo Corp senkt Prognose nach schwachem Quartal", "DEMO"));
        WatchlistEntry warrant = new WatchlistEntry("DEMO Call 100 19.06.26", new Listing(new ListingId("CALL.X"), "CALL", "X", "Demo", "EUR", null));
        news.follow(List.of(warrant));
        Watched value = new Watched(warrant, null, null, null, List.of(), now[0].atZone(BERLIN));
        assertEquals(List.of(), news.hints(value));
        underlyings.put("CALL", new Instrument("DEMO", "Demo Corp", "", "USD", "", "", null, List.of()));
        now[0] = now[0].plusSeconds(30);
        news.again();
        assertEquals("Neue Prognose vor 20 Min.", news.hints(value).getFirst().text());
        underlyings.put("CALL", new Instrument("IDX", "Demo-Index", "", "PKT", "", "", null, List.of()));
        assertEquals(List.of(), news.hints(value), "an index makes no forecasts, and neither does a warrant on it");
    }

    @Test void timesAreRoundedTheWayOneSaysThem() {
        assertEquals("gerade eben", WatchNews.ago(EVENING.toInstant(), EVENING));
        assertEquals("vor 59 Min.", WatchNews.ago(EVENING.minusMinutes(59).toInstant(), EVENING));
        assertEquals("vor 14 Std.", WatchNews.ago(EVENING.withHour(4).toInstant(), EVENING), "still today");
        assertEquals("gestern", WatchNews.ago(EVENING.minusHours(20).toInstant(), EVENING));
    }
}
