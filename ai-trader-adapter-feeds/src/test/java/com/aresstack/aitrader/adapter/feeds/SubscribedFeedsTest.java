package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionFeeds;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** A synthetic feed in the layout a news search answers with; publishers and titles are invented. */
class SubscribedFeedsTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final String SEARCH = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>"probe" - Search</title>
                <item>
                  <title>Invented tariff talks resume - Example Daily</title>
                  <link>https://search.example.test/rss/articles/abc?oc=5</link>
                  <guid isPermaLink="false">abc</guid>
                  <pubDate>Tue, 29 Dec 2026 10:15:00 GMT</pubDate>
                  <description>&lt;a href="https://search.example.test/rss/articles/abc"&gt;Invented tariff talks resume&lt;/a&gt;&amp;nbsp;&lt;font&gt;Example Daily&lt;/font&gt;</description>
                  <source url="https://daily.example.test">Example Daily</source>
                </item>
                <item>
                  <title>Made-up chip rules explained</title>
                  <link>https://other.example.test/story</link>
                  <pubDate>Tue, 29 Dec 2026 09:00:00 GMT</pubDate>
                  <description>&lt;p&gt;A short invented teaser about the rules.&lt;/p&gt;</description>
                </item>
              </channel>
            </rss>
            """;
    private static final String FEED = "<rss version=\"2.0\"><channel><title>Musterblatt für Märkte</title><item><title>Erfundene Meldung</title>"
            + "<link>https://blatt.example.test/1</link></item></channel></rss>";
    private final List<String> requested = new ArrayList<>();
    private int status = 200;
    /** What stands at an address; the invented search result everywhere else. */
    private final Map<String, FeedNews.Response> pages = new HashMap<>();
    private final SubscribedFeeds feeds = new SubscribedFeeds(address -> {
        requested.add(address.toString());
        return pages.getOrDefault(address.toString(), new FeedNews.Response(status, status == 200 ? SEARCH : ""));
    });

    private void page(String address, String head, String body) {
        pages.put(address, new FeedNews.Response(200, "<!DOCTYPE html>\n<html lang=de><head><meta charset=utf-8><title>Seite</title>" + head + "</head><body>" + body + "</body></html>"));
    }

    private void feed(String address) {
        pages.put(address, new FeedNews.Response(200, FEED));
    }

    private String nothing(String address) {
        return assertThrows(IllegalStateException.class, () -> feeds.open(address)).getMessage();
    }

    private static NewsSubscription subscription(String address) {
        return new NewsSubscription("abo-1", NewsSubscription.Kind.SEARCH, "Zölle", address, "tariffs", SubscribedFeeds.GOOGLE, "", "", NOW);
    }

    @Test
    void aSearchBecomesTheAddressOfItsService() {
        assertEquals("https://news.google.com/rss/search?q=US+tariffs+semiconductors&hl=en-US&gl=US&ceid=US:en",
                feeds.searchAddress(SubscribedFeeds.GOOGLE, " US  tariffs semiconductors ", "", ""));
        assertEquals("https://news.google.com/rss/search?q=Z%C3%B6lle+%22Halbleiter%22&hl=de&gl=DE&ceid=DE:de",
                feeds.searchAddress(SubscribedFeeds.GOOGLE, "Zölle \"Halbleiter\"", "de", ""));
        assertEquals("https://api.gdeltproject.org/api/v2/doc/doc?query=US%20tariffs&mode=artlist&format=rss&maxrecords=75&sort=datedesc&timespan=3d",
                feeds.searchAddress(SubscribedFeeds.GDELT, "US tariffs", "en", "US"));
        assertThrows(IllegalArgumentException.class, () -> feeds.searchAddress("other", "x", "", ""));
        assertThrows(IllegalArgumentException.class, () -> feeds.searchAddress(SubscribedFeeds.GOOGLE, " ", "", ""));
        assertThrows(IllegalArgumentException.class, () -> feeds.searchAddress(SubscribedFeeds.GOOGLE, "x", "en&x=1", ""));
        // Both services say what they allow, so whoever subscribes can be told.
        assertTrue(feeds.engines().stream().allMatch(engine -> !engine.terms().isBlank()));
        assertTrue(feeds.suggestions().stream().allMatch(suggestion -> suggestion.address().startsWith("https://")));
    }

    @Test
    void thePublisherOfEachHitIsNamedAndOnlyARealTeaserIsTakenOver() {
        List<ExternalNewsItem> items = feeds.read(subscription("https://search.example.test/rss/search?q=tariffs"), NOW);
        assertEquals(List.of("https://search.example.test/rss/search?q=tariffs"), requested);
        assertEquals(2, items.size());
        ExternalNewsItem hit = items.get(0);
        assertEquals(NewsSubscriptions.PROVIDER, hit.provider());
        assertEquals("Invented tariff talks resume", hit.title());
        assertEquals("Example Daily", hit.publisher());
        assertEquals("", hit.summary(), "a description that only repeats the title is no teaser");
        assertEquals(Instant.parse("2026-12-29T10:15:00Z"), hit.publishedAt());
        ExternalNewsItem plain = items.get(1);
        assertEquals("Zölle", plain.publisher());
        assertEquals("A short invented teaser about the rules.", plain.summary());
    }

    @Test
    void anAddressOfAFeedIsThatFeedAndIsReadOnlyOnce() {
        feed("https://blatt.example.test/rss");
        SubscriptionFeeds.Opened opened = feeds.open("https://blatt.example.test/rss");
        assertEquals("https://blatt.example.test/rss", opened.address());
        assertEquals("Musterblatt für Märkte", opened.title());
        List<ExternalNewsItem> items = opened.items(subscription(opened.address()), NOW);
        assertEquals(List.of("Erfundene Meldung"), items.stream().map(ExternalNewsItem::title).toList());
        assertEquals(1, requested.size());
        pages.put("https://blatt.example.test/atom", new FeedNews.Response(200,
                "<?xml version=\"1.0\"?><feed xmlns=\"http://www.w3.org/2005/Atom\"><title>Atom-Blatt</title></feed>"));
        assertEquals("Atom-Blatt", feeds.open("https://blatt.example.test/atom").title());
    }

    @Test
    void anOrdinaryPageLeadsToTheFeedItNames() {
        page("https://www.blatt.example.test/wirtschaft/", "<link rel='alternate' hreflang='en' href='/en/'>"
                + "<LINK HREF=\"/kommentare/feed/\" title=\"Kommentar-Feed\" type=\"application/rss+xml\" rel=\"alternate\">"
                + "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"Alles\" href=\"/alles.xml\"/>"
                + "<link rel=\"home alternate\" type=application/atom+xml href=http://feeds.example.test/wirtschaft?a=1&amp;b=2>", "");
        feed("https://feeds.example.test/wirtschaft?a=1&b=2");
        assertEquals("https://feeds.example.test/wirtschaft?a=1&b=2", feeds.open("https://www.blatt.example.test/wirtschaft/").address(),
                "the feed of the department the page belongs to, over a secure connection");
        page("https://www.blatt.example.test", "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"alles.xml\">", "");
        feed("https://www.blatt.example.test/alles.xml");
        assertEquals("https://www.blatt.example.test/alles.xml", feeds.open("https://www.blatt.example.test").address());
    }

    @Test
    void aRelativeAddressCountsFromWhereThePageReallyStands() {
        pages.put("https://blatt.example.test/", new FeedNews.Response(200,
                "<html><head><link rel=\"alternate\" type=\"application/rss+xml\" href=\"feed.xml\"></head></html>", URI.create("https://neu.example.test/de/index.html")));
        feed("https://neu.example.test/de/feed.xml");
        assertEquals("https://neu.example.test/de/feed.xml", feeds.open("https://blatt.example.test/").address());
    }

    @Test
    void aPageThatNamesNoFeedMayStillLinkToTheListOfThem() {
        page("https://blatt.example.test/", "", "<a href=\"/feedback\">Meinung</a><a href='https://elsewhere.test/rss'>Fremd</a><a class=x href='/service/rss.html#top'>RSS</a>");
        page("https://blatt.example.test/service/rss.html", "", "<a href='/service/rss.html'>RSS</a><a href='?feed=rss2'>Schlagzeilen</a>");
        feed("https://blatt.example.test/service/rss.html?feed=rss2");
        assertEquals("https://blatt.example.test/service/rss.html?feed=rss2", feeds.open("https://blatt.example.test/").address());
        assertEquals(3, requested.size());
    }

    @Test
    void whatLeadsToNoFeedSaysSo() {
        page("https://blatt.example.test/", "", "<a href='/impressum'>Impressum</a>");
        assertEquals("Diese Seite nennt keinen Feed. Suche das Thema stattdessen mit Google News oder GDELT.", nothing("https://blatt.example.test/"));
        assertEquals(1, requested.size());
        // Two lists that only lead to each other are not followed for ever.
        page("https://blatt.example.test/rss", "", "<a href='/feeds'>Feeds</a>");
        page("https://blatt.example.test/feeds", "", "<a href='/rss'>RSS</a><a href='/feeds/'>Feeds</a>");
        page("https://blatt.example.test/feeds/", "", "<a href='/feeds/a'>A</a>");
        assertTrue(nothing("https://blatt.example.test/rss").startsWith("Diese Seite nennt keinen Feed."));
        assertEquals(4, requested.size());
        pages.put("https://blatt.example.test/x.pdf", new FeedNews.Response(200, "%PDF-1.7"));
        assertEquals("Unter der Adresse steht kein lesbarer Feed.", nothing("https://blatt.example.test/x.pdf"));
        // A site that turns programs away is asked once and not again under another name.
        pages.put("https://blatt.example.test/zu", new FeedNews.Response(403, ""));
        assertTrue(nothing("https://blatt.example.test/zu").contains("abgelehnt (HTTP 403)"));
        assertEquals(6, requested.size());
    }

    @Test
    void aRefusalIsToldAsOne() {
        status = 429;
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> feeds.read(subscription("https://search.example.test/rss/search?q=tariffs"), NOW));
        assertTrue(refused.getMessage().contains("abgelehnt"));
    }
}
