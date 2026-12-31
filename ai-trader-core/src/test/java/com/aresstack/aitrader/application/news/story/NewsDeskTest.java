package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one place all news come together: what stays, what is new, what a filter finds. Everything is invented. */
class NewsDeskTest extends NewsDeskBench {
    /** What the publishers' feeds hold by their address. */
    private final Map<String, List<ExternalNewsItem>> feeds = new ConcurrentHashMap<>();

    NewsDeskTest() {
        company.add(item("Muster Motors opens a design studio", "https://demo.invalid/studio", clock.now.minus(Duration.ofHours(3))));
    }

    private NewsSubscriptions orders() {
        return orders = new NewsSubscriptions(null, null, new SubscriptionFeeds() {
            @Override public List<Engine> engines() {
                return List.of(new Engine("probe", "Probe-Suche", "nur für den Test"));
            }

            @Override public List<Suggestion> suggestions() {
                return List.of();
            }

            @Override public String searchAddress(String engine, String query, String language, String country) {
                return "https://search.demo.invalid/" + query;
            }

            @Override public List<ExternalNewsItem> read(NewsSubscription subscription, Instant now) {
                return feeds.getOrDefault(subscription.address(), List.of());
            }
        }, clock, Duration.ofMinutes(30));
    }

    private static List<String> titles(NewsDesk desk) {
        return desk.board().stories().stream().map(NewsStory::title).toList();
    }

