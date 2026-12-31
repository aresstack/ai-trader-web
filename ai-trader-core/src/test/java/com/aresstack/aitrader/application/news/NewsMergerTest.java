package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsComparison;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsExclusivity;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic data only: publishers, titles and addresses are invented. */
class NewsMergerTest {
    private static final Instant NOON = Instant.parse("2026-03-02T12:00:00Z");
    private final NewsMerger merger = new NewsMerger();

    private static ExternalNewsItem item(String title, String publisher, String url, Instant time) {
        return new ExternalNewsItem("testfeed", NewsKind.NEWS, title, publisher, "en", url, time, null, NOON,
                List.of(NewsLink.market()));
    }

    private static NewsMerger.External external(NewsSourceState state, ExternalNewsItem... items) {
        return new NewsMerger.External("testfeed", "Testfeed", List.of(items), state);
    }

    private static NewsHeadline headline(String id, String title, Instant time) {
        return new NewsHeadline(id, time, title, "TESTWIRE", List.of("DEMO1"), List.of());
    }

    /** T06: the same article through two sources appears once with both proofs; an independent report stays retrievable. */
    @Test void sameArticleThroughTwoSourcesAppearsOnceWithBothProofs() {
        var result = merger.merge(
                List.of(headline("c1", "Demo AG raises outlook for the year", NOON),
                        headline("c0", "Older synthetic headline", NOON.minusSeconds(86_400))),
                NewsSourceState.ok(NOON),
                external(NewsSourceState.ok(NOON),
                        item("Demo AG raises outlook for the year", "TESTWIRE", "https://wire.example.test/a1?utm_source=feed",
                                NOON.plusSeconds(600)),
                        item("Demo AG lifts its annual outlook after strong quarter", "Example Daily",
                                "https://daily.example.test/demo-outlook", NOON.plusSeconds(3_600))));

        List<NewsEntry> entries = result.entries();
        NewsEntry shared = entries.stream().filter(entry -> entry.id().equals("c1")).findFirst().orElseThrow();
        assertEquals(2, shared.evidence().size(), "one entry, two proofs");
        assertTrue(shared.carriedBy(NewsMerger.COMDIRECT));
        assertTrue(shared.carriedBy("testfeed"));
        assertEquals(NewsExclusivity.SHARED, shared.exclusivity());
        assertEquals("https://wire.example.test/a1?utm_source=feed", shared.url());
        assertEquals(1, entries.stream().filter(entry -> entry.headline().headline().startsWith("Demo AG raises")).count());

        NewsEntry independent = entries.stream().flatMap(entry -> java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(entry), entry.similar().stream()))
                .filter(entry -> entry.headline().source().equals("Example Daily")).findFirst().orElseThrow();
        assertEquals("https://daily.example.test/demo-outlook", independent.url(), "independent report keeps its link");
        assertEquals(1, result.comparison().source("testfeed").duplicates());
    }

    @Test void sameAddressListedTwiceIsOneArticleAndKeepsBothLinks() {
        ExternalNewsItem market = item("Synthetic market wrap", "Example Daily", "https://daily.example.test/wrap?utm_medium=rss", NOON);
        ExternalNewsItem company = item("Synthetic market wrap", "Example Daily", "https://daily.example.test/wrap", NOON)
                .withLinks(List.of(NewsLink.company("DEMO", false)));
        var result = merger.merge(List.of(headline("c1", "Etwas ganz anderes", NOON.minusSeconds(7_200))),
                NewsSourceState.ok(NOON), external(NewsSourceState.ok(NOON), market, company));
        NewsEntry entry = result.entries().stream().filter(e -> e.id().startsWith("ext:")).findFirst().orElseThrow();
        assertEquals(1, entry.evidence().size());
        assertEquals(2, entry.links().size());
        assertTrue(entry.uncertainLink(), "an unverified symbol stays marked");
        assertEquals(1, result.comparison().source("testfeed").duplicates());
    }

    @Test void similarReportsOfDifferentPublishersAreBundledUpdatesOfOnePublisherAreNot() {
        var result = merger.merge(List.of(headline("c1", "Unrelated synthetic item", NOON.minusSeconds(40_000))),
                NewsSourceState.ok(NOON), external(NewsSourceState.ok(NOON),
                        item("Demo Corp shares slide after weak holiday sales forecast", "Alpha Wire",
                                "https://alpha.example.test/1", NOON),
                        item("Demo Corp shares slide on weak holiday sales forecast", "Beta Post",
                                "https://beta.example.test/1", NOON.plusSeconds(1_800)),
                        item("Demo Corp shares slide after weak holiday sales forecast, analysts react", "Alpha Wire",
                                "https://alpha.example.test/2", NOON.plusSeconds(10_800))));
        List<NewsEntry> external = result.entries().stream().filter(entry -> !entry.carriedBy(NewsMerger.COMDIRECT)).toList();
        assertEquals(2, external.size(), "the update of the same publisher stays its own row");
        NewsEntry lead = external.stream().filter(entry -> !entry.similar().isEmpty()).findFirst().orElseThrow();
        assertEquals("Alpha Wire", lead.headline().source());
        assertEquals("Beta Post", lead.similar().get(0).headline().source());
        assertEquals("https://beta.example.test/1", lead.similar().get(0).url());
    }

    /** T07: an outage of one source must not produce alleged exclusivity. */
    @Test void comdirectOutageProducesNoExclusiveArticles() {
        var result = merger.merge(List.of(), NewsSourceState.failed("Verbindung getrennt"),
                external(NewsSourceState.ok(NOON),
                        item("Synthetic one", "Alpha Wire", "https://alpha.example.test/1", NOON),
                        item("Synthetic two", "Beta Post", "https://beta.example.test/2", NOON)));
        NewsComparison comparison = result.comparison();
        assertFalse(comparison.complete());
        assertEquals(0, comparison.source("testfeed").additional());
        assertEquals(2, comparison.source("testfeed").unverified());
        assertTrue(result.entries().stream().allMatch(entry -> entry.exclusivity() == NewsExclusivity.UNVERIFIED));
        assertTrue(comparison.describe().contains("Abgleich unvollständig"));
        assertTrue(comparison.source(NewsMerger.COMDIRECT).failed());
    }

    @Test void anEmptyComdirectAnswerIsNoProofOfExclusivityEither() {
        var result = merger.merge(List.of(), NewsSourceState.ok(NOON),
                external(NewsSourceState.ok(NOON), item("Synthetic one", "Alpha Wire", "https://alpha.example.test/1", NOON)));
        assertFalse(result.comparison().complete());
        assertEquals(NewsExclusivity.UNVERIFIED, result.entries().get(0).exclusivity());
    }

    /** T07, other direction: when the additional source fails, comdirect articles are not called exclusive. */
    @Test void outageOfTheAdditionalSourceLeavesComdirectUntouchedAndClaimsNothing() {
        var result = merger.merge(List.of(headline("c1", "Synthetische Meldung", NOON)), NewsSourceState.ok(NOON),
                external(NewsSourceState.failed("HTTP 503")));
        assertEquals(1, result.entries().size());
        assertEquals("c1", result.entries().get(0).id());
        assertFalse(result.comparison().complete());
        assertEquals(0, result.comparison().source(NewsMerger.COMDIRECT).additional());
        assertEquals("HTTP 503", result.comparison().source("testfeed").failure());
    }

    @Test void onlyArticlesInsideTheComdirectSnapshotCountAsAdditional() {
        var result = merger.merge(List.of(headline("c1", "Synthetische Meldung", NOON)), NewsSourceState.ok(NOON),
                external(NewsSourceState.ok(NOON),
                        item("Synthetic inside the window", "Alpha Wire", "https://alpha.example.test/in", NOON.plusSeconds(60)),
                        item("Synthetic before the snapshot starts", "Alpha Wire", "https://alpha.example.test/old",
                                NOON.minusSeconds(86_400))));
        assertTrue(result.comparison().complete());
        assertEquals(1, result.comparison().source("testfeed").additional());
        assertEquals(1, result.comparison().source("testfeed").unverified());
        assertEquals(NOON, result.comparison().windowStart());
    }

    @Test void aDayWithoutTimeGetsNoInventedTimeOfDay() {
        ExternalNewsItem dayOnly = new ExternalNewsItem("testfeed", NewsKind.BLOG, "Synthetic blog post", "Blog X", "en",
                "https://blog.example.test/p", null, LocalDate.of(2026, 2, 27), NOON, List.of(NewsLink.market()));
        var result = merger.merge(List.of(headline("c1", "Synthetische Meldung", NOON)), NewsSourceState.ok(NOON),
                external(NewsSourceState.ok(NOON), dayOnly));
        NewsEntry entry = result.entries().stream().filter(e -> e.id().startsWith("ext:")).findFirst().orElseThrow();
        assertEquals(NewsTimePrecision.DAY, entry.precision());
        assertEquals(NewsKind.BLOG, entry.kind());
        assertEquals(NewsExclusivity.UNVERIFIED, entry.exclusivity(), "without a time the article cannot be placed in the window");
    }

    /** Whoever remembers what was told knows an article again after another source had it as well. */
    @Test void anArticleKeepsEveryIdItEverHad() {
        ExternalNewsItem outside = item("Demo AG raises outlook for the year", "TESTWIRE", "https://wire.example.test/a1", NOON.plusSeconds(600));
        NewsEntry before = merger.merge(List.of(), NewsSourceState.ok(NOON), external(NewsSourceState.ok(NOON), outside)).entries().getFirst();
        NewsEntry after = merger.merge(List.of(headline("c1", "Demo AG raises outlook for the year", NOON)), NewsSourceState.ok(NOON),
                external(NewsSourceState.ok(NOON), outside)).entries().getFirst();
        assertTrue(before.id().startsWith("ext:"));
        assertEquals("c1", after.id());
        assertEquals(java.util.Set.of("c1", before.id()), NewsMerger.ids(after));
        assertEquals(java.util.Set.of(before.id()), NewsMerger.ids(before));
        assertEquals(java.util.Set.of("c0", "c1", before.id()), NewsMerger.ids(InventedNews.entry("c0", NOON, "Demo AG", "TESTWIRE").with(null, List.of(after))));
    }

    @Test void aHeadlineThatRepeatsAnotherIsAlike() {
        assertTrue(NewsMerger.alike("Demo AG hebt Prognose an", "Demo AG hebt Prognose an!"));
        assertTrue(NewsMerger.alike("Demo AG hebt Prognose für das Jahr an", "ROUNDUP: Demo AG hebt Prognose für das Jahr an"));
        assertFalse(NewsMerger.alike("Demo AG hebt Prognose an", "Demo AG mit Gewinnsprung im dritten Quartal"));
    }
}
