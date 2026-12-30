package com.aresstack.aitrader.adapter.comdirect.news;

import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.PublicNews.Headline;
import com.aresstack.aitrader.application.news.PublicNews.Kind;
import com.aresstack.aitrader.application.news.PublicNews.Listing;
import com.aresstack.aitrader.application.news.PublicNews.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Public news pages, read from invented ones. The headlines and numbers belong to no real company. */
class ComdirectNewsTest {
    private static final String ISIN = "DE0000000001";
    private static final String SHARE = "https://www.comdirect.de/inf/aktien/" + ISIN;
    private static final String NEWS = "https://www.comdirect.de/inf/aktien/detail/news.html?ID_NOTATION=4711";
    private static final String LIST = ComdirectNews.LIST;

    /** A clock that only moves when a test says so. */
    private static final class Hands extends Clock {
        private Instant now = Instant.parse("2026-12-30T06:00:00Z");

        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private final Hands clock = new Hands();
    private final Map<String, String> site = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private final List<Duration> waited = new ArrayList<>();
    private int status = 200;

    private ComdirectNews news(Path stateFile) {
        return new ComdirectNews(new InformerPages(address -> {
            asked.add(address.toString());
            if (status == 0) throw new java.io.IOException("no network");
            String body = site.get(address.toString());
            return new InformerPages.Page(status != 200 ? status : body == null ? 404 : 200, body, address);
        }, clock, waited::add), clock, stateFile);
    }

    /** A row of a table with the link in its address. */
    private static String row(String time, String title, String code) {
        return "<tr><td class=\"time\">" + time + "</td><td><a href=\"/inf/news/detail.html?CODE_ARTICLE=" + code + "&amp;SID=geheim\">" + title
                + "</a></td><td><a href=\"/inf/news/detail.html?CODE_ARTICLE=" + code + "\"><svg><title>weiter</title></svg></a></td></tr>";
    }

    /** A row of nested boxes whose links a script follows, with the sign of an updated report. */
    private static String box(String time, String title, String code) {
        return "<li><div><span>" + time + "</span></div><div><i class=\"icon\"><svg><title>Update</title></svg></i>"
                + "<span class=\"link\" data-plugin=\"{seoLink:{raw:'/inf/news/usa-2026-12-29-roundup-" + code + "-ntid-250994'}}\">" + title + "</span></div></li>";
    }

    private void share() {
        site.put(SHARE, "<h1>Muster AG Aktie</h1><nav><a href=\"/inf/news.html\">News</a><a href=\"/inf/news/allenews.html\">Alle News</a></nav>"
                + "<div class=\"tabs\"><a href=\"" + SHARE + "\">Übersicht</a><a data-plugin=\"{seoLink:{raw:'/inf/aktien/detail/news.html?ID_NOTATION=4711'}}\">News</a></div>"
                + "<table>" + row("Gestern, 15:20 Uhr", "Muster AG baut ein neues We..", "aaaa000000000001") + "</table>");
        site.put(NEWS, "<h2>News: Muster AG</h2><table>" + row("Heute, 06:12 Uhr", "Muster AG baut ein neues Werk", "aaaa000000000001")
                + row("Gestern, 15:20 Uhr", "Überblick: Unternehmen vom 29.12.2026 - 15.15 Uhr", "aaaa000000000002")
                + row("Mo, 21.12.26 13:45 Uhr", "Beispiel SE plant Rechenzentrum", "aaaa000000000003")
                + "</table><a href=\"/inf/aktien/detail/news.html?ID_NOTATION=4711&amp;OFFSET=1\"></a>");
        site.put(NEWS + "&OFFSET=1", "<ul>" + box("Do, 17.12.26 22:31 Uhr", "Aktien New York Schluss: Kurse steigen", "bbbb000000000001") + "</ul>"
                + "<a href=\"/inf/aktien/detail/news.html?ID_NOTATION=4711\"></a>");
    }

