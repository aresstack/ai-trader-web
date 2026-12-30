package com.aresstack.aitrader.application.subscriptions;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Invented feeds under the reserved test domain; no address is requested. */
class NewsSubscriptionsTest {
    private Instant now = Instant.parse("2026-12-29T08:00:00Z");
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final Map<String, List<String>> pages = new LinkedHashMap<>();
    private final List<String> requested = new ArrayList<>();
    /** The feed a web page names, and what every feed calls itself. */
    private final Map<String, String> named = new LinkedHashMap<>();
    private String title = "";
    private final SubscriptionFeeds feeds = new SubscriptionFeeds() {
        @Override public List<Engine> engines() {
            return List.of(new Engine("probe", "Probe-Suche", "nur für den Test"));
        }

        @Override public List<Suggestion> suggestions() {
            return List.of(new Suggestion("Welt", "https://world.example.test/rss", "en", "Weltgeschehen", "frei erfunden"));
        }

        @Override public String searchAddress(String engine, String query, String language, String country) {
            if (!engine.equals("probe")) throw new IllegalArgumentException("Kein Suchdienst heißt „" + engine + "“.");
            return "https://search.example.test/rss?q=" + query.replace(' ', '+') + "&l=" + language + "&c=" + country;
        }

        @Override public Opened open(String address) {
            Opened there = SubscriptionFeeds.super.open(named.getOrDefault(address, address));
            return new Opened() {
                @Override public String address() { return there.address(); }
                @Override public String title() { return title; }
                @Override public List<ExternalNewsItem> items(NewsSubscription subscription, Instant at) { return there.items(subscription, at); }
            };
        }

        @Override public List<ExternalNewsItem> read(NewsSubscription subscription, Instant at) {
            requested.add(subscription.address());
            List<String> titles = pages.get(subscription.address());
            if (titles == null) throw new IllegalStateException("Die Adresse liefert keinen RSS- oder Atom-Feed.");
            List<ExternalNewsItem> items = new ArrayList<>();
            for (String title : titles) {
                items.add(new ExternalNewsItem(NewsSubscriptions.PROVIDER, NewsKind.NEWS, title, "Verlag", "en",
                        "https://world.example.test/a/" + title.hashCode() + "?utm_source=rss", at.minusSeconds(60L * titles.indexOf(title)),
                        null, at, List.of(NewsLink.market())));
            }
            return items;
        }
    };
    private final SubscriptionStore store = SubscriptionStore.inMemory();
    private final ExternalNewsStore archive = ExternalNewsStore.inMemory();

    private NewsSubscriptions subscriptions() {
        return new NewsSubscriptions(store, archive, feeds, clock, Duration.ofMinutes(30));
    }

    @Test
    void anAddressThatGivesNoFeedNeverBecomesASubscription() {
        NewsSubscriptions subscriptions = subscriptions();
        assertThrows(IllegalStateException.class, () -> subscriptions.subscribeFeed("https://nothing.example.test/x", "", "", NewsSubscription.USER));
        assertThrows(IllegalArgumentException.class, () -> subscriptions.subscribeFeed("http://world.example.test/rss", "", "", NewsSubscription.USER));
        assertTrue(subscriptions.list().isEmpty());
        assertTrue(store.load().isEmpty());
    }

    @Test
    void aWebPageIsFollowedThroughTheFeedItNames() {
        pages.put("https://world.example.test/rss", List.of("one"));
        named.put("https://world.example.test/", "https://world.example.test/rss");
        title = "Weltblatt - das erfundene Blatt für die ganze Welt";
        NewsSubscriptions subscriptions = subscriptions();
        NewsSubscription made = subscriptions.subscribeFeed("https://world.example.test/", "", "", NewsSubscription.USER);
        assertEquals("https://world.example.test/rss", made.address(), "from now on the feed is read and never the page");
        assertEquals("Weltblatt", made.label());
        assertEquals(1, subscriptions.items(made.id()).size());
        // The same feed over another way is the same order.
        assertEquals(made, assertThrows(NewsSubscriptions.AlreadyOrdered.class,
                () -> subscriptions.subscribeFeed("https://world.example.test/", "Noch einmal", "", NewsSubscription.USER)).subscription());
        assertEquals(1, requested.size());
    }

    @Test
    void theTitleOfAFeedBecomesAShortName() {
        assertEquals("Musterblatt - Wirtschaft", NewsSubscriptions.brief(" Musterblatt - Wirtschaft "));
        assertEquals("musterblatt.example", NewsSubscriptions.brief("musterblatt.example - die erste Adresse für erfundene Nachrichten"));
        assertEquals("Ein Titel, der sehr lang ist und…", NewsSubscriptions.brief("Ein Titel, der sehr lang ist und nirgends eine Pause macht"));
        assertEquals("", NewsSubscriptions.brief("RSS-Feed"));
        assertEquals("", NewsSubscriptions.brief(""));
    }

