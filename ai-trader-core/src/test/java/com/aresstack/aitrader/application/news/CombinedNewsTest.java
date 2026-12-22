package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.LiveNews;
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

    /** T14: a failing additional module leaves the broker news usable. */
    @Test void failingSourceLeavesTheBrokerHeadlinesUntouched() {
        Source source = new Source();
        source.failure = new IllegalStateException("Seite nicht erreichbar");
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        CombinedNews.Result result = news.load(new LiveNews(() -> feed), null, demo);
        assertEquals(List.of("c1"), result.entries().stream().map(NewsEntry::id).toList());
        assertEquals(NewsSourceState.Status.FAILED, result.externalState().status());
        assertFalse(result.comparison().complete());
        assertTrue(result.comparison().describe().contains("Seite nicht erreichbar"));
    }

    @Test void aFailingBrokerFeedIsReportedAndTheAdditionalSourceStillShows() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        CombinedNews.Result result = news.load(new LiveNews(() -> { throw new IllegalStateException("getrennt"); }), null, null);
        assertEquals(1, result.entries().size());
        assertEquals(0, result.comparison().source("testfeed").additional(), "no exclusivity without the broker feed");
    }

    @Test void emptyPageKeepsTheLastValidListAndWarns() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        assertEquals(NewsSourceState.Status.OK, news.combine(feed, NewsSourceState.ok(START), null).externalState().status());

        source.market = new ArrayList<>();
        now.set(START.plusSeconds(600));
        CombinedNews.Result stale = news.combine(feed, NewsSourceState.ok(now.get()), null);
        assertEquals(NewsSourceState.Status.STALE, stale.externalState().status());
        assertEquals(START, stale.externalState().asOf());
        assertEquals(2, stale.entries().size(), "last valid list stays visible");
        assertTrue(stale.comparison().source("testfeed").failure().contains("letzter gültiger Stand"));
    }

    @Test void firstObservationSurvivesRefreshesAndTheSourceIsNotAskedTooOften() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        CombinedNews news = new CombinedNews(source, null, null, clock, Duration.ofMinutes(5));
        news.combine(feed, NewsSourceState.ok(START), null);
        news.combine(feed, NewsSourceState.ok(START), null);
        assertEquals(1, source.calls, "second request inside the interval is served from the stored list");

        now.set(START.plusSeconds(3_600));
        source.market = new ArrayList<>(List.of(
                item("Synthetic market item", "https://alpha.example.test/m?utm_source=later", NewsLink.market())));
        CombinedNews.Result later = news.combine(feed, NewsSourceState.ok(now.get()), null);
        NewsEntry entry = later.entries().stream().filter(e -> e.id().startsWith("ext:")).findFirst().orElseThrow();
        assertEquals(START, entry.firstSeen());
        assertEquals(2, source.calls);
    }

    @Test void companyNewsNeedAnAssignedSymbolAndCarryItsCertainty() {
        Source source = new Source();
        source.market.add(item("Synthetic market item", "https://alpha.example.test/m", NewsLink.market()));
        source.company.add(item("Synthetic company item", "https://alpha.example.test/c", NewsLink.company("DEMO", true)));

        CombinedNews without = new CombinedNews(source, null, SymbolLookup.none(), clock, Duration.ofMinutes(5));
        CombinedNews.Result none = without.combine(feed, NewsSourceState.ok(START), demo);
        assertFalse(none.symbol().known());
        assertEquals(2, none.entries().size(), "no symbol, no company news: nothing is guessed");

        CombinedNews guessed = new CombinedNews(source, null, instrument -> new SymbolMatch("demo", false, "Anzeige-Symbol"),
                clock, Duration.ofMinutes(5));
        CombinedNews.Result result = guessed.combine(feed, NewsSourceState.ok(START), demo);
        NewsEntry company = result.entries().stream().filter(e -> e.headline().headline().contains("company")).findFirst().orElseThrow();
        assertTrue(company.headline().mentions("DEMO1"), "instrument filter finds the article");
        assertTrue(company.uncertainLink());

        NewsViewFilter onlyInstrument = new NewsViewFilter(NewsViewFilter.Origin.ALL, "DEMO1", false, false);
        assertEquals(2, onlyInstrument.apply(result.entries()).size());
        NewsViewFilter withMarket = new NewsViewFilter(NewsViewFilter.Origin.ALL, "DEMO1", false, true);
        assertEquals(3, withMarket.apply(result.entries()).size(), "market news are switched on separately");
        NewsViewFilter comdirect = new NewsViewFilter(NewsViewFilter.Origin.COMDIRECT, null, false, false);
        assertEquals(List.of("c1"), comdirect.apply(result.entries()).stream().map(NewsEntry::id).toList());
        NewsViewFilter additional = new NewsViewFilter(NewsViewFilter.Origin.ADDITIONAL, null, false, false);
        assertEquals(2, additional.apply(result.entries()).size());
    }
}
