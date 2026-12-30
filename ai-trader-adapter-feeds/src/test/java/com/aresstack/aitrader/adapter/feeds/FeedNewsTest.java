package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic feeds in the public RSS 2.0 and Atom layouts; publishers, titles and addresses are invented. */
class FeedNewsTest {
    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private final Map<String, String> pages = new LinkedHashMap<>();
    private final Map<String, Integer> status = new LinkedHashMap<>();
    private final List<String> requested = new ArrayList<>();
    private final FeedNews.Transport transport = address -> {
        requested.add(address.toString());
        if (status.containsKey(address.toString())) return new FeedNews.Response(status.get(address.toString()), "");
        String body = pages.get(address.toString());
        return body == null ? new FeedNews.Response(404, "") : new FeedNews.Response(200, body);
    };
    private final FeedSource rss = new FeedSource("alpha", "Alpha Bank", "https://alpha.example.test/press.xml", "", "en", "", true);
    private final FeedSource atom = new FeedSource("beta", "Beta Wire", "https://beta.example.test/all.atom",
            "https://beta.example.test/company?s={symbol}", "en", "", true);

    private static final String RSS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/">
              <channel>
                <title>Alpha Bank press</title>
                <link>https://alpha.example.test/</link>
                <item>
                  <title>Synthetic rate   decision &amp; outlook</title>
                  <link>https://alpha.example.test/press/1?utm_source=rss</link>
                  <pubDate>Tue, 10 Mar 2026 06:30:00 EST</pubDate>
                  <description>Text that must not be taken over.</description>
                </item>
                <item>
                  <title><![CDATA[Synthetic <b>minutes</b> published]]></title>
                  <guid isPermaLink="true">https://alpha.example.test/press/2</guid>
                  <pubDate>Mon, 09 Mar 2026 18:00:00 GMT</pubDate>
                </item>
                <item><title>No link at all</title></item>
                <item><title>Clock gone wrong</title><link>https://alpha.example.test/press/3</link>
                  <pubDate>Wed, 10 Mar 2027 09:30:00 GMT</pubDate></item>
                <item><title>Not a web address</title><link>javascript:alert(1)</link></item>
              </channel>
            </rss>
            """;

    private static final String ATOM = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Beta Wire</title>
              <entry>
                <title>Synthetic company announcement</title>
                <link rel="self" href="https://beta.example.test/api/9"/>
                <link rel="alternate" href="https://beta.example.test/news/9"/>
                <updated>2026-03-10T11:00:00Z</updated>
                <published>2026-03-10T10:45:00+01:00</published>
              </entry>
            </feed>
            """;

    @Test void readsRssItemsWithTitleLinkAndTimeOnly() {
        pages.put(rss.marketUrl(), RSS);
        List<ExternalNewsItem> items = new FeedNews(() -> List.of(rss), transport).marketNews(NOW);

        assertEquals(3, items.size(), "items without a web link are left out");
        ExternalNewsItem first = items.get(0);
        assertEquals("Synthetic rate decision & outlook", first.title());
        assertEquals("Alpha Bank", first.publisher());
        assertEquals("feeds", first.provider());
        assertEquals("en", first.language());
        assertEquals(Instant.parse("2026-03-10T11:30:00Z"), first.publishedAt());
        assertEquals("https://alpha.example.test/press/1", first.canonicalUrl());
        assertEquals(NewsScope.MARKET, first.links().get(0).scope());
        assertEquals("Synthetic minutes published", items.get(1).title());
        assertEquals("https://alpha.example.test/press/2", items.get(1).url());
        assertNull(items.get(2).publishedAt(), "a time in the future is not believed");
    }

    @Test void readsAtomAndCompanyFeedsForTheSymbol() {
        pages.put("https://beta.example.test/company?s=DEMO", ATOM);
        List<ExternalNewsItem> items = new FeedNews(() -> List.of(rss, atom), transport).companyNews("demo", NOW);

        assertEquals(List.of("https://beta.example.test/company?s=DEMO"), requested, "only feeds with a company address are asked");
        assertEquals(1, items.size());
        assertEquals("https://beta.example.test/news/9", items.get(0).url());
        assertEquals(Instant.parse("2026-03-10T09:45:00Z"), items.get(0).publishedAt());
        assertEquals(NewsScope.COMPANY, items.get(0).links().get(0).scope());
        assertEquals("DEMO", items.get(0).links().get(0).key());
    }

    /** T14 for feeds: one unreadable feed leaves the others in place and is named. */
    @Test void oneUnreadableFeedDoesNotHideTheOthers() {
        pages.put(rss.marketUrl(), RSS);
        status.put(atom.marketUrl(), 403);
        FeedNews news = new FeedNews(() -> List.of(rss, atom), transport);

        assertEquals(3, news.marketNews(NOW).size());
        assertTrue(news.accessNote().contains("Beta Wire (Abruf abgelehnt (HTTP 403))"), news.accessNote());

        status.clear();
        pages.put(atom.marketUrl(), ATOM);
        assertEquals(4, news.marketNews(NOW).size());
        assertFalse(news.accessNote().contains("nicht lesbar"), "a feed that reads again is no longer listed");
    }

    /** The register of data sources learns after each load what every feed brought, also when none could be read. */
    @Test void tellsAfterEachLoadHowEveryFeedWent() {
        List<List<FeedNews.Outcome>> told = new java.util.ArrayList<>();
        pages.put(rss.marketUrl(), RSS);
        status.put(atom.marketUrl(), 403);
        FeedNews news = new FeedNews(() -> List.of(rss, atom), transport, told::add);
        news.marketNews(NOW);
        assertEquals(1, told.size());
        assertEquals(List.of("Alpha Bank 3 ", "Beta Wire 0 Abruf abgelehnt (HTTP 403)"), told.get(0).stream()
                .map(outcome -> outcome.feed().label() + " " + outcome.items() + " " + outcome.failure()).toList());
        status.put(rss.marketUrl(), 500);
        assertThrows(IllegalStateException.class, () -> news.marketNews(NOW));
        assertEquals("HTTP 500", told.get(1).get(0).failure());
    }