    @Test
    void anAdvisorHasToSayWhatTheNewsAreFor() {
        pages.put("https://world.example.test/rss", List.of("one"));
        NewsSubscriptions subscriptions = subscriptions();
        assertThrows(IllegalArgumentException.class, () -> subscriptions.subscribeFeed("https://world.example.test/rss", "", " ", "Berater Politik"));
        NewsSubscription made = subscriptions.subscribeFeed("https://world.example.test/rss", "", "Lage in Washington", "Berater Politik");
        assertEquals("abo-1", made.id());
        assertEquals("world.example.test", made.label());
        assertEquals("Lage in Washington", made.purpose());
        assertFalse(made.byUser());
        // The user needs no reason for his own order; the same address is not ordered twice.
        assertThrows(IllegalStateException.class, () -> subscriptions.subscribeFeed("https://world.example.test/rss", "", "", NewsSubscription.USER));
        assertEquals(1, subscriptions.state("abo-1").items());
    }

    @Test
    void headlinesAreKeptOnceAndReadAgainOnlyWhenTheirTimeHasCome() {
        pages.put("https://world.example.test/rss", List.of("one", "two"));
        NewsSubscriptions subscriptions = subscriptions();
        subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        assertEquals(1, requested.size());
        Instant firstSeen = subscriptions.items("abo-1").get(0).firstSeen();

        now = now.plus(Duration.ofMinutes(10));
        subscriptions.readDue();
        assertEquals(1, requested.size(), "not asked again within the half hour");

        now = now.plus(Duration.ofMinutes(25));
        pages.put("https://world.example.test/rss", List.of("three", "one"));
        subscriptions.readDue();
        assertEquals(2, requested.size());
        List<ExternalNewsItem> kept = subscriptions.items("abo-1");
        assertEquals(java.util.Set.of("three", "one", "two"), new java.util.HashSet<>(kept.stream().map(ExternalNewsItem::title).toList()));
        assertEquals(3, kept.size(), "the article that left the feed stays, the repeated one is kept once");
        assertEquals(firstSeen, kept.stream().filter(item -> item.title().equals("one")).findFirst().orElseThrow().firstSeen());

        // A failing read keeps what there was and says why.
        now = now.plus(Duration.ofMinutes(31));
        pages.remove("https://world.example.test/rss");
        subscriptions.readDue();
        assertEquals(3, subscriptions.items("abo-1").size());
        assertFalse(subscriptions.state("abo-1").failure().isEmpty());
    }

    @Test
    void subscriptionsSurviveARestartAndAreNotAskedAgainAtOnce() {
        pages.put("https://world.example.test/rss", List.of("one"));
        subscriptions().subscribeFeed("https://world.example.test/rss", "Welt", "Überblick", NewsSubscription.USER);
        NewsSubscriptions again = subscriptions();
        assertEquals(1, again.list().size());
        again.readDue();
        assertEquals(1, requested.size());
        pages.put("https://search.example.test/rss?q=tariffs+chips&l=en&c=US", List.of("hit"));
        assertEquals("abo-2", again.subscribeSearch("", "tariffs chips", "en", "US", "", "", NewsSubscription.USER).id());
    }

    @Test
    void anAdvisorCancelsOnlyWhatAnAdvisorOrdered() {
        pages.put("https://world.example.test/rss", List.of("one"));
        pages.put("https://search.example.test/rss?q=tariffs+chips&l=en&c=US", List.of("hit"));
        NewsSubscriptions subscriptions = subscriptions();
        subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        NewsSubscription search = subscriptions.subscribeSearch("probe", "tariffs chips", "en", "US", "", "Chipwerte im Depot", "Berater Handel");
        assertEquals(NewsSubscription.Kind.SEARCH, search.kind());
        assertEquals("tariffs chips", search.label());

        assertThrows(IllegalStateException.class, () -> subscriptions.unsubscribe("abo-1", "Berater"));
        assertTrue(subscriptions.unsubscribe("abo-2", "Berater"));
        assertFalse(subscriptions.unsubscribe("abo-2", "Berater"));
        assertTrue(subscriptions.items("abo-2").isEmpty(), "the kept headlines go with the subscription");
        assertTrue(subscriptions.unsubscribe("abo-1", NewsSubscription.USER));
        assertTrue(store.load().isEmpty());
    }