    @Test void theListOfASecurityIsFoundThroughItsPageAndReadPageByPage(@TempDir Path folder) {
        share();
        ComdirectNews news = news(folder.resolve("pages.properties"));
        Page page = news.about(ISIN, Kind.SHARE, 0);
        assertEquals(List.of(SHARE, NEWS), asked);
        assertEquals(List.of("Muster AG baut ein neues Werk", "Überblick: Unternehmen vom 29.12.2026 - 15.15 Uhr", "Beispiel SE plant Rechenzentrum"),
                page.headlines().stream().map(Headline::title).toList());
        // Berlin is an hour ahead in winter.
        assertEquals(List.of(Instant.parse("2026-12-30T05:12:00Z"), Instant.parse("2026-12-29T14:20:00Z"), Instant.parse("2026-12-21T12:45:00Z")),
                page.headlines().stream().map(Headline::time).toList());
        assertEquals("https://www.comdirect.de/inf/news/detail.html?CODE_ARTICLE=aaaa000000000001", page.headlines().getFirst().url(), "nothing of the visit stays in the address");
        assertTrue(page.further());

        Page older = news.about(ISIN, Kind.SHARE, 1);
        assertEquals(List.of(new Headline("bbbb000000000001", "Aktien New York Schluss: Kurse steigen", Instant.parse("2026-12-17T21:31:00Z"),
                "https://www.comdirect.de/inf/news/usa-2026-12-29-roundup-bbbb000000000001-ntid-250994")), older.headlines());
        assertFalse(older.further(), "a link back to the first page leads nowhere further");
        assertEquals(List.of(InformerPages.PAUSE, InformerPages.PAUSE), waited, "one request at a time with a pause in between");

        asked.clear();
        news(folder.resolve("pages.properties")).about(ISIN, Kind.SHARE, 0);
        assertEquals(List.of(NEWS), asked, "the address of the list is known from then on");
    }

    @Test void withoutATabTheAddressIsGuessedAndWithoutAListThePageItselfTellsWhatItHas() {
        site.put(SHARE, "<h1>Muster AG Aktie</h1><table>" + row("Gestern, 15:20 Uhr", "Muster AG baut ein neues Werk", "aaaa000000000001")
                + row("Gestern, 11:20 Uhr", "Muster AG verkauft eine alte Fab..", "aaaa000000000002") + "</table>");
        Page page = news(null).about(ISIN, Kind.SHARE, 0);
        assertEquals(List.of(SHARE, "https://www.comdirect.de/inf/aktien/detail/news.html?ISIN=" + ISIN), asked);
        assertEquals(List.of("Muster AG baut ein neues Werk"), page.headlines().stream().map(Headline::title).toList(), "a headline that is cut short would never be found again");
        assertFalse(page.further());
        assertTrue(news(null).about("DE0000000002", Kind.INDEX, 0).headlines().isEmpty(), "no page, no news, no fault");
    }

    @Test void eachCategoryIsReadInItsOwnRhythmAndTheListOfEverythingOnlyWhenNobodyElseDeliversIt() {
        site.put(LIST, "<select name=\"NEWS_CATEGORY\"><option value=\"\">Übersicht</option><option value=\"ALL\">Alle News</option><option value=\"ADHOC\">Adhoc</option>"
                + "<option value=\"USA_DPA\">USA</option></select><table>" + row("Heute, 05:05 Uhr", "Ministerin dämpft Erwartungen", "cccc000000000001") + "</table>");
        for (String word : List.of("TOP_NEWS_DPA", "ADHOC", "USA_DPA")) {
            site.put(LIST + "?NEWS_CATEGORY=" + word + "&RANGE=1Y", "<table>" + row("Heute, 05:05 Uhr", "Meldung aus " + word, "dddd00000000000" + word.length() % 10) + "</table>");
        }
        ComdirectNews news = news(null);
        assertEquals("", news.next(false).orElseThrow().category(), "the page that names the categories");
        List<String> read = new ArrayList<>();
        for (Optional<Listing> list = news.next(false); list.isPresent(); list = news.next(false)) read.add(list.get().category());
        assertEquals(List.of("Adhoc", "Top News", "USA"), read.stream().sorted().toList(), "views of the site are no categories");

        clock.now = clock.now.plus(ComdirectNews.QUICK);
        assertEquals(List.of("Adhoc", "Top News"), List.of(news.next(false).orElseThrow().category(), news.next(false).orElseThrow().category()).stream().sorted().toList());
        assertTrue(news.next(false).isEmpty());
        assertEquals("", news.next(true).orElseThrow().category(), "without the feed the list of everything is due");
        clock.now = clock.now.plus(ComdirectNews.SLOW);
        assertTrue(news.next(false).isPresent());
    }

