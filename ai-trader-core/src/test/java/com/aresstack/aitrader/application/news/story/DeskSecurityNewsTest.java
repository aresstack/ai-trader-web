package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.SecurityNews.Effort;
import com.aresstack.aitrader.application.news.SecurityNews.Found;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What every part of the program is told about a security: the stories of the news window, however many ask, however many
 * sources there are and whatever one of them does. Everything is invented.
 */
class DeskSecurityNewsTest extends NewsDeskBench {
    private static final Instrument OTHER = share("DEMOMUSTER04", "Kleinwerk"), WARRANT = new Instrument("DEMOCALL", "Call auf Mustermotoren", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "Optionsschein");
    private static final Instrument INDEX = new Instrument("IDX", "Musterindex", "", "", "US0000000001", "", BigDecimal.ONE, List.of(), "", "Index");
    private final Map<String, Instrument> underlyings = new HashMap<>(Map.of(WARRANT.id(), SHARE));
    private final ProductLinks links = new ProductLinks() {
        @Override public ProductLink find(Instrument instrument) {
            Instrument underlying = underlyings.get(instrument.id());
            return underlying == null ? ProductLink.itself(instrument) : ProductLink.searching(instrument).to(underlying, Optional.empty());
        }

        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
    };

    private static Instrument share(String id, String name) {
        return new Instrument(id, name, "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    @Override protected String symbol(Instrument instrument) {
        return instrument.id().equals(MOTOREN) ? "MUST" : instrument.id();
    }

    /** What the news window shows under "Dieser Wert". */
    private Focus focus(Instrument instrument) {
        Instrument subject = links.subject(instrument);
        return subject.isIndex() ? new Focus(subject.id(), subject.isin(), subject.name(), "US", Set.of(), subject.name()) : new Focus(subject.id(), subject.id(), "", "", Set.of(), subject.name());
    }

    private SecurityNews news(NewsDesk desk) {
        return new DeskSecurityNews(desk, () -> links, this::focus);
    }

    private List<String> window(NewsDesk desk, Instrument instrument) {
        return StoryFilter.of(Scope.THIS).apply(desk.board().stories(), focus(instrument), NewsInGerman.none(), clock.now, BERLIN).stream().map(NewsStory::id).toList();
    }

    private Instant back(int days) {
        return clock.now.minus(Duration.ofDays(days));
    }

    private static List<String> ids(List<NewsEntry> entries) {
        return entries.stream().map(NewsEntry::id).toList();
    }

    private static List<String> titles(List<NewsEntry> entries) {
        return entries.stream().map(entry -> entry.headline().headline()).toList();
    }

    private static <T> List<T> together(int many, Supplier<T> question) throws Exception {
        List<CompletableFuture<T>> all = new ArrayList<>();
        for (int i = 0; i < many; i++) all.add(CompletableFuture.supplyAsync(question, task -> Thread.ofVirtual().start(task)));
        List<T> answers = new ArrayList<>();
        for (CompletableFuture<T> one : all) answers.add(one.get(20, TimeUnit.SECONDS));
        return answers;
    }

    /** What the user looks at asks everybody once; whoever comes after that reads the same and asks nobody. */
    @Test void whoeverAsksIsToldWhatTheWindowShowsAndEverySourceIsAskedOnce() throws Exception {
        Agency press = agency("Presse", false), exchange = agency("Boerse", false);
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        headline("n2", "EZB senkt Leitzins um 25 Basispunkte", Duration.ofHours(3));
        outside.add(item("Muster Motors raises full-year outlook", "https://demo.invalid/outlook", clock.now.minus(Duration.ofMinutes(12))));
        press.market.add(item("Sample Pharma recalls a drug in Europe", "https://demo.invalid/recall", clock.now.minus(Duration.ofHours(5))));
        press.company.add(item("Muster Motors opens a design studio", "https://demo.invalid/studio", clock.now.minus(Duration.ofHours(30))));
        exchange.company.add(item("Muster Motors to build plant in Portugal", "https://demo.invalid/plant", clock.now.minus(Duration.ofDays(3))));
        NewsDesk desk = desk();
        SecurityNews news = news(desk);

        List<Found> shown = together(5, () -> news.read(SHARE, back(7), Effort.FULL));

        List<String> window = window(desk, SHARE);
        assertEquals(3, window.size(), window.toString());
        assertEquals("n1", window.getFirst());
        for (Found one : shown) assertEquals(window, ids(one.entries()), "the page of a share, a plan, an advisor: all see the window's stories");
        assertEquals(List.of(), shown.getFirst().silent());
        assertTrue(shown.getFirst().reached());
        assertEquals(List.of("alles", "MUST"), press.asked);
        assertEquals(List.of("alles", "MUST"), exchange.asked);
        assertEquals(List.of(MOTOREN), brokerAsked);
        int broker = brokerRead.get(), wire = wireRead.get();

        assertEquals(window, ids(news.known(SHARE, back(7))));
        assertEquals(window, ids(news.read(SHARE, back(7), Effort.FREE).entries()), "a report of the day about many shares");
        assertEquals(window, ids(news.read(SHARE, back(7), Effort.SCARCE).entries()), "an alarm");
        assertEquals(List.of("n1"), ids(news.known(SHARE, back(1))).subList(0, 1));
        assertEquals(1, news.known(SHARE, back(1)).size());
        List<String> latest = ids(news.latest(back(7), Duration.ofMinutes(3)).entries());
        assertTrue(latest.containsAll(List.of("n1", "n2")), latest.toString());
        assertEquals(List.of("alles", "MUST"), press.asked);
        assertEquals(List.of("alles", "MUST"), exchange.asked);
        assertEquals(List.of(MOTOREN), brokerAsked);
        assertEquals(List.of(broker, wire), List.of(brokerRead.get(), wireRead.get()), "what is there is read without a question to anybody");
    }

    /** One story as an entry: its reports with every place they stand at. */
    @Test void aStoryIsOneEntryWithAllItsReports() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        outside.add(item("Muster Motors raises full-year outlook", "https://demo.invalid/outlook", clock.now.minus(Duration.ofMinutes(12))));
        NewsEntry story = news(desk()).known(SHARE, back(7)).getFirst();
        assertEquals("Mustermotoren hebt Prognose an", story.headline().headline());
        assertEquals("Agentur", story.headline().source());
        assertEquals(clock.now.minus(Duration.ofMinutes(20)), story.headline().time());
        assertTrue(story.headline().mentions(MOTOREN) && story.headline().mentions(SHARE.isin()));
        assertTrue(story.carriedBy(NewsMerger.COMDIRECT));
        assertEquals("", story.url(), "what the broker has is read in the program");
        assertFalse(story.uncertainLink());
        assertEquals(List.of("Muster Motors raises full-year outlook"), titles(story.similar()));
        assertEquals("https://demo.invalid/outlook", story.similar().getFirst().url());
        assertEquals("One more sentence.", story.similar().getFirst().evidence().getFirst().teaser());
    }