    @Test void failsOnlyWhenNoFeedCouldBeRead() {
        pages.put(rss.marketUrl(), "<html><body>Wartung</body></html>");
        FeedNews news = new FeedNews(() -> List.of(rss, atom), transport);
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> news.marketNews(NOW));
        assertTrue(failure.getMessage().contains("Alpha Bank: Die Adresse liefert keinen RSS- oder Atom-Feed."), failure.getMessage());
        assertTrue(failure.getMessage().contains("Beta Wire: HTTP 404"), failure.getMessage());
        assertThrows(com.aresstack.aitrader.application.news.ExternalNewsPort.SwitchedOff.class,
                () -> new FeedNews(List::of, transport).marketNews(NOW), "no feed switched on is a choice, not an outage");
    }

    @Test void resolvesRelativeLinksAgainstXmlBaseAndTheFeedAddress() {
        pages.put(atom.marketUrl(), """
                <feed xmlns="http://www.w3.org/2005/Atom" xml:base="https://publisher.example.test/en/">
                  <entry><title>Synthetic relative entry</title><link href="news/results"/><updated>2026-03-10T11:00:00Z</updated></entry>
                  <entry><title>Synthetic rooted entry</title><link href="/top"/><updated>2026-03-10T11:00:00Z</updated></entry>
                </feed>
                """);
        pages.put(rss.marketUrl(), """
                <rss version="2.0"><channel><item><title>Synthetic relative item</title><link>/press/7</link></item></channel></rss>
                """);
        List<ExternalNewsItem> items = new FeedNews(() -> List.of(atom, rss), transport).marketNews(NOW);
        assertEquals(List.of("https://publisher.example.test/en/news/results", "https://publisher.example.test/top",
                "https://alpha.example.test/press/7"), items.stream().map(ExternalNewsItem::url).toList());
    }

    @Test void decodesFeedsInTheEncodingTheyName() {
        byte[] latin = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss><channel><title>Europäische Märkte</title></channel></rss>"
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(FeedHttp.decode(latin, "application/xml").contains("Europäische Märkte"));
        assertTrue(FeedHttp.decode(latin, "text/xml; charset=iso-8859-1").contains("Europäische Märkte"));
        byte[] utf = "\uFEFF<rss><channel><title>Europäische Märkte</title></channel></rss>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("<rss><channel><title>Europäische Märkte</title></channel></rss>", FeedHttp.decode(utf, "text/xml; charset=iso-8859-1"));
        assertTrue(FeedHttp.decode("<rss>Märkte</rss>".getBytes(java.nio.charset.StandardCharsets.UTF_8), "").contains("Märkte"));
    }

    @Test void refusesDocumentTypesAndExternalEntities() {
        pages.put(rss.marketUrl(), """
                <?xml version="1.0"?>
                <!DOCTYPE rss [<!ENTITY secret SYSTEM "file:///etc/hostname">]>
                <rss version="2.0"><channel><item><title>&secret;</title><link>https://alpha.example.test/x</link></item></channel></rss>
                """);
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new FeedNews(() -> List.of(rss), transport).marketNews(NOW));
        assertTrue(failure.getMessage().contains("nicht lesbar"));
    }

    @Test void ownFeedsNeedHttpsAndUseThePlaceholderForCompanies() {
        FeedSource market = FeedSource.own("", "https://www.gamma.example.test/feed.xml");
        assertEquals("gamma.example.test", market.label());
        assertTrue(market.companyUrl().isEmpty());
        FeedSource company = FeedSource.own("Gamma", "https://gamma.example.test/rss?symbol={symbol}");
        assertTrue(company.marketUrl().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> FeedSource.own("", "http://gamma.example.test/feed.xml"));
        assertThrows(IllegalArgumentException.class, () -> FeedSource.own("", "file:///etc/passwd"));
    }

    @Test void bundledFeedsAreValidAndCommercialWiresStayOff() {
        List<FeedSource> bundled = FeedCatalog.bundled();
        assertEquals(bundled.size(), bundled.stream().map(FeedSource::id).distinct().count());
        for (FeedSource source : bundled) {
            assertTrue(source.marketUrl().startsWith("https://"), source.id());
            assertFalse(source.terms().isBlank(), source.id());
            if (source.id().startsWith("prnewswire")) assertFalse(source.onByDefault());
        }
        assertTrue(bundled.stream().anyMatch(FeedSource::onByDefault));
    }

    @Test void readsCommonTimeFormats() {
        assertEquals(Instant.parse("2026-03-10T14:30:00Z"), FeedReader.time("Tue, 10 Mar 2026 14:30:00 +0000"));
        assertEquals(Instant.parse("2026-03-10T14:30:00Z"), FeedReader.time("Tue, 10 Mar 2026 14:30:00 UT"));
        assertEquals(Instant.parse("2026-03-10T14:30:00Z"), FeedReader.time("2026-03-10T14:30:00Z"));
        assertEquals(Instant.parse("2026-12-09T21:00:00Z"), FeedReader.time("Wed, 9 Dec 2026 21:00:00 GMT"));
        assertEquals(Instant.parse("2026-12-18T14:00:00Z"), FeedReader.time("Fri, 18 Dec 2026 15:00:00 +0100"));
        assertNull(FeedReader.time("gestern"));
        assertNull(FeedReader.time(""));
    }
}
