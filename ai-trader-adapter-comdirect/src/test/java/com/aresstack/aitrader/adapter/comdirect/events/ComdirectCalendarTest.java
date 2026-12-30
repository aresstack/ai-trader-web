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

import static com.aresstack.aitrader.adapter.comdirect.events.CalendarMarkup.company;
import static com.aresstack.aitrader.adapter.comdirect.events.CalendarMarkup.figure;
import static com.aresstack.aitrader.adapter.comdirect.events.CalendarMarkup.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading the lists of the public calendar; what is asked with its filter is in {@link ComdirectCalendarFilterTest}. */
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
        if (text.contains("boersenkalender.html")) return new InformerPages.Page(200, text.contains("?") ? CalendarMarkup.nothing() : CalendarMarkup.filter(), address);
        if (text.contains("boersenfeiertage.html")) {
            return new InformerPages.Page(200, page("boersenfeiertage.html", 0, 1,
                    figure("30.12.2026", "Philippinen: Börse geschlossen (Rizal Day) (bestätigt)"),
                    figure("31.12.2026", "Japan: Börse geschlossen (Silvester) (bestätigt)"),
                    figure("01.01.2027", "Großbritannien: Börse geschlossen (Neujahr) (bestätigt)"),
                    figure("01.01.2027", "USA: Börse geschlossen (Neujahr) (bestätigt)"),
                    figure("08.01.2027", "USA: Börse geschlossen (Staatstrauer) (unbestätigt)")), address);
        }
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
        return new ComdirectCalendar(new InformerPages(this::answer, clock, pauses::add), clock, folder.resolve("comdirect.properties"), includeUs, List::of);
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
    void closedDaysOfLargeExchangesAreTakenAndWhatTheProgramKnowsIsNot() {
        List<MarketEvent> closed = calendar(false).load(MONTH).events().stream().filter(event -> event.kind() == EventKind.EXCHANGE_HOLIDAY).toList();

        assertEquals(List.of("Japan", "Großbritannien", "USA"), closed.stream().map(event -> event.subject().country()).toList());
        assertEquals("Silvester", closed.get(0).timing().rawText());
        assertEquals(LocalDate.of(2027, 1, 1), closed.get(1).timing().date());
        // New York trades on this day by its own rules, so the closing is news.
        assertEquals("Staatstrauer", closed.get(2).timing().rawText());
        assertEquals(EventStatus.ESTIMATED, closed.get(2).status());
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
        // Three lists, four companies, the filter and one question with it; a pause before every request but the first.
        assertEquals(9, first, asked.toString());
        assertEquals(8, pauses.size());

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
        instead = CalendarMarkup.nothing();
        EventFeed feed = calendar(false).load(MONTH);

        assertTrue(feed.answered());
        assertTrue(feed.events().stream().noneMatch(event -> event.subject().company()), feed.events().toString());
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
