package com.aresstack.aitrader.adapter.finviz.news;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic tables in the shape of a browser copy; publishers, titles and addresses are invented. */
class FinvizNewsTest {
    /** 22 Dec 2026, 10:00 in New York. */
    private static final Instant NOW = Instant.parse("2026-12-22T15:00:00Z");

    @Test void readsACopiedCompanyListWithCarriedDaysPublishersAndLinks() {
        String html = """
                <table id="news-table">
                  <tr><td>Dec-22-26 09:15AM</td><td><a href="https://wire.example.test/a?utm_source=fv">Demo Corp raises its outlook for the year</a> <span>(Test Wire)</span></td></tr>
                  <tr><td>08:02AM</td><td><a href="https://daily.example.test/b">Demo Corp names a new finance chief</a> <span>(Example Daily)</span></td></tr>
                  <tr><td>Dec-21-26 04:30PM</td><td><a href="https://daily.example.test/c">Demo Corp shares fall after hours</a> <span>(Example Daily)</span>
                      <a href="quote.ashx?t=PEER">PEER</a></td></tr>
                  <tr><td></td><td><a href="/screener.ashx">Screener</a><a href="https://finviz.com/quote.ashx?t=DEMO">DEMO</a></td></tr>
                </table>
                """;
        List<ExternalNewsItem> items = FinvizNewsTable.read(html, "DEMO", false, NOW);
        assertEquals(3, items.size(), "navigation links are no articles");
        assertEquals(Instant.parse("2026-12-22T14:15:00Z"), items.get(0).publishedAt(), "New York time");
        assertEquals("Test Wire", items.get(0).publisher());
        assertEquals("en", items.get(0).language());
        assertEquals(Instant.parse("2026-12-22T13:02:00Z"), items.get(1).publishedAt(), "a time alone belongs to the day above");
        assertEquals(LocalDate.of(2026, 12, 21), items.get(2).publishedDay());
        assertEquals(new NewsLink(NewsScope.COMPANY, "DEMO", false), items.get(0).links().get(0), "the unconfirmed symbol stays marked");
        assertTrue(items.get(2).links().contains(NewsLink.company("PEER", true)), "symbols Finviz attached are kept");
        assertEquals(NOW, items.get(0).firstSeen());
    }

    @Test void readsNewsAndBlogsOfTheMarketPageAndDaysWithoutTime() {
        String html = """
                <div>News</div>
                <table><tr><td>09:40AM</td><td><a href="https://wire.example.test/m1">Synthetic markets open higher</a></td></tr>
                <tr><td>Dec-21</td><td><a href="https://finviz.com/news/12345/synthetic-story">Synthetic story hosted by the source</a></td></tr></table>
                <div>Blogs</div>
                <table><tr><td>Dec-20</td><td><a href="https://www.blog.example.test/p1">Synthetic blog post about rates</a></td></tr></table>
                """;
        List<ExternalNewsItem> items = FinvizNewsTable.read(html, null, false, NOW);
        assertEquals(List.of(NewsKind.NEWS, NewsKind.NEWS, NewsKind.BLOG), items.stream().map(ExternalNewsItem::kind).toList());
        assertEquals("wire.example.test", items.get(0).publisher(), "without a named publisher the host of the link is shown");
        assertEquals(Instant.parse("2026-12-22T14:40:00Z"), items.get(0).publishedAt(), "a time without day on the news page is today");
        assertNull(items.get(1).publishedAt(), "a day alone gets no invented time");
        assertEquals(LocalDate.of(2026, 12, 21), items.get(1).publishedDay());
        assertEquals("blog.example.test", items.get(2).publisher());
        assertEquals(List.of(NewsLink.market()), items.get(2).links());
    }

    @Test void aDayWithoutYearIsNeverInTheFuture() {
        assertEquals(LocalDate.of(2025, 12, 30), FinvizTimes.read("Dec-30", null, NOW).day());
        assertEquals(LocalDate.of(2026, 12, 18), FinvizTimes.read("Dec 18 '26", null, NOW).day());
        assertEquals(Instant.parse("2026-12-21T21:31:00Z"), FinvizTimes.read("Dec 21 04:31 PM", null, NOW).instant());
        assertEquals(Instant.parse("2026-12-22T05:05:00Z"), FinvizTimes.read("Today 12:05AM", null, NOW).instant());
    }

    @Test void plainTextWithoutLinksIsRefusedWithAHint() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> FinvizNewsTable.read("", null, false, NOW))
                .getMessage().contains("Zwischenablage"));
        assertThrows(IllegalArgumentException.class, () -> FinvizNewsTable.read("<p>nur Text</p>", null, false, NOW));
    }

    @Test void withoutExportAccessNothingIsRequested() {
        List<String> requests = new ArrayList<>();
        FinvizHttp.Transport transport = address -> {
            requests.add(address.toString());
            return new FinvizHttp.Response(200, "");
        };
        FinvizNews news = new FinvizNews(FinvizAccess::none, transport);
        assertTrue(assertThrows(IllegalStateException.class, () -> news.marketNews(NOW)).getMessage().contains("einfügen"));
        assertThrows(IllegalStateException.class, () -> news.companyNews("DEMO", NOW));
        assertTrue(requests.isEmpty(), "the free website is never fetched");
    }

    @Test void readsTheExportByColumnNamesAndNeverRequestsTheFreeSite() {
        List<String> requests = new ArrayList<>();
        FinvizHttp.Transport transport = address -> {
            requests.add(address.toString());
            return new FinvizHttp.Response(200, """
                    Title,Source,Date,Url,Category
                    "Synthetic, quoted ""headline"" one",Test Wire,2026-12-22 09:15:00,https://wire.example.test/x1,news
                    Synthetic blog entry number two,Blog X,2026-12-21 18:00:00,https://blog.example.test/x2,blog
                    """);
        };
        FinvizNews news = new FinvizNews(() -> new FinvizAccess(null, "TESTTOKEN"), transport);
        List<ExternalNewsItem> items = news.companyNews("DEMO", NOW);
        assertEquals("Synthetic, quoted \"headline\" one", items.get(0).title());
        assertEquals(Instant.parse("2026-12-22T14:15:00Z"), items.get(0).publishedAt());
        assertEquals(NewsKind.BLOG, items.get(1).kind());
        assertEquals(1, requests.size());
        assertTrue(requests.get(0).startsWith("https://elite.finviz.com/news_export.ashx?"));
        assertTrue(requests.get(0).contains("t=DEMO"));

        FinvizNews refused = new FinvizNews(() -> new FinvizAccess(null, "TESTTOKEN"), address -> new FinvizHttp.Response(200, "<html>Login</html>"));
        assertTrue(assertThrows(IllegalStateException.class, () -> refused.marketNews(NOW)).getMessage().contains("Webseite"));
    }
}
