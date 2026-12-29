package com.aresstack.aitrader.adapter.feeds;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
    private final List<String> requested = new ArrayList<>();
    private int status = 200;
    private final SubscribedFeeds feeds = new SubscribedFeeds(address -> {
        requested.add(address.toString());
        return new FeedNews.Response(status, status == 200 ? SEARCH : "");
    });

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
    void aRefusalIsToldAsOne() {
        status = 429;
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> feeds.read(subscription("https://search.example.test/rss/search?q=tariffs"), NOW));
        assertTrue(refused.getMessage().contains("abgelehnt"));
    }
}