    @Test void aRefusalIsRespectedForAWhile() {
        share();
        ComdirectNews news = news(null);
        status = 403;
        assertThrows(IllegalStateException.class, () -> news.about(ISIN, Kind.SHARE, 0));
        status = 200;
        IllegalStateException waiting = assertThrows(IllegalStateException.class, () -> news.about(ISIN, Kind.SHARE, 0));
        assertTrue(waiting.getMessage().contains("30 Minuten"), waiting.getMessage());
        assertThrows(IllegalStateException.class, () -> news.next(true));
        assertEquals(1, asked.size());
        clock.now = clock.now.plus(InformerPages.REST);
        assertEquals(3, news.about(ISIN, Kind.SHARE, 0).headlines().size());
    }

    @Test void aListThatFailsGivesWayToTheOthersAndIsTriedAgainSoon() {
        site.put(LIST, "<select name=\"NEWS_CATEGORY\"><option value=\"USA_DPA\">USA</option></select><table>"
                + row("Heute, 05:05 Uhr", "Ministerin dämpft Erwartungen", "cccc000000000001") + "</table>");
        site.put(LIST + "?NEWS_CATEGORY=USA_DPA&RANGE=1Y", "<table>" + row("Heute, 05:05 Uhr", "Meldung aus den USA", "dddd000000000001") + "</table>");
        site.put(LIST + "?NEWS_CATEGORY=TOP_NEWS_DPA&RANGE=1Y", "<table>" + row("Heute, 05:05 Uhr", "Wichtige Meldung", "dddd000000000002") + "</table>");
        ComdirectNews news = news(null);
        // Without a network the page that names the categories is asked for again, not only after hours.
        status = 0;
        assertThrows(IllegalStateException.class, () -> news.next(false));
        status = 200;
        clock.now = clock.now.plus(ComdirectNews.EVERYTHING);
        assertEquals("", news.next(false).orElseThrow().category());
        status = 0;
        for (int k = 0; k < 2; k++) assertThrows(IllegalStateException.class, () -> news.next(false));
        assertTrue(news.next(false).isEmpty(), "both had their turn");
        status = 200;
        clock.now = clock.now.plus(ComdirectNews.ANOTHER_TRY);
        assertEquals(List.of("Top News", "USA"), java.util.stream.Stream.of(news.next(false), news.next(false)).map(list -> list.orElseThrow().category()).sorted().toList());
        assertTrue(news.next(false).isEmpty());
    }

    @Test void whatTheSiteExcludesForProgramsIsNeverOpened() {
        for (String open : List.of(SHARE, NEWS, LIST + "?NEWS_CATEGORY=ADHOC&RANGE=1Y&OFFSET=2")) assertTrue(ComdirectNews.allowed(URI.create(open)), open);
        for (String closed : List.of("https://www.comdirect.de/inf/search/all.html?SEARCH_VALUE=x", LIST + "?SORT=DATE", "https://www.comdirect.de/inf/news/detail/popup/x.html",
                "https://www.comdirect.de/lp/wt/login", "https://kunde.comdirect.de/inf/news.html", "https://example.invalid/inf/news.html")) {
            assertFalse(ComdirectNews.allowed(URI.create(closed)), closed);
        }
        assertEquals(PublicNews.PROVIDER, "comdirect-web");
    }
}
