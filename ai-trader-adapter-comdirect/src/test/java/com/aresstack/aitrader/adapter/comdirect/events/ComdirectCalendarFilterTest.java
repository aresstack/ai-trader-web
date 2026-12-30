package com.aresstack.aitrader.adapter.comdirect.events;

import com.aresstack.aitrader.adapter.comdirect.events.ComdirectCalendar.Company;
import com.aresstack.aitrader.adapter.comdirect.informer.InformerPages;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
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
import java.util.List;
import java.util.Set;

import static com.aresstack.aitrader.adapter.comdirect.events.CalendarMarkup.company;
import static com.aresstack.aitrader.adapter.comdirect.events.CalendarMarkup.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is asked with the filter of the calendar page: the dates of single companies, and American splits and listings. Invented companies. */
class ComdirectCalendarFilterTest {
    private static final Set<EventKind> COMPANY = Set.of(EventKind.EARNINGS_RELEASE);
    private static final EventQuery MONTH = EventQuery.between(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 31)).ofKinds(COMPANY);
    private static final String HOLDER = "https://www.comdirect.de/inf/aktien/demo-aktie-";
    private Instant now = Instant.parse("2026-12-28T17:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<String> asked = new ArrayList<>();
    private List<Company> wanted = List.of();
    private String filter = CalendarMarkup.filter();
    /** The site shows the same list whatever is filled in. */
    private boolean ignored;
    @TempDir Path folder;

    private InformerPages.Page answer(URI address) {
        String text = address.toString();
        asked.add(text.substring("https://www.comdirect.de/inf/".length()));
        return switch (text.replaceAll(".*ID_COMPANY=", "company ")) {
            case "company 1" -> new InformerPages.Page(200, "", URI.create(HOLDER + "FR0000DEMO19"));
            case "company 2" -> new InformerPages.Page(200, "", URI.create(HOLDER + "US0000DEMO27"));
            case "company 3" -> new InformerPages.Page(200, "<html>ohne Kennung</html>", address);
            default -> new InformerPages.Page(200, body(text), address);
        };
    }

    private String body(String address) {
        if (address.contains("frankreich.html")) {
            return page("frankreich.html", 0, 1, company("12.02.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Bericht Geschäftsjahr 2026 (bestätigt)", "Frankreich"),
                    company("13.02.2027", "7", "ANDERE SA", "Andere S.A.: Bericht Geschäftsjahr 2026 (bestätigt)", "Frankreich"));
        }
        if (!address.contains("boersenkalender.html")) return CalendarMarkup.nothing();
        if (!address.contains("?")) return filter;
        if (ignored || address.contains("WHO=STRAY9")) {
            return page("boersenkalender.html", 0, 35, company("28.12.2026", "11", "EINE AG", "Eine AG: Investoren Meeting (bestätigt)"),
                    company("28.12.2026", "12", "ZWEITE AG", "Zweite AG: Investoren Meeting (bestätigt)"), company("28.12.2026", "13", "DRITTE AG", "Dritte AG: Investoren Meeting (bestätigt)"));
        }
        if (address.contains("LAND=15")) {
            return page("boersenkalender.html", 0, 1, company("14.01.2027", "2", "DEMO US INC", "Demo US Inc.: Aktiensplit 10:1 (bestätigt)", "USA"),
                    company("15.01.2027", "3", "DEMO NEU INC", "Demo Neu Inc.: Neuemission (unbestätigt)", "USA"),
                    company("15.01.2027", "4", "DEMO FERN LTD", "Demo Fern Ltd.: Neuemission (unbestätigt)", "Hongkong"));
        }
        if (address.contains("WHO=DEMO19")) {
            return page("boersenkalender.html", 0, 1, company("12.02.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Bericht Geschäftsjahr 2026 (bestätigt)", "Frankreich"),
                    company("22.04.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Hauptversammlung (unbestätigt)", "Frankreich"),
                    company("26.04.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Dividende (unbestätigt)", "Frankreich"),
                    company("27.04.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Ex-Dividende (unbestätigt)", "Frankreich"),
                    company("04.05.2027", "1", "DEMO MODE SA", "Demo Mode S.A.: Kapitalmarkttag (unbestätigt)", "Frankreich"));
        }
        if (address.contains("WHO=Demo+US")) {
            return page("boersenkalender.html", 0, 1, company("28.01.2027", "2", "DEMO US INC", "Demo US Inc.: Bericht 4. Quartal 2026 (bestätigt)", "USA"),
                    company("28.01.2027", "2", "DEMO US INC", "Demo US Inc.: Hauptversammlung (bestätigt)", "USA"),
                    company("29.04.2027", "2", "DEMO US INC", "Demo US Inc.: Bericht 1. Quartal 2027 (unbestätigt)", "USA"),
                    company("30.01.2027", "8", "DEMO USEDOM AG", "Demo Usedom AG: Hauptversammlung (bestätigt)"),
                    company("30.01.2027", "9", "DEMO USTER AG", "Demo Uster AG: Hauptversammlung (bestätigt)"));
        }
        return CalendarMarkup.nothing();
    }

    private ComdirectCalendar calendar() {
        return new ComdirectCalendar(new InformerPages(this::answer, clock, time -> { }), clock, folder.resolve("comdirect.properties"), false, () -> wanted);
    }

    private static List<String> lines(EventFeed feed) {
        return feed.events().stream().map(event -> event.timing().date() + " " + event.kind() + " " + (event.subject().isin().isEmpty() ? event.subject().name() : event.subject().isin())).toList();
    }

    @Test
    void anOwnValueIsAskedForByItsNumberForAWholeYear() {
        wanted = List.of(new Company("FR0000DEMO19", "DEMO19", "Demo Mode", true));
        ComdirectCalendar calendar = calendar();
        EventFeed feed = calendar.load(MONTH);

        String question = asked.stream().filter(address -> address.contains("WHO=DEMO19")).findFirst().orElseThrow();
        assertTrue(question.startsWith("boersentermine/boersenkalender.html?FORM_NAME=CalendarForm&SPAN=Y1&KIND=0&KIND=1&") && question.endsWith("&LAND="), question);
        assertEquals(List.of("2027-02-12 EARNINGS_RELEASE FR0000DEMO19", "2027-04-22 GENERAL_MEETING FR0000DEMO19", "2027-04-27 EX_DIVIDEND FR0000DEMO19"),
                lines(feed).stream().filter(line -> line.contains("FR0000")).toList());
        // The number belongs to one company, so its page is not needed.
        assertTrue(asked.stream().noneMatch(address -> address.contains("ID_COMPANY=1")), asked.toString());

        asked.clear();
        now = now.plus(Duration.ofHours(30));
        calendar.load(MONTH);
        assertTrue(asked.stream().noneMatch(address -> address.contains("WHO=DEMO19")), asked.toString());
        now = now.plus(Duration.ofDays(2));
        calendar.load(MONTH);
        assertTrue(asked.stream().anyMatch(address -> address.contains("WHO=DEMO19")), asked.toString());
    }

    @Test
    void withoutANumberTheNameHasToFit() {
        wanted = List.of(new Company("US0000DEMO27", "", "Demo US Inc", true));
        List<String> dates = lines(calendar().load(MONTH));

        assertTrue(dates.contains("2027-01-28 GENERAL_MEETING US0000DEMO27"), dates.toString());
        assertTrue(dates.stream().noneMatch(line -> line.startsWith("2027-01-30")), dates.toString());
    }

    /** The other source knows American companies by their ticker, tells the hour and looks five weeks ahead; this one knows the whole year. */
    @Test
    void theReportsOfAnOwnAmericanCompanyMeetThoseOfTheOtherSource() {
        wanted = List.of(new Company("US0000DEMO27", "", "demu", "Demo US Inc", true));
        EventCalendar shared = new EventCalendar(clock);
        EventSource other = EventSource.of("Finviz", now);
        EventSubject byTicker = EventSubject.company("DEMU", "", "Demo US Inc");
        shared.record(List.of(MarketEvent.earnings(byTicker, EventTiming.us(LocalDate.of(2027, 1, 28), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, other)));
        shared.record(calendar().load(MONTH).events());

        List<CalendarEntry> reports = shared.eventsOf(byTicker).stream().filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE).toList();
        assertEquals(List.of(LocalDate.of(2027, 1, 28), LocalDate.of(2027, 4, 29)), reports.stream().map(entry -> entry.timing().date()).toList());
        CalendarEntry first = reports.getFirst();
        assertEquals("US0000DEMO27 DEMU", first.subject().isin() + " " + first.subject().symbol());
        assertEquals(MarketPhase.AFTER_CLOSE, first.timing().phase());
        assertEquals(List.of("comdirect", "Finviz"), first.sources().stream().map(EventSource::name).toList());
        assertFalse(first.conflicting());
        assertEquals(EventStatus.ESTIMATED, reports.get(1).status());
    }

    @Test
    void americanSplitsAndListingsAreTakenAListingAlsoWithoutAShare() {
        EventFeed feed = calendar().load(MONTH);

        assertEquals(List.of("2027-01-14 STOCK_SPLIT US0000DEMO27", "2027-01-15 LISTING Demo Neu Inc."), lines(feed));
        MarketEvent split = feed.events().get(0);
        assertEquals("Aktiensplit 10:1", split.timing().rawText());
        assertEquals(EventStatus.ESTIMATED, feed.events().get(1).status());
        assertTrue(feed.events().get(1).subject().named());
        String question = asked.stream().filter(address -> address.contains("LAND=15")).findFirst().orElseThrow();
        assertTrue(question.contains("SPAN=M1&KIND=3&KIND=5&LAND=15") || question.contains("SPAN=M1&KIND=3&KIND=5&WHO"), question);
    }

    @Test
    void whenTheFilterIsGoneTheListsOfTheNeighboursAreReadForTheCompaniesWanted() {
        filter = "<html><head><title>Neuer Kalender</title></head><body><form><input name=\"q\"></form></body></html>";
        wanted = List.of(new Company("FR0000DEMO19", "DEMO19", "Demo Mode", true));
        List<String> dates = lines(calendar().load(MONTH));

        assertEquals(List.of("2027-02-12 EARNINGS_RELEASE FR0000DEMO19"), dates);
        assertTrue(asked.contains("boersentermine/frankreich.html") && !asked.contains("boersentermine/schweiz.html"), asked.toString());
        // The other company of the list is not even looked up.
        assertFalse(asked.stream().anyMatch(address -> address.contains("ID_COMPANY=7")), asked.toString());
    }

    @Test
    void aFilterThatDoesNothingIsNotTakenForAnAnswer() {
        ignored = true;
        wanted = List.of(new Company("FR0000DEMO19", "DEMO19", "Demo Mode", true), new Company("US0000DEMO27", "DEMO27", "Demo US", true),
                new Company("US0000DEMO35", "DEMO35", "Demo Dritte", true), new Company("US0000DEMO43", "DEMO43", "Demo Vierte", true));
        ComdirectCalendar calendar = calendar();

        assertEquals(List.of("2027-02-12 EARNINGS_RELEASE FR0000DEMO19"), lines(calendar.load(MONTH)));
        assertEquals(3, asked.stream().filter(address -> address.contains("WHO=")).filter(address -> !address.endsWith("WHO=")).count(), asked.toString());
        assertTrue(asked.stream().noneMatch(address -> address.contains("LAND=15")), asked.toString());
        // Nobody wanted lives in Switzerland.
        assertFalse(asked.contains("boersentermine/schweiz.html"), asked.toString());
    }

    @Test
    void aCompanyTheSiteDoesNotKnowIsNoReasonToStopAskingForTheOthers() {
        wanted = List.of(new Company("US0000DEMO99", "STRAY9", "Demo Fremde", true), new Company("FR0000DEMO19", "DEMO19", "Demo Mode", true));

        assertTrue(lines(calendar().load(MONTH)).contains("2027-02-12 EARNINGS_RELEASE FR0000DEMO19"), asked.toString());
        assertTrue(asked.stream().anyMatch(address -> address.contains("LAND=15")), asked.toString());
    }

    @Test
    void aLongWatchlistLeavesRoomForTheLists() {
        wanted = java.util.stream.IntStream.range(10, 40).mapToObj(index -> new Company("US0000WXYZ" + index, "WXYZ" + index, "Demo Nummer " + index, true)).toList();
        ComdirectCalendar calendar = calendar();
        EventFeed first = calendar.load(MONTH);

        assertTrue(first.more() && asked.contains("boersentermine/deutschland.html"), asked.toString());
        for (int run = 0; run < 5 && first.more(); run++) first = calendar.load(MONTH);
        assertFalse(first.more());
        for (Company company : wanted) assertEquals(1, asked.stream().filter(address -> address.contains("WHO=" + company.wkn())).count(), company.wkn());
    }
}