    /** The headlines are there, a provider refuses: whoever asks gets the headlines and hears of the refusal. */
    @Test void aRefusalTakesNoStoryAway() {
        Agency press = agency("Presse", false);
        press.refuses = "Presse meldet zu viele Abfragen (HTTP 429).";
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        Found found = news.read(SHARE, back(7), Effort.FREE);
        assertEquals(window(desk, SHARE), ids(found.entries()));
        assertTrue(ids(found.entries()).contains("n1"));
        assertEquals(List.of("Presse: Presse meldet zu viele Abfragen (HTTP 429)."), found.silent());
        assertTrue(found.reached());
        List<String> before = ids(found.entries());

        // Now nobody answers any more.
        clock.now = clock.now.plus(Duration.ofMinutes(12));
        online = false;
        outsideRefuses = "Der Drahtdienst antwortet nicht.";
        refusal = "comdirect lehnt den Abruf ab (HTTP 403).";
        Found out = news.latest(back(7), Duration.ofMinutes(3));
        assertFalse(out.reached());
        assertEquals(3, out.silent().size(), out.silent().toString());
        assertTrue(ids(out.entries()).contains("n1"));
        Found again = news.read(SHARE, back(7), Effort.FULL);
        assertEquals(before, ids(again.entries()));
        assertFalse(again.reached());
        assertEquals(before, ids(news.known(SHARE, back(7))));
    }

    @Test void howMuchTheSourcesAreAskedDependsOnWhoWantsToKnow() {
        Agency press = agency("Presse", false), rare = agency("Selten", true);
        pages.add(List.of(listed("p1", "Mustermotoren baut Werk in Portugal", Duration.ofDays(3))));
        rare.company.add(item("Muster Motors faces strike", "https://demo.invalid/strike", clock.now.minus(Duration.ofHours(4))));
        SecurityNews news = news(desk());
        press.asked.clear();
        rare.asked.clear();

        news.known(SHARE, back(7));
        assertEquals(List.of(), press.asked);
        news.read(SHARE, back(7), Effort.NONE);
        assertEquals(List.of(), press.asked);

        news.read(SHARE, back(7), Effort.FREE);
        assertEquals(List.of("MUST"), press.asked);
        assertEquals(List.of(), rare.asked, "one of many: whoever allows few questions is left alone");

        assertTrue(titles(news.read(SHARE, back(7), Effort.SCARCE).entries()).contains("Muster Motors faces strike"));
        assertEquals(List.of("MUST"), press.asked, "that was asked a moment ago");
        assertEquals(List.of("MUST"), rare.asked);
        assertEquals(List.of(), brokerAsked);
        assertEquals(List.of(), pagesRead);

        assertTrue(titles(news.read(SHARE, back(7), Effort.FULL).entries()).contains("Mustermotoren baut Werk in Portugal"));
        assertEquals(List.of("MUST"), press.asked);
        assertEquals(List.of("MUST"), rare.asked);
        assertEquals(List.of(MOTOREN), brokerAsked);
        assertEquals(List.of(0), pagesRead);
    }

