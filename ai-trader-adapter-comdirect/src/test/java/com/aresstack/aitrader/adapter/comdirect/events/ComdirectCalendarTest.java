package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rows are the markup of the public calendar as it stood on 2026-12-28, reduced to what is read. */
class ComdirectCalendarTest {
    private Instant now = Instant.parse("2026-12-28T17:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private static final EventQuery MONTH = EventQuery.between(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 31));
    private final List<String> asked = new ArrayList<>();
    private final List<Duration> pauses = new ArrayList<>();
    private int status = 200;
    private int companyPages = 1;
    /** Numbers of companies whose page answers with an error. */
    private final Set<String> broken = new HashSet<>();
    /** What stands in the place of the list of German companies; null for the list. */
    private String instead;
    @TempDir Path folder;

    private static String company(String day, String id, String shortName, String text) {
        return "<tr class=\"table__row\"> <td class=\"table__column\"> Do, " + day + " </td> <td class=\"visible-sm\"> Do<br>" + day
                + "<br>Deutschland </td> <th scope=\"row\" class=\"table__column\"> <a tabindex=\"0\" class=\"link\" data-plugin=\"{seoLink:{raw:'/inf/aktien/detail/uebersicht.html?ID_COMPANY="
                + id + "'}}\" title=\"" + shortName + "\"><span class=\"hidden-sm\" title=\"" + shortName + "\">" + shortName + "</span> <span title=\""
                + text + "\">" + text + "</span></a> </th> <td class=\"hidden-sm\">" + text + "</td> <td class=\"hidden-sm\">Deutschland</td> </tr>";
    }

    private static String figure(String day, String text) {
        return "<tr class=\"table__row\"> <td> Mo, " + day + " </td> <td> Mo<br>" + day + "<br>-- </td> <th scope=\"row\"> <span title=\"\">--</span>"
                + " <span title=\"" + text + "\">" + text + "</span> </th> <td>" + text + "</td> <td>--</td> </tr>";
    }

    private static String page(String path, int offset, int pages, String... rows) {
        StringBuilder html = new StringBuilder("<html><body><table class=\"table\"><thead><tr class=\"table__row\"><th scope=\"col\">Datum</th></tr></thead><tbody>");
        // The price ticker above the list is a table as well; its rows have no row header.
        html.append("<tr><td><a href=\"/inf/indizes/DE0008469008\">DAX</a></td></tr>");
        for (String row : rows) html.append(row);
        html.append("</tbody></table>");
        // As on the real page: the successor in a head link, the earlier pages as script links.
        if (offset + 1 < pages) {
            html.append("<link rel=\"next\" href=\"https://www.comdirect.de/inf/boersentermine/").append(path).append("?OFFSET=").append(offset + 1).append("\" />");
        }
        for (int other = 0; other < offset; other++) {
            html.append("<a data-plugin=\"{seoLink:{raw:'/inf/boersentermine/").append(path).append("?OFFSET=").append(other).append("'}}\">").append(other + 1).append("</a>");
        }
        return html.append("</body></html>").toString();
    }

    private InformerPages.Page answer(URI address) {
        String text = address.toString();
        asked.add(text.substring("https://www.comdirect.de/inf/".length()));
        if (status != 200) return new InformerPages.Page(status, "", address);
        if (broken.stream().anyMatch(id -> text.endsWith("ID_COMPANY=" + id))) return new InformerPages.Page(500, "", address);
        if (text.contains("ID_COMPANY=45652")) {
            return new InformerPages.Page(200, "<html></html>", URI.create("https://www.comdirect.de/inf/aktien/deutsche-bank-aktie-DE0005140008"));
        }
        if (text.contains("ID_COMPANY=46555")) {
            // Not forwarded: the page still names the ISIN in its description.
            return new InformerPages.Page(200, "<meta name=\"description\" content=\"Südzucker Aktie, WKN: 729700, ISIN: DE0007297004 ►\" />", address);
        }
        if (text.contains("ID_COMPANY=3330339")) {
            return new InformerPages.Page(200, "<html></html>", URI.create("https://www.comdirect.de/inf/aktien/the-platform-group-aktie-DE000A2QEFA1"));
        }
        if (text.contains("ID_COMPANY=")) return new InformerPages.Page(200, "<html>ohne Kennung</html>", address);
        int offset = text.contains("OFFSET=") ? Integer.parseInt(text.replaceAll(".*OFFSET=", "")) : 0;
        if (text.contains("deutschland.html")) {
            if (instead != null) return new InformerPages.Page(200, instead, address);
            if (offset == 1) {
                return new InformerPages.Page(200, page("deutschland.html", 1, companyPages,
                        company("04.02.2027", "45652", "DEUTSCHE BANK AG", "Deutsche Bank AG: Hauptversammlung (unbestätigt)")), address);
            }
            return new InformerPages.Page(200, page("deutschland.html", 0, companyPages,
                    company("29.12.2026", "3330339", "THE PLATFORM GROU...", "The Platform Group SE &amp; Co. KGaA: Außerordentliche Hauptversammlung (bestätigt)"),
                    company("14.01.2027", "46555", "SUEDZUCKER AG", "Südzucker AG: Bericht 3. Quartal 2027 (bestätigt)"),
                    company("28.01.2027", "45652", "DEUTSCHE BANK AG", "Deutsche Bank AG: Bericht Geschäftsjahr 2026 (bestätigt)"),
                    company("28.01.2027", "45652", "DEUTSCHE BANK AG", "Deutsche Bank AG: Dividende (bestätigt)"),
                    company("29.01.2027", "999", "OHNE AG", "Ohne AG: Bericht Geschäftsjahr 2026 (unbestätigt)")), address);
        }
        return new InformerPages.Page(200, page("konjunkturtermine.html", 0, 1,
                figure("04.01.2027", "Deutschland: Verbraucherpreisindex Dezember 2026 (bestätigt)"),
                figure("05.01.2027", "Schweiz: Bruttoinlandsprodukt Q3 2026 (bestätigt)"),
                figure("05.01.2027", "Paraguay: Verbraucherpreisindex Dezember 2026 (bestätigt)"),
                figure("06.01.2027", "USA: Arbeitslosenquote Dezember 2026 (bestätigt)")), address);
    }

    private ComdirectCalendar calendar(boolean includeUs) {
        return new ComdirectCalendar(new InformerPages(this::answer, clock, pauses::add), clock, folder.resolve("comdirect.properties"), includeUs);
    }

    @Test
    void germanCompanyDatesCarryTheIsinReadFromTheCompanyPage() {
        EventFeed feed = calendar(false).load(MONTH);

        MarketEvent report = feed.events().stream().filter(event -> event.subject().isin().equals("DE0005140008")).findFirst().orElseThrow();
        assertEquals(EventKind.EARNINGS_RELEASE, report.kind());
        assertEquals(LocalDate.of(2027, 1, 28), report.timing().date());
        assertEquals("Geschäftsjahr 2026", report.period());
        assertEquals(EventStatus.CONFIRMED, report.status());
        assertEquals("Deutsche Bank AG", report.subject().name());
        assertEquals(ZoneId.of("Europe/Berlin"), report.timing().marketZone());

        MarketEvent quarter = feed.events().stream().filter(event -> event.subject().isin().equals("DE0007297004")).findFirst().orElseThrow();
        assertEquals("3. Quartal 2027", quarter.period());

        MarketEvent meeting = feed.events().stream().filter(event -> event.kind() == EventKind.GENERAL_MEETING).findFirst().orElseThrow();
        assertEquals("DE000A2QEFA1", meeting.subject().isin());
        assertEquals("The Platform Group SE & Co. KGaA", meeting.subject().name());
        assertEquals("Außerordentliche Hauptversammlung", meeting.timing().rawText());
    }

    @Test
    void dividendRowsAndCompaniesWithoutIsinAreLeftOutAndSaidSo() {
        EventFeed feed = calendar(false).load(MONTH);

        assertEquals(3, feed.events().stream().filter(event -> event.subject().company()).count());
        assertTrue(feed.warnings().stream().anyMatch(text -> text.contains("keine ISIN")), feed.warnings().toString());
        // The dividend row of a known company causes no request and no event.
        assertEquals(1, asked.stream().filter(text -> text.contains("ID_COMPANY=45652")).count());
    }

    @Test
    void economicFiguresOfLargeEconomiesKeepCountryTitleAndPeriodAndLeaveTheUsToTheOtherSource() {
        List<MarketEvent> figures = calendar(false).load(MONTH).events().stream().filter(event -> event.kind() == EventKind.ECONOMIC_RELEASE).toList();

        assertEquals(2, figures.size());
        MarketEvent german = figures.get(0);
        assertEquals("DE", german.subject().country());
        assertEquals("Verbraucherpreisindex", ((EventDetails.Economic) german.details()).title());
        assertEquals("Dezember 2026", german.period());
        assertEquals("Schweiz", figures.get(1).subject().country());
        assertEquals("Q3 2026", figures.get(1).period());

        asked.clear();
        now = now.plus(Duration.ofHours(7));
        assertEquals(3, calendar(true).load(MONTH).events().stream().filter(event -> event.kind() == EventKind.ECONOMIC_RELEASE).count());
    }

    @Test
    void aSecondRunWithinHoursAsksNothingAndACompanyIsLookedUpOnlyOnce() {
        ComdirectCalendar calendar = calendar(false);
        calendar.load(MONTH);
        int first = asked.size();
        // Two lists and four companies, with a pause before every request but the first.
        assertEquals(6, first);
        assertEquals(5, pauses.size());

        now = now.plus(Duration.ofHours(1));
        EventFeed again = calendar.load(MONTH);
        assertEquals(first, asked.size());
        assertTrue(again.answered());
        assertTrue(again.events().isEmpty());

        // After a restart and once the lists are due again, the companies are still known.
        now = now.plus(Duration.ofHours(6));
        asked.clear();
        calendar(false).load(MONTH);
        assertEquals(List.of("boersentermine/deutschland.html", "boersentermine/konjunkturtermine.html"), asked);
    }

    @Test
    void followingPagesAreReadWhenTheListLinksToThem() {
        companyPages = 2;
        EventFeed feed = calendar(false).load(MONTH.ofKinds(Set.of(EventKind.EARNINGS_RELEASE, EventKind.GENERAL_MEETING)));

        assertTrue(asked.contains("boersentermine/deutschland.html?OFFSET=1"), asked.toString());
        assertFalse(asked.contains("boersentermine/konjunkturtermine.html"));
        assertTrue(feed.events().stream().anyMatch(event -> event.kind() == EventKind.GENERAL_MEETING
                && event.status() == EventStatus.ESTIMATED && event.timing().rawText().isEmpty()));
    }

    @Test
    void aRefusalStopsFurtherRequestsForHalfAnHour() {
        status = 429;
        ComdirectCalendar calendar = calendar(false);
        assertThrows(IllegalStateException.class, () -> calendar.load(MONTH));
        int after = asked.size();
        assertEquals(1, after);
        status = 200;
        assertThrows(IllegalStateException.class, () -> calendar.load(MONTH));
        assertEquals(after, asked.size());
        now = now.plus(Duration.ofMinutes(31));
        assertFalse(calendar.load(MONTH).events().isEmpty());
    }

    @Test
    void anotherPageInTheCalendarsPlaceIsAFailureAndNoEmptyCalendar() {
        instead = "<html><head><title>Wartungsarbeiten</title></head><body>Bitte versuchen Sie es später noch einmal.</body></html>";
        ComdirectCalendar calendar = calendar(false);

        String said = assertThrows(IllegalStateException.class, () -> calendar.load(MONTH)).getMessage();
        assertTrue(said.contains("eine andere Seite") && said.contains("Wartungsarbeiten"), said);

        // It counts as not read: the next look asks again.
        instead = null;
        assertFalse(calendar.load(MONTH).events().isEmpty());
    }

    @Test
    void aCalendarWithoutDatesIsAnAnswer() {
        instead = "<html><head><title>Termine Deutschland</title></head><body>Keine Börsentermine gefunden. Bitte ändern Sie Ihre Auswahl.</body></html>";
        EventFeed feed = calendar(false).load(MONTH);

        assertTrue(feed.answered());
        assertTrue(feed.events().stream().allMatch(event -> event.kind() == EventKind.ECONOMIC_RELEASE), feed.events().toString());
    }

    @Test
    void aCompanyWithoutAPageDoesNotKeepTheOthersFromBeingRead() {
        broken.add("3330339");
        ComdirectCalendar calendar = calendar(false);
        EventFeed feed = calendar.load(MONTH);

        assertTrue(feed.answered(), feed.problem());
        assertEquals(Set.of("DE0007297004", "DE0005140008"), isins(feed));

        // Asked for again on the next day only.
        broken.clear();
        now = now.plus(Duration.ofHours(7));
        assertEquals(Set.of("DE0007297004", "DE0005140008"), isins(calendar.load(MONTH)));
        now = now.plus(Duration.ofHours(18));
        assertEquals(Set.of("DE0007297004", "DE0005140008", "DE000A2QEFA1"), isins(calendar.load(MONTH)));
    }

    @Test
    void severalCompaniesWithoutAnAnswerInARowEndTheRun() {
        broken.addAll(Set.of("3330339", "46555", "45652"));
        assertThrows(IllegalStateException.class, () -> calendar(false).load(MONTH.ofKinds(Set.of(EventKind.EARNINGS_RELEASE))));
        assertEquals(4, asked.size(), asked.toString());
    }

    private static Set<String> isins(EventFeed feed) {
        return feed.events().stream().filter(event -> event.subject().company()).map(event -> event.subject().isin()).collect(Collectors.toSet());
    }
}