    @Test
    void theSubscriptionsAreOneMoreNewsSourceThatNeverReadsItself() {
        NewsSubscriptions subscriptions = subscriptions();
        ExternalNewsPort source = subscriptions.asSource();
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> source.marketNews(now));
        pages.put("https://world.example.test/rss", List.of("one", "two"));
        subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        now = now.plus(Duration.ofHours(2));
        assertEquals(2, source.marketNews(now).size());
        assertEquals(1, requested.size());
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> source.companyNews("NVDA", now));
    }

    @Test
    void everyHeadlineNamesTheOrderThatBroughtIt() {
        pages.put("https://world.example.test/rss", List.of("one", "two"));
        pages.put("https://search.example.test/rss?q=tariffs&l=en&c=US", List.of("two", "three"));
        NewsSubscriptions subscriptions = subscriptions();
        NewsSubscription world = subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        now = now.plus(Duration.ofMinutes(1));
        NewsSubscription search = subscriptions.subscribeSearch("", "tariffs", "en", "US", "", "", NewsSubscription.USER);
        List<ExternalNewsItem> all = subscriptions.asSource().marketNews(now);
        assertEquals(List.of("one", "two"), titles(all, world), "an article two orders brought stands there for both");
        assertEquals(List.of("two", "three"), titles(all, search));
        assertEquals(java.util.Set.of(world.origin(), search.origin()), subscriptions.origins());
        assertEquals(search, subscriptions.byOrigin(search.origin()).orElseThrow());
        assertTrue(NewsSubscription.isOrigin(world.origin()));
        assertFalse(NewsSubscription.isOrigin(NewsSubscriptions.PROVIDER), "what an older version kept names no order");

        // The number of the last one is given again; what the cancelled one brought does not become that of the new one.
        subscriptions.unsubscribe(search.id(), NewsSubscription.USER);
        now = now.plus(Duration.ofMinutes(1));
        pages.put("https://search.example.test/rss?q=chips&l=en&c=US", List.of("four"));
        NewsSubscription next = subscriptions.subscribeSearch("", "chips", "en", "US", "", "", NewsSubscription.USER);
        assertEquals(search.id(), next.id());
        assertNotEquals(search.origin(), next.origin());
        assertTrue(subscriptions.byOrigin(search.origin()).isEmpty());
    }

    private static List<String> titles(List<ExternalNewsItem> items, NewsSubscription subscription) {
        return items.stream().filter(item -> item.provider().equals(subscription.origin())).map(ExternalNewsItem::title).toList();
    }

    @Test
    void whoOrdersTheSameAgainIsLedToWhatRuns() {
        pages.put("https://world.example.test/rss", List.of("one"));
        NewsSubscriptions subscriptions = subscriptions();
        NewsSubscription world = subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        var again = assertThrows(NewsSubscriptions.AlreadyOrdered.class, () -> subscriptions.subscribeFeed("https://WORLD.example.test/rss", "", "", NewsSubscription.USER));
        assertEquals(world, again.subscription());
        assertEquals("Das ist schon abonniert: „Welt“ [abo-1].", again.getMessage());
    }

    @Test
    void impatientClicksDoNotAskThePublisherEachTime() {
        pages.put("https://world.example.test/rss", List.of("one"));
        NewsSubscriptions subscriptions = subscriptions();
        subscriptions.subscribeFeed("https://world.example.test/rss", "Welt", "", NewsSubscription.USER);
        assertEquals(0, subscriptions.readNow("abo-1"));
        assertEquals(1, requested.size(), "read a moment ago");
        now = now.plus(Duration.ofMinutes(2));
        pages.put("https://world.example.test/rss", List.of("two", "one"));
        assertEquals(1, subscriptions.readNow("abo-1"));
        assertEquals(2, requested.size());

        pages.remove("https://world.example.test/rss");
        now = now.plus(Duration.ofMinutes(2));
        assertThrows(IllegalStateException.class, () -> subscriptions.readNow("abo-1"));
        pages.put("https://world.example.test/rss", List.of("three"));
        assertEquals(1, subscriptions.readNow("abo-1"), "after a failure the next attempt is not held back");
    }

    @Test
    void anAdvisorOrdersReadsAndCancelsThroughTheTools() throws Exception {
        pages.put("https://world.example.test/rss", List.of("one", "two"));
        NewsSubscriptions subscriptions = subscriptions();
        List<String> seen = new ArrayList<>();
        subscriptions.onChange(() -> seen.add("changed"));
        DeskToolbox toolbox = new DeskToolbox();
        SubscriptionTools.register(toolbox, subscriptions);

        assertTrue(SubscriptionTools.suggestions(subscriptions).contains("https://world.example.test/rss"));
        assertTrue(SubscriptionTools.subscribe(subscriptions, Map.of("feed", "https://world.example.test/rss")).startsWith("Nicht abonniert"));
        assertTrue(SubscriptionTools.subscribe(subscriptions, Map.of("purpose", "x")).startsWith("Nicht abonniert"));
        String made = SubscriptionTools.subscribe(subscriptions, Map.of("feed", "https://world.example.test/rss",
                "purpose", "Du wolltest wissen, was in Washington läuft.", "advisor", "politik"));
        assertTrue(made.startsWith("Abonniert: [abo-1]"), made);
        assertTrue(made.contains("von: Berater Politik"), made);
        assertTrue(made.contains("2 Meldungen"), made);
        assertEquals(List.of("changed"), seen);

        String list = SubscriptionTools.list(subscriptions);
        assertTrue(list.contains("wofür: Du wolltest wissen, was in Washington läuft."), list);
        String read = SubscriptionTools.read(subscriptions, "abo-1", 1, false);
        assertTrue(read.contains("| one |"), read);
        assertTrue(read.contains("1 weitere nicht gezeigt"), read);
        assertEquals("Abbestellt: world.example.test", SubscriptionTools.unsubscribe(subscriptions, "abo-1"));
        assertEquals("Es läuft kein Abo.", SubscriptionTools.list(subscriptions));
        assertTrue(SubscriptionTools.read(subscriptions, "abo-1", 5, false).startsWith("Kein Abo"));
    }
}