    /** The user opens a share while a source takes its time over a whole list. */
    @Test void whatTheUserLooksAtDoesNotWaitForAList() throws Exception {
        Agency press = agency("Presse", false);
        CountDownLatch asked = new CountDownLatch(1), go = new CountDownLatch(1);
        press.meanwhile = what -> {
            if (!what.equals(OTHER.id())) return;
            asked.countDown();
            hold(go);
        };
        press.company.add(item("Muster Motors opens a design studio", "https://demo.invalid/studio", clock.now.minus(Duration.ofHours(30))));
        SecurityNews news = news(desk());
        CompletableFuture<Found> list = CompletableFuture.supplyAsync(() -> news.read(OTHER, back(7), Effort.FREE));
        assertTrue(asked.await(10, TimeUnit.SECONDS));
        CompletableFuture<Found> next = CompletableFuture.supplyAsync(() -> news.read(SHARE, back(7), Effort.FREE));

        Found shown = CompletableFuture.supplyAsync(() -> news.read(SHARE, back(7), Effort.FULL)).get(10, TimeUnit.SECONDS);

        assertEquals(List.of("Muster Motors opens a design studio"), titles(shown.entries()));
        assertFalse(list.isDone());
        assertEquals(titles(shown.entries()), titles(next.get(10, TimeUnit.SECONDS).entries()), "its turn in the list has come with that");
        go.countDown();
        list.get(10, TimeUnit.SECONDS);
        assertEquals(List.of("alles", OTHER.id(), "MUST"), press.asked);
    }

