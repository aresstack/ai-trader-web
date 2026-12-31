package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic data only. */
class CombinedNewsTest {
    private static final Instant START = Instant.parse("2026-03-02T12:00:00Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(START);
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final Instrument demo = new Instrument("DEMO1", "Demo AG", "TST", "USD");
    private final List<NewsHeadline> feed = List.of(new NewsHeadline("c1", START, "Synthetische Meldung", "TESTWIRE",
            List.of("DEMO1"), List.of()));

    /** A scriptable source: lists can change, fail or come back empty. */
    private final class Source implements ExternalNewsPort {
        List<ExternalNewsItem> market = new ArrayList<>();
        List<ExternalNewsItem> company = new ArrayList<>();
        RuntimeException failure;
        int calls;

        @Override public String provider() { return "testfeed"; }
        @Override public String label() { return "Testfeed"; }
        @Override public List<ExternalNewsItem> marketNews(Instant at) {
            calls++;
            if (failure != null) throw failure;
            return market;
        }
        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) {
            calls++;
            if (failure != null) throw failure;
            return company;
        }
    }

    private ExternalNewsItem item(String title, String url, NewsLink link) {
        return new ExternalNewsItem("testfeed", NewsKind.NEWS, title, "Alpha Wire", "en", url, now.get(), null, now.get(),
                List.of(link));
    }

    private CombinedNews.Result all(CombinedNews news) {
        return news.combine(feed, NewsSourceState.ok(now.get()));
    }

    private CombinedNews.Result about(CombinedNews news, Instrument instrument) {
        return news.about(feed, NewsSourceState.ok(now.get()), instrument, source -> true);
    }

    private static List<String> titles(CombinedNews.Result result) {
        return result.entries().stream().map(entry -> entry.headline().headline()).toList();
    }

    /** T14: a failing additional module leaves the broker news usable. */
    @Test void failingSourceLeavesTheBrokerHeadlinesUntouched() {
        Source source = new Source();
        source.failure = new IllegalStateException("Seite nicht erreichbar");
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        for (CombinedNews.Result result : List.of(all(news), about(news, demo))) {
            assertEquals(List.of("c1"), result.entries().stream().map(NewsEntry::id).toList());
            assertEquals(NewsSourceState.Status.FAILED, result.externalState().status());
            assertFalse(result.comparison().complete());
            assertTrue(result.comparison().describe().contains("Seite nicht erreichbar"));
        }
    }

    @Test void aSourceWithoutGeneralNewsIsNoFailure() {
        Source source = new Source();
        source.failure = new NotCovered("gibt es nur zu einzelnen Unternehmen");
        CombinedNews.Result result = all(new CombinedNews(source, null, null, clock, Duration.ofMinutes(5)));
        assertEquals(NewsSourceState.Status.OFF, result.externalState().status());
        assertEquals("Testfeed: gibt es nur zu einzelnen Unternehmen", result.sources().getFirst().describe());
    }