    @Test void reportsOfAllSourcesBecomeStoriesAndKeepTheTeaser() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        outside.add(item("Muster Motors raises full-year outlook", "https://demo.invalid/outlook", clock.now.minus(Duration.ofMinutes(12))));
        NewsDesk desk = desk(look());
        assertEquals(1, desk.board().stories().size());
        NewsStory story = desk.board().stories().getFirst();
        assertEquals(List.of("Agentur", "Newswire"), story.publishers());
        assertEquals("One more sentence.", story.teaser());
        assertTrue(story.reasons().contains("auf deiner Watchlist"));
        assertEquals(List.of("comdirect", "Drahtdienst"), desk.board().sources().stream().map(NewsDesk.Source::name).toList());
        assertEquals(clock.now, desk.board().readAt());
    }

    @Test void whatWasReadStaysWithoutTheBrokerAndOverARestart() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofHours(2), MOTOREN);
        desk(look()).close();
        online = false;
        broker.clear();
        NewsDesk later = desk(look());
        assertEquals("Mustermotoren hebt Prognose an", later.board().stories().getFirst().title());
        assertTrue(later.board().sources().getFirst().failed());
        assertEquals("Nicht angemeldet", later.board().sources().getFirst().trouble());
    }

    @Test void whatCameInSinceTheLastLookIsNewUntilItIsOpened() {
        headline("old", "Mustermotoren baut Werk in Portugal", Duration.ofHours(1), MOTOREN);
        NewsLook look = look();
        NewsDesk desk = desk(look);
        look.look(clock.now);
        assertTrue(desk.board().stories().stream().noneMatch(look::isNew), "nothing is new on the very first look");
        clock.now = clock.now.plus(Duration.ofHours(9));
        headline("new", "Mustermotoren senkt Prognose", Duration.ofMinutes(5), MOTOREN);
        desk.read();
        await(() -> desk.board().stories().size() == 2);
        assertTrue(look.look(clock.now), "after nine hours this is another look");
        assertEquals(List.of("new"), desk.board().stories().stream().filter(look::isNew).map(NewsStory::id).toList());
        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertFalse(look.look(clock.now), "the same look goes on");
        look.opened(List.of("new"));
        assertTrue(desk.board().stories().stream().noneMatch(look::isNew));
    }

    @Test void aCompanyIsAskedAboutWhenAWindowShowsIt() {
        NewsDesk desk = desk(look());
        assertTrue(desk.board().stories().isEmpty());
        desk.about(new Instrument(MOTOREN, "Mustermotoren", "MUST", "EUR"));
        await(() -> !desk.board().stories().isEmpty());
        assertTrue(desk.board().stories().getFirst().concerns(MOTOREN, ""));
    }

    /** Windows, advisors and the notes of an alarm ask for the same share: its sources are read once for all of them. */
    @Test void howeverManyAskAboutASecurityItIsLookedAfterOnce() throws Exception {
        pages.add(List.of(listed("p1", "Mustermotoren baut Werk in Portugal", Duration.ofDays(3))));
        NewsDesk desk = desk(look());
        int broker = brokerRead.get(), wire = wireRead.get();
        assertEquals(Optional.empty(), desk.lookedAfter(SHARE));
        java.util.concurrent.CompletableFuture<?>[] all = new java.util.concurrent.CompletableFuture<?>[5];
        for (int i = 0; i < all.length; i++) all[i] = desk.about(SHARE);
        java.util.concurrent.CompletableFuture.allOf(all).get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(List.of("Muster Motors opens a design studio", "Mustermotoren baut Werk in Portugal"), titles(desk), "whoever waits for it finds everything on the board");
        assertEquals(List.of(0), pagesRead);
        assertEquals(broker, brokerRead.get(), "nobody needs the broker's list of everything for that");
        int once = wireRead.get();
        assertTrue(once > wire);
        assertEquals(Optional.of(clock.now), desk.lookedAfter(SHARE));

        clock.now = clock.now.plus(Duration.ofMinutes(4));
        desk.about(SHARE).get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(once, wireRead.get(), "that is still fresh enough");
        clock.now = clock.now.plus(Duration.ofMinutes(7));
        desk.about(SHARE).get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(wireRead.get() > once);
        assertEquals(Optional.of(clock.now), desk.lookedAfter(SHARE));
        assertTrue(desk.about(null).isDone());
    }

    /** What a question about last month gets, without bringing anything in or asking anybody. */
    @Test void daysBeforeTheBoardAreReadFromTheDisk() throws Exception {
        kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(20), MOTOREN);
        kept("repeat", "Mustermotoren eröffnet Museum", Duration.ofDays(20), MOTOREN);
        kept("fest", "Stadtfest in Musterhausen gut besucht", Duration.ofDays(30));
        kept("old", "Mustermotoren schließt Museum", Duration.ofDays(50), MOTOREN);
        headline("now", "Mustermotoren hebt Prognose an", Duration.ofHours(1), MOTOREN);
        NewsDesk desk = desk(look());
        int broker = brokerRead.get(), wire = wireRead.get();
        LocalDate today = clock.now.atZone(BERLIN).toLocalDate();
        Focus motoren = new Focus(MOTOREN, "", "", "", Set.of(), "Mustermotoren");
        assertEquals(List.of("museum", "old"), past(desk, motoren, "", null, null).stories().stream().map(NewsStory::id).toList());
        assertEquals(2, past(desk, motoren, "", null, null).stories().getFirst().reports().size());
        assertEquals(List.of("museum"), past(desk, motoren, "", today.minusDays(30), null).stories().stream().map(NewsStory::id).toList());
        assertEquals(List.of("fest"), past(desk, Focus.none(), "", today.minusDays(35), today.minusDays(25)).stories().stream().map(NewsStory::id).toList());
        NewsDesk.Found words = past(desk, Focus.none(), "museum schließt", null, null);
        assertEquals(List.of("old"), words.stories().stream().map(NewsStory::id).toList());
        assertEquals(List.of(desk.board().reach(), today.minusDays(50)), List.of(words.until(), words.first()));
        assertEquals(Set.of("museum", "repeat", "fest"), desk.past(today.minusDays(30), today).get(10, java.util.concurrent.TimeUnit.SECONDS).stream()
                .map(NewsReport::id).collect(java.util.stream.Collectors.toSet()), "every report of its own");
        assertEquals(List.of("now"), all(desk));
        assertEquals(List.of(broker, wire), List.of(brokerRead.get(), wireRead.get()));
        assertEquals(List.of("now", "museum", "old"), desk.board().and(past(desk, motoren, "", null, null).stories()).stream().map(NewsStory::id).toList());
    }

    private static NewsDesk.Found past(NewsDesk desk, Focus about, String words, LocalDate from, LocalDate to) throws Exception {
        return desk.past(about, words, from, to).get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** An advisor names a story by it, also in a conversation that goes on after a restart. */
    @Test void aReportKeepsItsShortName() {
        assertEquals("b2q7az", kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(20)).code());
        Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < 5000; i++) names.add(kept("https://demo.invalid/news/" + i, "Stadtfest", Duration.ofDays(20)).code());
        assertEquals(5000, names.size());
        assertTrue(names.stream().allMatch(name -> name.matches("[a-z][a-z0-9]{5}")));
    }

    @Test void aTeaserThatOnlyRepeatsTheTitleIsNone() {
        outside.add(new ExternalNewsItem("wire", NewsKind.NEWS, "Stadtfest in Musterhausen", "Newswire", "de", "https://demo.invalid/fest", clock.now.minus(Duration.ofHours(1)),
                null, clock.now, List.of(), "Stadtfest in Musterhausen"));
        assertEquals("", desk(look()).board().stories().getFirst().teaser());
    }

    @Test void thePublicPagesOfASecurityReachBeyondTheBrokersList() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), "DE0000000009");
        pages.add(List.of(listed("p1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(21)), listed("p2", "Wochenrückblick: Was die Anleger bewegte", Duration.ofDays(12))));
        pages.add(List.of(listed("p3", "Mustermotoren baut Werk in Portugal", Duration.ofDays(30))));
        pages.add(List.of(listed("p4", "Mustermotoren vor hundert Jahren", Duration.ofDays(200))));
        pages.add(List.of(listed("p5", "Nie gelesen", Duration.ofDays(300))));
        NewsDesk desk = desk(look());
        desk.about(SHARE);
        await(() -> titles(desk).contains("Wochenrückblick: Was die Anleger bewegte"));
        NewsStory first = desk.board().stories().getFirst();
        assertEquals("n1", first.id(), "the broker's report stays the one its text is read with");
        assertEquals(List.of("comdirect", "comdirect-web"), first.lead().carriers().stream().map(NewsReport.Carrier::provider).toList());
        assertEquals(List.of("Agentur"), first.publishers(), "one report read at two places has one publisher");
        NewsStory week = desk.board().stories().stream().filter(story -> story.title().startsWith("Wochenrückblick")).findFirst().orElseThrow();
        assertTrue(week.concerns("", "DE0000000009"), "the page says that it belongs to the security");
        LocalDate reach = desk.board().reach();
        assertTrue(reach.isAfter(LocalDate.of(2026, 12, 1)));

        desk.olderAbout(SHARE);
        await(() -> titles(desk).contains("Mustermotoren baut Werk in Portugal"));
        assertEquals(reach, desk.board().reach(), "nobody asked for everything else of those days");
        desk.olderAbout(SHARE);
        await(() -> pagesRead.size() == 3);
        desk.olderAbout(SHARE);
        desk.about(SHARE);
        NewsDesk.Source state = desk.board().sources().getLast();
        assertEquals("comdirect-Nachrichtenseiten", state.name());
        assertFalse(state.failed());
        settle(desk);
        assertEquals(List.of(0, 1, 2), pagesRead, "older than the program keeps news it does not read on, and the first page not twice in a moment");
        assertFalse(titles(desk).contains("Mustermotoren vor hundert Jahren"));
    }

    private static List<String> all(NewsDesk desk) {
        return desk.board().stories().stream().map(NewsStory::id).toList();
    }

    @Test void whatWasKeptAboutASecurityComesBeforeTheNextPageOfTheSite() {
        kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(40));
        kept("tagged", "Autobauer in Feierlaune", Duration.ofDays(45), "DE0000000009");
        kept("other", "Stadtfest in Musterhausen gut besucht", Duration.ofDays(40));
        pages.add(List.of(listed("p1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(3))));
        pages.add(List.of(listed("p2", "Mustermotoren baut Werk in Portugal", Duration.ofDays(3))));
        NewsDesk desk = desk(look());
        LocalDate reach = desk.board().reach();
        Focus wide = new Focus(SHARE.id(), SHARE.isin(), "Mustermotoren", "", Set.of(), "Mustermotoren");
        desk.about(SHARE);
        await(() -> titles(desk).contains("Mustermotoren hebt Prognose an"));
        desk.olderAbout(SHARE, wide);
        await(() -> titles(desk).contains("Mustermotoren eröffnet Museum"));
        assertTrue(all(desk).contains("tagged"), "also where only the tag says so");
        assertFalse(all(desk).contains("other"), "what else happened then stays put away");
        List<String> recent = desk.board().recent(BERLIN).stream().map(NewsStory::id).toList();
        assertEquals(all(desk).stream().filter(id -> !List.of("museum", "tagged").contains(id)).toList(), recent, "the days that are here in full");
        assertEquals(reach, desk.board().reach());
        assertEquals(List.of(0), pagesRead);
        desk.olderAbout(SHARE, wide);
        await(() -> titles(desk).contains("Mustermotoren baut Werk in Portugal"));
        assertEquals(List.of(0, 1), pagesRead);

        // A bond has no page of its own there.
        desk.olderAbout(new Instrument("X", "Musteranleihe", "", "EUR", "DE0000000009", "", java.math.BigDecimal.ONE, List.of(), "", "Anleihe"));
        settle(desk);
        assertEquals(List.of(0, 1), pagesRead);
    }

    @Test void theNewsOfAnIndexAreThoseOfItsMarket() {
        kept("fed", "Fed senkt Leitzins um 25 Basispunkte", Duration.ofDays(30));
        kept("named", "Musterindex vor dem Verfallstag", Duration.ofDays(31), MOTOREN);
        kept("company", "Mustermotoren eröffnet Museum", Duration.ofDays(32), MOTOREN);
        NewsDesk desk = desk(look());
        Focus index = new Focus("IDX", "", "Musterindex", "US", Set.of(), "Musterindex");
        desk.reachBack(index, clock.now.atZone(BERLIN).toLocalDate().minusDays(31));
        await(() -> all(desk).contains("fed"));
        assertEquals(List.of("fed", "named"), all(desk), "a company is not the market");
        assertEquals(List.of("fed", "named"), ids(StoryFilter.of(Scope.THIS), desk.board().stories(), index));
        // The day before belongs to it as well once somebody asks for it, also when it only comes in now.
        kept("later", "Fed prüft höhere Leitzinsen", Duration.ofDays(50));
        desk.reachBack(index, LocalDate.of(2020, 1, 1));
        await(() -> all(desk).contains("later"));
    }

    @Test void aSearchGoesThroughEverythingThatWasKept() {
        kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(20), MOTOREN);
        kept("autos", "Autobauer in Feierlaune", Duration.ofDays(30), MOTOREN);
        kept("fed", "Fed cuts rates by 25 basis points", Duration.ofDays(40));
        kept("old", "Museum in Musterhausen schließt", Duration.ofDays(80));
        kept("first", "Stadtfest in Musterhausen gut besucht", Duration.ofDays(85));
        headline("now", "Museum in Musterstadt eröffnet", Duration.ofHours(1));
        NewsDesk desk = desk(look());
        NewsDesk.Found museum = search(desk, "museum", null);
        assertEquals(List.of("museum", "old"), museum.stories().stream().map(NewsStory::id).toList(), "what the board has is not told again");
        assertEquals(desk.board().reach(), museum.until());
        assertEquals(clock.now.minus(Duration.ofDays(85)).atZone(BERLIN).toLocalDate(), museum.first(), "the news go back to this day");
        assertEquals(List.of("now"), all(desk), "a search brings nothing in");

        assertEquals(List.of("museum"), found(desk, "museum", clock.now.atZone(BERLIN).toLocalDate().minusDays(60)));
        assertEquals(List.of("museum", "autos"), found(desk, "Muster Motors", null), "by the English name, whatever the headline calls it");
        assertEquals(List.of("fed"), found(desk, "zinsen", null), "by what it is about");
        assertEquals(List.of("fed"), found(desk, "zinsen fed", null));
        assertEquals(List.of(), found(desk, "zinsen museum", null));
        assertEquals(List.of(), found(desk, " ", null));
    }

    @Test void aSearchFindsEveryReportOnceAndNothingOfACancelledTopic() {
        Instant time = clock.now.minus(Duration.ofDays(30));
        kept("feed", "Mustermotoren eröffnet Museum", Duration.ofDays(30), MOTOREN);
        shelf.add(time.atZone(BERLIN).toLocalDate(), List.of(NewsReport.of(listed("p1", "ROUNDUP: Mustermotoren eröffnet Museum", Duration.ofDays(30)), "", "Top News", time),
                new NewsReport("gone", "Museum für Deiche", "", "de", time, com.aresstack.aitrader.domain.news.NewsTimePrecision.EXACT, time, NewsKind.NEWS,
                        List.of(new NewsReport.Carrier("abo/abo-9/1", "x", "Verlag", "https://demo.invalid/x")), List.of(), List.of(), List.of())));
        orders();
        NewsDesk.Found found = search(desk(look()), "museum", null);
        assertEquals(List.of("feed"), found.stories().stream().map(NewsStory::id).toList());
        assertEquals(1, found.stories().getFirst().reports().size());
        assertEquals(List.of("Top News"), found.stories().getFirst().categories());
    }

    @Test void aSearchTheUserGaveUpTellsNothing() throws Exception {
        for (int day = 20; day < 80; day++) kept("n" + day, "Mustermotoren baut Werk " + day, Duration.ofDays(day));
        NewsDesk desk = desk(look());
        List<NewsDesk.Found> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch busy = new java.util.concurrent.CountDownLatch(1);
        desk.search("werk", null, found -> {
            try {
                busy.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        desk.search("mustermotoren", null, told::add).close();
        busy.countDown();
        assertEquals(60, search(desk, "baut", null).stories().size());
        assertEquals(List.of(), told);
    }

    private static NewsDesk.Found search(NewsDesk desk, String words, LocalDate from) {
        java.util.concurrent.CompletableFuture<NewsDesk.Found> all = new java.util.concurrent.CompletableFuture<>();
        desk.search(words, from, found -> {
            if (found.done()) all.complete(found);
        });
        return all.orTimeout(10, java.util.concurrent.TimeUnit.SECONDS).join();
    }

    private static List<String> found(NewsDesk desk, String words, LocalDate from) {
        return search(desk, words, from).stories().stream().map(NewsStory::id).toList();
    }

    @Test void aHeadlineReadOnAPageFirstBecomesTheBrokersReportLater() {
        pages.add(List.of(listed("p1", "ROUNDUP: Mustermotoren hebt Prognose an", Duration.ofMinutes(3))));
        lists.add(new PublicNews.Listing("Top News", List.of(listed("p1", "ROUNDUP: Mustermotoren hebt Prognose an", Duration.ofMinutes(3)))));
        NewsDesk desk = desk(look());
        await(() -> desk.board().categories().equals(List.of("Top News")));
        assertEquals("comdirect-web:p1", desk.board().stories().getFirst().id());
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(1), MOTOREN);
        desk.read();
        await(() -> desk.board().stories().getFirst().id().equals("n1"));
        assertEquals(1, desk.board().stories().size());
        assertEquals(List.of("Top News"), desk.board().stories().getFirst().categories(), "what the page knew stays");
    }

    @Test void categoriesOfTheSiteFilterTheNews() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        lists.add(new PublicNews.Listing("Marktberichte", List.of(listed("m1", "Aktien Frankfurt Schluss: Dax kaum verändert", Duration.ofHours(9)))));
        lists.add(new PublicNews.Listing("USA", List.of(listed("p1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20)))));
        NewsDesk desk = desk(look());
        await(() -> desk.board().categories().equals(List.of("Marktberichte", "USA")));
        List<NewsStory> all = desk.board().stories();
        assertEquals(List.of("comdirect-web:m1"), ids(StoryFilter.of(Scope.ALL).withThemes(Set.of(StoryFilter.category("Marktberichte"))), all, Focus.none()));
        assertEquals(List.of("n1"), ids(StoryFilter.of(Scope.ALL).withThemes(Set.of(StoryFilter.category("USA"), "Übernahmen")), all, Focus.none()));
        assertEquals(List.of(), ids(StoryFilter.of(Scope.ALL).withThemes(Set.of("USA")), all, Focus.none()), "a theme is no category");
    }

    @Test void theCategoriesAreThereSoonAfterTheStartAndASecurityDoesNotWaitForThem() {
        List<String> names = List.of("Adhoc", "DAX und MDAX", "Konjunktur", "Marktberichte", "Top News", "USA");
        names.forEach(this::list);
        NewsDesk desk = desk(look());
        await(() -> desk.board().categories().equals(names));

        // The user opens a share while categories nobody has read yet are on their way.
        List.of("Fonds", "Politik", "Rohstoffe").forEach(this::list);
        order.clear();
        pages.add(List.of());
        meanwhile.set(() -> desk.about(SHARE));
        desk.readSite();
        await(() -> order.size() == 4);
        assertEquals(List.of("Fonds", "security", "Politik", "Rohstoffe"), order);

        // From then on two at a time. The round before has to be over, or it would take the new ones along.
        settle(desk);
        names.forEach(this::list);
        order.clear();
        desk.readSite();
        settle(desk);
        assertEquals(names.subList(0, 2), order);
    }

    private void list(String category) {
        lists.add(new PublicNews.Listing(category, List.of(listed("m-" + category, "Aktien Frankfurt Schluss: Dax kaum verändert", Duration.ofHours(9)))));
    }

    @Test void aSiteThatRefusesIsNamedAndTakesNothingAway() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        refusal = "comdirect lehnt den Abruf ab (HTTP 403).";
        NewsDesk desk = desk(look());
        desk.about(SHARE);
        await(() -> desk.board().sources().getLast().name().equals("comdirect-Nachrichtenseiten"));
        assertTrue(desk.board().sources().getLast().failed());
        assertEquals(refusal, desk.board().sources().getLast().trouble());
        assertTrue(titles(desk).contains("Mustermotoren hebt Prognose an"));
    }

    /** Waits until everything asked for so far is done. */
    private static void settle(NewsDesk desk) {
        for (int i = 0; i < 20; i++) {
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        }
    }

    @Test void olderDaysComeWhenAskedFor() {
        Instant long_ago = clock.now.minus(Duration.ofDays(40));
        shelf.add(long_ago.atZone(BERLIN).toLocalDate(), List.of(NewsReport.of(new NewsHeadline("a", long_ago, "Mustermotoren eröffnet Museum", "Agentur"), long_ago)));
        Instant forgotten = clock.now.minus(Duration.ofDays(200));
        shelf.add(forgotten.atZone(BERLIN).toLocalDate(), List.of(NewsReport.of(new NewsHeadline("b", forgotten, "Mustermotoren schließt Museum", "Agentur"), forgotten)));
        NewsDesk desk = desk(look());
        assertTrue(desk.board().stories().isEmpty());
        desk.reachBack(LocalDate.of(2020, 1, 1));
        await(() -> !desk.board().stories().isEmpty());
        assertEquals(List.of("a"), desk.board().stories().stream().map(NewsStory::id).toList());
        assertEquals(LocalDate.of(2026, 9, 30), desk.board().reach());
    }

    @Test void aNewSubscriptionIsInTheNextPictureAndACancelledOneTakesItsNewsAlong() {
        headline("n1", "EZB senkt Leitzins um 25 Basispunkte", Duration.ofHours(3));
        feeds.put("https://search.demo.invalid/Zinsen", List.of(item("EZB senkt Leitzins um 25 Basispunkte", "https://demo.invalid/ezb", clock.now.minus(Duration.ofHours(3))),
                item("Sparkassen in Musterhausen heben Sparzinsen an", "https://demo.invalid/sparen", clock.now.minus(Duration.ofHours(5))),
                item("Bauzinsen im Musterland gefallen", "https://demo.invalid/bauen", clock.now.minus(Duration.ofDays(6)))));
        NewsSubscriptions orders = orders();
        NewsDesk desk = desk(look());
        assertEquals(List.of("EZB senkt Leitzins um 25 Basispunkte"), titles(desk));
        int asked = wireRead.get();

        NewsSubscription rates = orders.subscribeSearch("", "Zinsen", "de", "DE", "", "", NewsSubscription.USER);
        await(() -> desk.board().stories().size() == 3);
        assertEquals(asked, wireRead.get(), "nobody else was asked for that");
        assertEquals(Set.of(rates.origin()), desk.board().followed());
        assertEquals(List.of("n1", id("https://demo.invalid/sparen"), id("https://demo.invalid/bauen")),
                ids(StoryFilter.of(Scope.FOLLOWED), desk.board().stories(), Focus.none().following(Set.of(rates.origin()))));
        assertEquals(List.of("Agentur", "Newswire"), desk.board().story("n1").orElseThrow().publishers(), "one report, whoever brought it");

        // What is read later comes in by itself as well.
        clock.now = clock.now.plus(Duration.ofMinutes(40));
        feeds.put("https://search.demo.invalid/Zinsen", List.of(item("Zinswende im Musterland", "https://demo.invalid/wende", clock.now)));
        orders.readDue();
        await(() -> desk.board().stories().size() == 4);

        orders.unsubscribe(rates.id(), NewsSubscription.USER);
        await(() -> desk.board().stories().size() == 1);
        assertEquals(List.of("n1"), desk.board().stories().stream().map(NewsStory::id).toList(), "the broker reported it too, so it stays");
        assertEquals(Set.of(), desk.board().followed());
        desk.close();
        assertEquals(List.of("n1"), desk(look()).board().stories().stream().map(NewsStory::id).toList(), "gone after a restart as well");
    }

    @Test void whatRanBeforeTheStartIsFollowedFromTheFirstPictureOn() {
        feeds.put("https://demo.invalid/feed", List.of(item("Musterstadt wählt", "https://demo.invalid/wahl", clock.now.minus(Duration.ofHours(1)))));
        NewsSubscription world = orders().subscribeFeed("https://demo.invalid/feed", "Welt", "", NewsSubscription.USER);
        NewsDesk desk = desk(look());
        assertEquals(Set.of(world.origin()), desk.board().followed());
        assertEquals(List.of("Musterstadt wählt"), titles(desk));
    }

    @Test void aRareTopicReachesBackFurtherThanTheOthers() {
        feeds.put("https://demo.invalid/feed", List.of(item("Deichbau in Musterhausen", "https://demo.invalid/deich", clock.now.minus(Duration.ofDays(33))),
                item("Deich in Musterhausen hält", "https://demo.invalid/haelt", clock.now.minus(Duration.ofDays(2)))));
        NewsSubscription dikes = orders().subscribeFeed("https://demo.invalid/feed", "Deiche", "", NewsSubscription.USER);
        NewsDesk desk = desk(look());
        assertEquals(List.of("Deich in Musterhausen hält"), titles(desk));
        kept("other", "Stadtfest in Musterhausen gut besucht", Duration.ofDays(33));
        desk.reachBackFor(dikes);
        await(() -> desk.board().stories().size() == 2);
        assertEquals(List.of("Deich in Musterhausen hält", "Deichbau in Musterhausen"), titles(desk));

        // From then on also what only comes in later.
        clock.now = clock.now.plus(Duration.ofMinutes(40));
        feeds.put("https://demo.invalid/feed", List.of(item("Deichweg in Musterhausen gesperrt", "https://demo.invalid/weg", clock.now.minus(Duration.ofDays(50)))));
        orders.readDue();
        await(() -> titles(desk).contains("Deichweg in Musterhausen gesperrt"));
    }

    private static String id(String url) {
        return NewsReport.of(new NewsMerger().merge(List.of(), com.aresstack.aitrader.application.news.NewsSourceState.off(""), new NewsMerger.External("wire", "", List.of(
                new ExternalNewsItem("wire", NewsKind.NEWS, "x", "", "", url, Instant.EPOCH, null, Instant.EPOCH, List.of())),
                com.aresstack.aitrader.application.news.NewsSourceState.off(""))).entries().getFirst(), Instant.EPOCH).getFirst().id();
    }

    @Test void filtersNarrowByScopeThemePeriodAndWords() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        headline("n2", "EZB senkt Leitzins um 25 Basispunkte", Duration.ofHours(3));
        headline("n3", "Stadtfest in Musterhausen gut besucht", Duration.ofHours(30));
        List<NewsStory> all = desk(look()).board().stories();
        Focus focus = new Focus(MOTOREN, "", "", "", Set.of(MOTOREN), "Muster Motoren");
        assertEquals(List.of("n1", "n2", "n3"), ids(StoryFilter.of(Scope.ALL), all, focus));
        assertEquals(List.of("n1", "n2"), ids(StoryFilter.of(Scope.IMPORTANT), all, focus));
        assertEquals(List.of("n1"), ids(StoryFilter.of(Scope.MINE), all, focus));
        assertEquals(List.of("n1"), ids(StoryFilter.of(Scope.THIS), all, focus));
        assertEquals(List.of("n1", "n2", "n3"), ids(StoryFilter.of(Scope.THIS), all, Focus.none()));
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.ALL).withThemes(Set.of("Zinsen")), all, focus));
        assertEquals(List.of("n1", "n2"), ids(StoryFilter.of(Scope.ALL).withPeriod(NewsPeriod.TODAY), all, focus));
        assertEquals(List.of("n3"), ids(StoryFilter.of(Scope.ALL).withText("musterhausen BESUCHT"), all, focus));
        MarketPart europe = new MarketPart(MarketScope.ALL.withPlace(StoryRegion.place(Set.of(StoryRegion.EUROPE)).orElseThrow()), Set.of(), isin -> Optional.empty());
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.ALL).with(europe).withText("leitzins"), all, focus));
        assertEquals(List.of("n2"), ids(StoryFilter.of(Scope.THIS), all, new Focus("X", "", "Leitzins", "", Set.of(), "Leitzins")));
    }

    private List<String> ids(StoryFilter filter, List<NewsStory> stories, Focus focus) {
        return filter.apply(stories, focus, NewsInGerman.none(), clock.now, BERLIN).stream().map(NewsStory::id).toList();
    }
}