    private static void hold(CountDownLatch until) {
        try {
            until.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Test void theBrokersHeadlinesDoNotWaitForASlowSource() {
        Agency slow = agency("Langsam", false);
        CountDownLatch go = new CountDownLatch(1);
        slow.meanwhile = what -> hold(go);
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        NewsDesk desk = begin(look());
        SecurityNews news = news(desk);
        await(() -> ids(news.known(SHARE, back(7))).equals(List.of("n1")));
        assertTrue(desk.board().loading());
        go.countDown();
        await(() -> !desk.board().loading());
    }

    /** Before the login the broker cannot be asked; what a window wanted to know until then it gets by itself. */
    @Test void theBrokerIsAskedAboutTheSecurityOnceHeIsThere() {
        online = false;
        brokerAbout.put(MOTOREN, List.of(new NewsHeadline("a1", clock.now.minus(Duration.ofDays(12)), "Mustermotoren eröffnet Museum", "Agentur", List.of(MOTOREN))));
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        news.read(SHARE, back(20), Effort.FULL);
        assertEquals(List.of(), brokerAsked);
        online = true;
        desk.read();
        await(() -> ids(news.known(SHARE, back(20))).contains("a1"));
        assertEquals(List.of(MOTOREN), brokerAsked);
        desk.read(Duration.ZERO).join();
        assertEquals(List.of(MOTOREN), brokerAsked, "once is enough");
    }

    /** The alarms want what is new, and so does the list beside them: one look at the sources is enough for both. */
    @Test void oneLookServesWhoeverIsContentWithIt() throws Exception {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        SecurityNews news = news(desk());
        int once = brokerRead.get();
        news.latest(back(1), Duration.ofSeconds(30));
        assertEquals(once, brokerRead.get());
        clock.now = clock.now.plus(Duration.ofMinutes(3));
        headline("n2", "Kleinwerk meldet Insolvenz an", Duration.ofMinutes(1), OTHER.id());
        for (Found found : together(4, () -> news.latest(clock.now.minus(Duration.ofMinutes(5)), Duration.ofSeconds(30)))) assertEquals(List.of("n2"), ids(found.entries()));
        assertEquals(once + 1, brokerRead.get());
    }

    /** An alarm rings once for a report, whoever repeats it, and again for what somebody else has to say. */
    @Test void whatIsNewIsToldReportByReport() {
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(50), MOTOREN);
        headline("n2", "Mustermotoren hebt Prognose an", Duration.ofMinutes(30));
        headline("n3", "ROUNDUP: Mustermotoren mit Gewinnsprung im dritten Quartal", Duration.ofMinutes(10), MOTOREN);
        NewsDesk desk = desk();
        assertEquals(1, desk.board().stories().size(), "one story in the window");
        List<NewsEntry> latest = news(desk).latest(back(1), Duration.ofMinutes(3)).entries();
        assertEquals(List.of("n3", "n1"), ids(latest));
        assertEquals(List.of("n2"), ids(latest.getLast().similar()));
        assertTrue(latest.stream().allMatch(entry -> entry.headline().mentions(MOTOREN)), "tagged with the ISIN its headline names as well");
        assertEquals(List.of("n3"), ids(news(desk).latest(clock.now.minus(Duration.ofMinutes(20)), Duration.ofMinutes(3)).entries()), "what repeats an old report is no news");
    }

    /** What moves the market of an index is among its news, but no alarm on the index rings for it. */
    @Test void generalNewsBelongToAnIndexWithoutBeingAboutIt() {
        outside.add(item("Wall Street closes higher", "https://demo.invalid/close", clock.now.minus(Duration.ofHours(2)), NewsLink.market("US")));
        headline("n1", "Musterindex vor dem Verfallstag", Duration.ofHours(1), INDEX.id());
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        List<NewsEntry> found = news.read(INDEX, back(1), Effort.FULL).entries();
        assertEquals(window(desk, INDEX), ids(found));
        assertEquals(List.of("Musterindex vor dem Verfallstag", "Wall Street closes higher"), titles(found));
        assertEquals(List.of(NewsScope.COMPANY, NewsScope.MARKET), found.stream().map(entry -> entry.links().getFirst().scope()).toList());
        List<NewsEntry> latest = news.latest(back(1), Duration.ofMinutes(3)).entries();
        assertEquals(List.of("n1"), latest.stream().filter(entry -> entry.headline().mentions(INDEX.id())).map(NewsEntry::id).toList());
    }

    @Test void olderNewsComeFromTheDisk() {
        kept("museum", "Mustermotoren eröffnet Museum", Duration.ofDays(40), MOTOREN);
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        assertFalse(ids(news.known(SHARE, back(60))).contains("museum"));
        assertTrue(ids(news.read(SHARE, back(60), Effort.FREE).entries()).contains("museum"));
        assertFalse(window(desk, SHARE).contains("museum"), "a look through many securities fills no window");
        List<String> all = ids(news.read(SHARE, back(60), Effort.FULL).entries());
        assertEquals("museum", all.getLast());
        assertEquals(all, window(desk, SHARE), "what the user looks at is the same everywhere");
        assertFalse(ids(news.read(SHARE, back(30), Effort.FULL).entries()).contains("museum"));
    }

    /** Whoever trades a warrant wants to know about the share, and the sources know nothing of the warrant. */
    @Test void aWarrantHasTheNewsOfWhatItFollows() {
        Agency press = agency("Presse", false);
        headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(20), MOTOREN);
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        List<NewsEntry> found = news.read(WARRANT, back(7), Effort.FREE).entries();
        assertEquals(window(desk, SHARE), ids(found));
        assertTrue(found.stream().allMatch(entry -> entry.headline().mentions(WARRANT.id()) && entry.headline().mentions(MOTOREN)));
        assertEquals(List.of("alles", "MUST"), press.asked);
    }

    /** A source that looks for a company by its name may have found somebody else. */
    @Test void whatASourceFoundByTheNameIsUncertain() {
        agency("Suche", false).company.add(item("Plant opened with a party", "https://demo.invalid/party", clock.now.minus(Duration.ofHours(9)), NewsLink.company("MUST", false)));
        List<NewsEntry> found = news(desk()).read(SHARE, back(7), Effort.FREE).entries();
        NewsEntry party = found.stream().filter(entry -> entry.headline().headline().equals("Plant opened with a party")).findFirst().orElseThrow();
        assertTrue(party.uncertainLink());
        assertTrue(found.stream().filter(entry -> entry != party).noneMatch(NewsEntry::uncertainLink));
    }

    @Test void whoeverShowsTheNewsHearsOfThem() {
        NewsDesk desk = desk();
        SecurityNews news = news(desk);
        CountDownLatch told = new CountDownLatch(1);
        try (Subscription changes = news.onChange(told::countDown); Subscription watching = news.watch()) {
            headline("n1", "Mustermotoren hebt Prognose an", Duration.ofMinutes(1), MOTOREN);
            desk.read();
            await(() -> told.getCount() == 0);
            await(() -> ids(news.known(SHARE, back(7))).contains("n1"));
        }
        assertEquals(List.of(), news.known(null, back(7)));
        assertEquals(List.of(), news.read(null, back(7), Effort.FULL).entries());
    }
}