    @Test void aFailingBrokerFeedIsReportedAndTheAdditionalSourceStillShows() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        CombinedNews.Result result = news.combine(List.of(), NewsSourceState.failed("getrennt"));
        assertEquals(1, result.entries().size());
        assertEquals(0, result.comparison().source("testfeed").additional(), "no exclusivity without the broker feed");
    }

    @Test void aSelectedUsIndexGetsTheGeneralNewsOfTheUsMarket() {
        Source source = new Source();
        source.market.add(item("Synthetic Wall Street item", "https://alpha.example.test/us", NewsLink.market("us")));
        source.market.add(item("Synthetic item without a country", "https://alpha.example.test/any", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        Instrument usIndex = new Instrument("IDX1", "Demo Industrial Average", "IX", "", "US0000000001", "", java.math.BigDecimal.ONE,
                List.of(), "", "Index");
        Instrument germanIndex = new Instrument("IDX2", "Demo Leitindex", "IX", "", "DE0000000002", "", java.math.BigDecimal.ONE,
                List.of(), "", "Index");

        assertEquals(List.of(), titles(about(news, usIndex)), "a question about one security asks for no general list");
        assertEquals(0, source.calls);
        all(news);
        CombinedNews.Result us = about(news, usIndex);
        assertEquals(List.of("Synthetic Wall Street item"), titles(us));
        assertTrue(us.entries().getFirst().headline().mentions("IDX1"));
        assertEquals(List.of(), titles(about(news, germanIndex)));
        assertEquals(1, source.calls);
    }

    @Test void whatOneSourceBringsAnewIsThereWithoutAskingTheOthers() {
        Source other = new Source();
        other.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        List<ExternalNewsItem> orders = new ArrayList<>();
        ExternalNewsPort subscriptions = new ExternalNewsPort() {
            @Override public String provider() { return "abo"; }
            @Override public String label() { return "Abos"; }
            @Override public List<ExternalNewsItem> marketNews(Instant at) {
                if (orders.isEmpty()) throw new SwitchedOff("Kein Abo eingerichtet.");
                return List.copyOf(orders);
            }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) { return List.of(); }
        };
        CombinedNews news = new CombinedNews(other, List.of(subscriptions), null, null, clock, Duration.ofMinutes(10));
        assertEquals(1, news.combine(List.of(), NewsSourceState.ok(START)).entries().size());
        orders.add(item("Synthetic order item", "https://alpha.example.test/order", NewsLink.market()).withProvider("abo/abo-1/1767"));
        assertEquals(1, news.combine(List.of(), NewsSourceState.ok(START)).entries().size(), "each source is read again after its time only");

        now.set(START.plus(Duration.ofHours(3)));
        CombinedNews.Result again = news.combineAgain("abo", List.of(), NewsSourceState.ok(START));
        assertEquals(2, again.entries().size());
        assertEquals(1, other.calls, "due since long, and still not asked: nobody waits for it now");
        assertEquals(NewsSourceState.Status.OK, again.sources().get(0).state().status());
        assertEquals(START, again.sources().get(0).state().asOf());
        assertEquals("Abos", news.labelOf("abo/abo-1/1767"), "an order is named like all of them");
        assertEquals("about", news.labelOf("about"), "and not everything that begins alike");
        assertEquals(2, news.combine(List.of(), NewsSourceState.ok(START)).entries().size(), "whoever asks next gets it as well");
        assertEquals(2, other.calls);
    }

    @Test void emptyPageKeepsTheLastValidListAndWarns() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        assertEquals(NewsSourceState.Status.OK, all(news).externalState().status());

        source.market = new ArrayList<>();
        now.set(START.plusSeconds(600));
        CombinedNews.Result stale = all(news);
        assertEquals(NewsSourceState.Status.STALE, stale.externalState().status());
        assertEquals(START, stale.externalState().asOf());
        assertEquals(2, stale.entries().size(), "last valid list stays visible");
        assertTrue(stale.comparison().source("testfeed").failure().contains("letzter gültiger Stand"));
    }

    @Test void firstObservationSurvivesRefreshesAndTheSourceIsNotAskedTooOften() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        all(news);
        all(news);
        assertEquals(1, source.calls, "second request inside the interval is served from the stored list");

        now.set(START.plusSeconds(3_600));
        source.market = new ArrayList<>(List.of(
                item("Synthetic market item", "https://alpha.example.test/m?utm_source=later", NewsLink.market())));
        CombinedNews.Result later = all(news);
        NewsEntry entry = later.entries().stream().filter(e -> e.id().startsWith("ext:")).findFirst().orElseThrow();
        assertEquals(START, entry.firstSeen());
        assertEquals(2, source.calls);
    }

    @Test void companyNewsNeedAnAssignedSymbolAndCarryItsCertainty() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        source.company.add(item("Synthetic company item", "https://alpha.example.test/c", NewsLink.company("DEMO", true)));

        CombinedNews without = new CombinedNews(source, null, SymbolLookup.none(), clock, Duration.ofMinutes(5));
        CombinedNews.Result none = about(without, demo);
        assertFalse(none.symbol().known());
        assertEquals(List.of("Synthetische Meldung"), titles(none), "no symbol, no company news: nothing is guessed");
        assertEquals(0, source.calls);

        CombinedNews guessed = new CombinedNews(source, null, instrument -> new SymbolMatch("demo", false, "Anzeige-Symbol"),
                clock, Duration.ofMinutes(5));
        CombinedNews.Result result = about(guessed, demo);
        assertEquals(Set.of("Synthetische Meldung", "Synthetic company item"), Set.copyOf(titles(result)), "and none about anything else");
        NewsEntry company = result.entries().stream().filter(e -> e.headline().headline().contains("company")).findFirst().orElseThrow();
        assertTrue(company.headline().mentions("DEMO1"), "instrument filter finds the article");
        assertTrue(company.uncertainLink());
    }

    /** The same report at the broker and at a source is one, also where only the source says whom it is about. */
    @Test void aReportTheBrokerHasAsWellKeepsItsId() {
        Source source = new Source();
        source.company.add(item("Synthetic shared item", "https://alpha.example.test/shared", NewsLink.company("DEMO", true)));
        CombinedNews news = new CombinedNews(source, null, instrument -> new SymbolMatch("DEMO", true, ""), clock, Duration.ofMinutes(5));
        List<NewsHeadline> broker = List.of(feed.getFirst(), new NewsHeadline("c2", START, "Synthetic shared item", "TESTWIRE", List.of(), List.of()),
                new NewsHeadline("c3", START, "Something else entirely", "TESTWIRE", List.of(), List.of()));
        CombinedNews.Result result = news.about(broker, NewsSourceState.ok(START), demo, any -> true);
        assertEquals(Set.of("c1", "c2"), result.entries().stream().map(NewsEntry::id).collect(java.util.stream.Collectors.toSet()));
    }

    /** A source that allows few questions is left alone; what it said before still counts. */
    @Test void aQuestionAboutACompanyAsksOnlyWhomItMay() {
        Source free = new Source();
        free.failure = new IllegalStateException("antwortet nicht");
        Other scarce = new Other() {
            @Override public boolean scarce() { return true; }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) {
                asked++;
                return List.of(item("Synthetic scarce item", "https://alpha.example.test/scarce", NewsLink.company("DEMO", true)));
            }
        };
        CombinedNews news = new CombinedNews(free, List.of(scarce), null, instrument -> new SymbolMatch("DEMO", true, ""), clock, Duration.ofMinutes(5));
        CombinedNews.Result light = news.about(List.of(), NewsSourceState.ok(START), demo, source -> !source.scarce());
        assertEquals(List.of(), light.entries());
        assertEquals(List.of("Testfeed: antwortet nicht"), light.silent());
        assertEquals(0, scarce.asked);
        assertEquals("", light.sources().getLast().state().message(), "nobody asked it, so nothing is wrong with it");

        CombinedNews.Result full = news.about(List.of(), NewsSourceState.ok(START), demo, ExternalNewsPort::scarce);
        assertEquals(List.of("Synthetic scarce item"), titles(full));
        assertEquals(List.of(), full.silent(), "only who was asked can have been silent");
        assertEquals(List.of("Synthetic scarce item"), titles(news.about(List.of(), NewsSourceState.ok(START), demo, source -> !source.scarce())));
        assertEquals(1, scarce.asked);
        assertTrue(news.shared(scarce).scarce());
    }

    /** A second source with its own id, e.g. the automatic feeds next to the hand-copied list. */
    private class Other implements ExternalNewsPort {
        List<ExternalNewsItem> market = new ArrayList<>();
        RuntimeException failure;
        int asked;

        @Override public String provider() { return "otherfeed"; }
        @Override public String label() { return "Zweitquelle"; }
        @Override public List<ExternalNewsItem> marketNews(Instant at) {
            if (failure != null) throw failure;
            return market;
        }
        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) {
            throw new IllegalStateException("liefert nur Marktmeldungen");
        }
    }

    /** T07/T14: a source that is not set up neither hides the working one nor makes the comparison incomplete. */
    @Test void oneWorkingSourceIsEnoughNextToAFailingOne() {
        Source finviz = new Source();
        finviz.failure = new IllegalStateException("kein Zugang eingerichtet");
        Other feeds = new Other();
        feeds.market.add(new ExternalNewsItem("otherfeed", NewsKind.NEWS, "Synthetic central bank item", "Test Bank", "en",
                "https://bank.example.test/a", now.get(), null, now.get(), List.of(NewsLink.market())));
        CombinedNews news = new CombinedNews(finviz, List.of(feeds), null, null, clock, Duration.ofMinutes(5));

        CombinedNews.Result result = all(news);

        assertEquals(2, result.entries().size());
        assertEquals(NewsSourceState.Status.OK, result.externalState().status());
        assertTrue(result.comparison().complete(), "the working source can be compared");
        assertEquals(CombinedNews.ADDITIONAL, news.externalProvider());
        assertEquals("Testfeed", news.importLabel());
        assertEquals("Zweitquelle", news.labelOf("otherfeed"));
        assertEquals(2, result.sources().size());
        assertEquals(NewsSourceState.Status.FAILED, result.sources().get(0).state().status());
        assertTrue(result.sources().get(0).describe().contains("kein Zugang eingerichtet"));
        assertEquals("Zweitquelle: 1 Meldungen", result.sources().get(1).describe());
    }

    @Test void allSourcesFailingIsReportedAsFailure() {
        Source finviz = new Source();
        finviz.failure = new IllegalStateException("kein Zugang eingerichtet");
        Other feeds = new Other();
        feeds.failure = new IllegalStateException("nicht erreichbar");
        CombinedNews news = new CombinedNews(finviz, List.of(feeds), null, null, clock, Duration.ofMinutes(5));
        CombinedNews.Result result = all(news);
        assertEquals(List.of("c1"), result.entries().stream().map(NewsEntry::id).toList());
        assertEquals(NewsSourceState.Status.FAILED, result.externalState().status());
        assertFalse(result.comparison().complete());
    }

    /** A list copied by hand stays next to the automatic source and is not replaced by its next read. */
    @Test void aCopiedListSurvivesTheAutomaticSource() {
        Source finviz = new Source();
        finviz.failure = new IllegalStateException("kein Zugang eingerichtet");
        Other feeds = new Other();
        feeds.market.add(new ExternalNewsItem("otherfeed", NewsKind.NEWS, "Synthetic feed item", "Test Bank", "en",
                "https://bank.example.test/b", now.get(), null, now.get(), List.of(NewsLink.market())));
        CombinedNews news = new CombinedNews(finviz, List.of(feeds), null, null, clock, Duration.ofMinutes(5));
        news.importListing(null, List.of(item("Synthetic copied item", "https://alpha.example.test/copied", NewsLink.market())));

        now.set(START.plus(Duration.ofMinutes(6)));
        CombinedNews.Result result = all(news);

        assertEquals(3, result.entries().size());
        assertEquals(NewsSourceState.Status.STALE, result.sources().get(0).state().status());
        assertEquals(1, result.sources().get(0).items());
    }

    @Test void readAgainLiftsTheWaitingTime() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/again", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        all(news);
        all(news);
        assertEquals(1, source.calls);
        news.readAgain();
        all(news);
        assertEquals(2, source.calls);
    }

    /** Switching a source off removes its items at once; an outage would keep the last valid list. */
    @Test void aSourceTheUserSwitchedOffNoLongerShowsItsLastList() {
        Source finviz = new Source();
        finviz.failure = new IllegalStateException("kein Zugang eingerichtet");
        Other feeds = new Other();
        feeds.market.add(new ExternalNewsItem("otherfeed", NewsKind.NEWS, "Synthetic feed item", "Test Bank", "en",
                "https://bank.example.test/off", now.get(), null, now.get(), List.of(NewsLink.market())));
        CombinedNews news = new CombinedNews(finviz, List.of(feeds), null, null, clock, Duration.ofMinutes(5));
        assertEquals(2, all(news).entries().size());

        feeds.failure = new ExternalNewsPort.SwitchedOff("Kein allgemeiner Feed eingeschaltet.");
        news.readAgain();
        CombinedNews.Result off = all(news);
        assertEquals(List.of("c1"), off.entries().stream().map(NewsEntry::id).toList());
        assertEquals(NewsSourceState.Status.OFF, off.sources().get(1).state().status());
        CombinedNews.Result again = all(news);
        assertEquals(1, again.entries().size(), "also within the waiting time");
        assertEquals(NewsSourceState.Status.OFF, again.sources().get(1).state().status(), "and it still counts as switched off, not as failing");

        feeds.failure = null;
        news.readAgain();
        assertEquals(2, all(news).entries().size());
    }

    /** KeePass is not open yet: nobody was asked, so nothing failed, and what was read before stays on screen. */
    @Test void aSourceThatWaitsForItsKeyKeepsItsLastList() {
        Source finviz = new Source();
        finviz.failure = SourceTrouble.waiting(SourceNeed.Kind.KEY, "kein Zugang");
        Other keyed = new Other();
        keyed.market.add(new ExternalNewsItem("otherfeed", NewsKind.NEWS, "Synthetic keyed item", "Test Bank", "en",
                "https://bank.example.test/keyed", now.get(), null, now.get(), List.of(NewsLink.market())));
        CombinedNews news = new CombinedNews(finviz, List.of(keyed), null, null, clock, Duration.ofMinutes(5));
        CombinedNews.Result first = all(news);
        assertEquals(NewsSourceState.Status.OFF, first.sources().get(0).state().status());
        assertEquals("Testfeed: kein Zugang", first.sources().get(0).describe());

        keyed.failure = SourceTrouble.waiting(SourceNeed.Kind.KEEPASS, "KeePass antwortet nicht");
        news.readAgain();
        CombinedNews.Result waiting = all(news);
        assertEquals(2, waiting.entries().size());
        assertEquals(NewsSourceState.Status.STALE, waiting.sources().get(1).state().status());
        assertEquals("KeePass antwortet nicht", waiting.sources().get(1).state().message());

        keyed.failure = SourceTrouble.refused(SourceNeed.Kind.KEY, "lehnt den Schlüssel ab");
        now.set(START.plus(Duration.ofMinutes(6)));
        assertEquals("lehnt den Schlüssel ab", all(news).sources().get(1).state().message());
    }

    /** A source that takes its time and counts how often it is asked. */
    private final class Slow implements ExternalNewsPort {
        final AtomicInteger asked = new AtomicInteger();
        final CountDownLatch reading = new CountDownLatch(1), go = new CountDownLatch(1);

        @Override public String provider() { return "slowfeed"; }
        @Override public String label() { return "Langsame Quelle"; }
        @Override public List<ExternalNewsItem> marketNews(Instant at) {
            asked.incrementAndGet();
            reading.countDown();
            try {
                go.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return List.of(item("Synthetic slow item", "https://alpha.example.test/slow", NewsLink.market()));
        }
        @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) { return List.of(); }
    }

    /** A window and an advisor want the same news at the same moment: the source hears of it once. */
    @Test void whoeverAsksWhileASourceIsBeingReadWaitsForThatAnswer() throws Exception {
        Slow source = new Slow();
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        ExternalNewsPort shared = news.shared(source);
        CompletableFuture<CombinedNews.Result> window = CompletableFuture.supplyAsync(() -> all(news));
        assertTrue(source.reading.await(10, TimeUnit.SECONDS));
        CompletableFuture<List<ExternalNewsItem>> advisor = CompletableFuture.supplyAsync(() -> shared.marketNews(now.get()));
        Thread.sleep(50);
        assertFalse(advisor.isDone());
        source.go.countDown();
        assertEquals(2, window.get(10, TimeUnit.SECONDS).entries().size());
        assertEquals(1, advisor.get(10, TimeUnit.SECONDS).size());
        assertEquals(1, source.asked.get());
    }

    /** What the user ordered while a source was being read is not in that answer, so the next one asks again. */
    @Test void aWishToReadAgainDuringAReadingIsNotLost() throws Exception {
        Slow source = new Slow();
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        CompletableFuture<CombinedNews.Result> reading = CompletableFuture.supplyAsync(() -> all(news));
        assertTrue(source.reading.await(10, TimeUnit.SECONDS));
        news.readAgain("slowfeed");
        source.go.countDown();
        reading.get(10, TimeUnit.SECONDS);
        all(news);
        assertEquals(2, source.asked.get());
        all(news);
        assertEquals(2, source.asked.get());
    }

    /** A source that looks for a company by its name may have found another one of that name; that is not lost on the way. */
    @Test void whatASourceOnlyGuessedStaysAGuess() {
        Source source = new Source();
        source.company.add(item("Synthetic farm sold", "https://alpha.example.test/farm", NewsLink.company("TST", false)));
        source.company.add(item("Synthetic figures", "https://alpha.example.test/figures", NewsLink.company("TST", true)));
        source.company.add(item("Synthetic item without a link", "https://alpha.example.test/plain", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, instrument -> new SymbolMatch("TST", true, ""), clock, Duration.ofMinutes(5));
        List<NewsEntry> entries = news.about(List.of(), NewsSourceState.ok(START), demo, any -> true).entries();
        assertEquals(List.of("Synthetic farm sold"), entries.stream().filter(NewsEntry::uncertainLink).map(entry -> entry.headline().headline()).toList());
        assertTrue(entries.stream().allMatch(entry -> entry.headline().mentions("DEMO1")), "the filter for the security finds all three");
    }

    /** Whoever reads a source on their own gets what was read for all, and the reason when there is nothing new. */
    @Test void aSharedSourceAnswersFromTheListsReadForEverybody() {
        Source source = new Source();
        source.company.add(item("Synthetic company item", "https://alpha.example.test/company", NewsLink.company("TST", true)));
        CombinedNews news = new CombinedNews(source, null, instrument -> new SymbolMatch("TST", true, ""), clock, Duration.ofMinutes(5));
        ExternalNewsPort shared = news.shared(source);
        assertEquals("testfeed", shared.provider());
        assertEquals("Testfeed", shared.label());
        all(news);
        about(news, demo);
        assertEquals(2, source.calls);
        assertEquals(List.of("Synthetic company item"), shared.companyNews("TST", now.get()).stream().map(ExternalNewsItem::title).toList());
        assertEquals(List.of(), shared.marketNews(now.get()), "an empty list is an answer");
        assertEquals(2, source.calls);

        now.set(START.plus(Duration.ofMinutes(6)));
        source.failure = new IllegalStateException("zu viele Abfragen (HTTP 429)");
        assertEquals("zu viele Abfragen (HTTP 429)", assertThrows(IllegalStateException.class, () -> shared.companyNews("TST", now.get())).getMessage());
        assertEquals(3, source.calls);
        CombinedNews.Result window = about(news, demo);
        assertEquals(3, source.calls, "the list that was refused a moment ago is not asked for again");
        assertEquals(2, window.entries().size(), "and what it had is still there");
        assertEquals(List.of("Testfeed: zu viele Abfragen (HTTP 429)"), window.silent());

        now.set(START.plus(Duration.ofMinutes(12)));
        source.failure = new ExternalNewsPort.SwitchedOff("Abgeschaltet.");
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> shared.companyNews("TST", now.get()));
    }
}
