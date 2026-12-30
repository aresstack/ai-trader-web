package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the many rows of the sources become for a person. Synthetic companies only. */
class CalendarItemsTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 14);
    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");
    private static final EventSource FINVIZ = EventSource.of("Finviz", NOW);
    private static final EventSource COMDIRECT = EventSource.of("comdirect", NOW);

    private final EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));

    static MarketEvent report(String symbol, String name, double billions, LocalDate day, MarketPhase phase) {
        EventSubject subject = EventSubject.company(symbol, "", name);
        return MarketEvent.earnings(billions == 0 ? subject : subject.withMarketCap(BigDecimal.valueOf(billions * 1e9), "USD"),
                EventTiming.us(day, phase), EventStatus.CONFIRMED, FINVIZ);
    }

    static MarketEvent economic(String title, String country, LocalDate day, LocalTime time, String previous, String consensus, String actual) {
        EventTiming timing = time == null ? EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN) : EventTiming.at(day, time, MarketSession.NEW_YORK);
        return MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country(country), timing, EventStatus.CONFIRMED, FINVIZ)
                .withDetails(new EventDetails.Economic(title, reading(previous), reading(consensus), reading(actual)));
    }

    private static EventDetails.Reading reading(String value) {
        return value == null ? null : new EventDetails.Reading(new BigDecimal(value), "%", "Dec 2026");
    }

    private List<CalendarItem> items(OwnValue... own) {
        return new CalendarItems(EconomicTopics.standard(), List.of(own), Set.of("DE000DEMO109")).of(calendar.all());
    }

    @Test void theRowsOfOneReleaseBecomeOneItemLedByItsKeyFigure() {
        LocalTime morning = LocalTime.of(8, 30);
        calendar.record(List.of(economic("CPI", "USA", DAY, morning, null, null, null), economic("Core Inflation Rate YoY", "USA", DAY, morning, "3.0", "3.0", "3.1"),
                economic("Inflation Rate YoY", "USA", DAY, morning, "2.7", "2.6", "2.8"), economic("Inflation Rate MoM", "USA", DAY, morning, "0.3", "0.2", "0.3"),
                economic("Initial Jobless Claims", "USA", DAY, morning, null, null, null)));

        List<CalendarItem> items = items();

        assertEquals(List.of("US-Inflation", "US-Anträge auf Arbeitslosenhilfe"), items.stream().map(CalendarItem::title).toList());
        CalendarItem inflation = items.getFirst();
        assertEquals(CalendarItem.Size.LARGE, inflation.size());
        assertEquals("2,8 %, erwartet 2,6 %", CalendarText.note(inflation));
        assertTrue(CalendarText.meaning(inflation).startsWith("Die Preise steigen schneller als erwartet."));
        assertEquals(List.of("Inflation zum Vorjahr", "Inflation zum Vormonat", "Kernrate zum Vorjahr"),
                CalendarText.rows(inflation).stream().map(CalendarText.Row::name).toList());
        assertEquals(CalendarItem.Size.MEDIUM, items.get(1).size());
    }

    @Test void aRateDecisionTwoSourcesNameIsOneItem() {
        calendar.record(List.of(
                economic("Fed Interest Rate Decision", "USA", DAY, LocalTime.of(14, 0), "3.75", "3.75", null),
                economic("Fed Press Conference", "USA", DAY, LocalTime.of(14, 30), null, null, null),
                MarketEvent.of(EventKind.CENTRAL_BANK, EventSubject.country("USA"), EventTiming.at(DAY, LocalTime.of(14, 0), MarketSession.NEW_YORK),
                        EventStatus.CONFIRMED, EventSource.of("Federal Reserve", NOW)).withDetails(new EventDetails.Economic("Zinsentscheid der Fed", null, null, null)),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("DE"), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN),
                        EventStatus.CONFIRMED, COMDIRECT).withDetails(new EventDetails.Economic("EZB-Ratssitzung", null, null, null))));

        List<CalendarItem> items = items();

        assertEquals(List.of("Zinsentscheid der Fed", "Zinsentscheid der EZB"), items.stream().map(CalendarItem::title).toList());
        CalendarItem fed = items.getFirst();
        assertEquals(CalendarItem.Group.CENTRAL_BANK, fed.group());
        assertEquals("20:00", fed.moment().shortText());
        assertEquals(List.of("Leitzins, obere Grenze", "Pressekonferenz der Fed"), CalendarText.rows(fed).stream().map(CalendarText.Row::name).toList());
        assertEquals("20:30", CalendarText.rows(fed).get(1).time());
        assertTrue(CalendarText.sources(fed).contains("Finviz"));
    }

    @Test void theSameCompanyFromTwoSourcesAppearsOnceWithItsLargestListing() {
        calendar.record(List.of(report("DMS", "Demo Software SE ADR", 250, DAY, MarketPhase.BEFORE_OPEN),
                MarketEvent.earnings(EventSubject.company("", "DE000DEMO109", "Demo Software SE"), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN),
                        EventStatus.CONFIRMED, COMDIRECT),
                report("DMGA", "Demo Search Inc. Class A", 900, DAY, MarketPhase.AFTER_CLOSE), report("DMGB", "Demo Search Inc. Class C", 890, DAY, MarketPhase.AFTER_CLOSE)));

        List<CalendarItem> items = items();

        assertEquals(List.of("Demo Software", "Demo Search"), items.stream().map(CalendarItem::title).toList());
        assertEquals("DMGA", items.get(1).entry().subject().symbol());
        assertEquals(2, items.get(0).entries().size());
    }

    @Test void bigNamesAreLargeAndOwnValuesComeFirst() {
        calendar.record(List.of(report("DMU", "Demo US Corp", 2100, DAY, MarketPhase.AFTER_CLOSE), report("DMM", "Demo Medium Inc", 40, DAY, MarketPhase.AFTER_CLOSE),
                report("DMX", "Demo Small Ltd", 0.4, DAY, MarketPhase.AFTER_CLOSE)));
        OwnValue mine = new OwnValue("Demo Small", Set.of("dmx"), OwnValue.Relation.UNDERLYING, "Optionsschein DEMO12", null);

        List<CalendarItem> items = items(mine);

        assertEquals(List.of("Demo Small", "Demo US", "Demo Medium"), items.stream().map(CalendarItem::title).toList());
        assertEquals(List.of(CalendarItem.Size.MEDIUM, CalendarItem.Size.LARGE, CalendarItem.Size.MEDIUM), items.stream().map(CalendarItem::size).toList());
        assertEquals("Basiswert von Optionsschein DEMO12", items.getFirst().own().text());
        assertEquals(1, items.stream().filter(CalendarSelection.MINE::shows).count());
        assertEquals(List.of("Demo Small", "Demo US"), items.stream().filter(CalendarSelection.IMPORTANT::shows).map(CalendarItem::title).toList());
    }

    @Test void everyChoiceShowsWhatItsNameSays() {
        calendar.record(List.of(report("DMU", "Demo US Corp", 2100, DAY, MarketPhase.AFTER_CLOSE),
                MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofSymbol("DME"), EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, FINVIZ)
                        .withDetails(new EventDetails.Dividend(new BigDecimal("0.25"), "USD")),
                economic("Redbook YoY", "USA", DAY, LocalTime.of(8, 55), "5.1", null, null), economic("Non Farm Payrolls", "USA", DAY, LocalTime.of(8, 30), null, null, null)));
        ExpiryDays expiry = new ExpiryDays(VenueCalendars.newYork(), VenueCalendars.of("ETR"), calendar.clock());
        calendar.record(expiry.load(EventQuery.between(DAY, DAY.plusDays(1))).events());

        List<CalendarItem> items = items();

        assertEquals(List.of("Demo US"), titles(items, CalendarSelection.REPORTS));
        assertEquals(List.of("US-Arbeitsmarktbericht", "US-Handelsumsatz der Woche"), titles(items, CalendarSelection.ECONOMY));
        assertEquals(List.of("DME"), titles(items, CalendarSelection.DIVIDENDS));
        assertEquals(List.of("Verfallstag"), titles(items, CalendarSelection.EXPIRY));
        assertEquals(5, titles(items, CalendarSelection.ALL).size());
        assertFalse(titles(items, CalendarSelection.IMPORTANT).contains("US-Handelsumsatz der Woche"));
        assertEquals("Ex-Tag, 0,25 $ je Aktie", CalendarText.note(items.stream().filter(CalendarSelection.DIVIDENDS::shows).findFirst().orElseThrow()));
    }

    private static List<String> titles(List<CalendarItem> items, CalendarSelection selection) {
        return items.stream().filter(selection::shows).map(CalendarItem::title).toList();
    }

    @Test void aReportSaysWhatWasExpectedAndHowItTurnedOut() {
        EventDetails.Earnings expected = new EventDetails.Earnings(new BigDecimal("4.85"), null, new BigDecimal("65000000000"), null, "USD");
        calendar.record(List.of(report("DMU", "Demo US Corp", 2100, DAY, MarketPhase.AFTER_CLOSE).withDetails(expected)));
        assertEquals("erwartet 4,85 $ je Aktie", CalendarText.note(items().getFirst()));
        assertEquals("Gewinn je Aktie 4,85 $, Umsatz 65 Mrd. $", EventPhrases.expectation(CalendarText.earnings(items().getFirst())));

        calendar.record(List.of(report("DMU", "Demo US Corp", 2100, DAY, MarketPhase.AFTER_CLOSE)
                .withDetails(new EventDetails.Earnings(new BigDecimal("4.85"), new BigDecimal("4.20"), null, null, "USD"))));
        assertEquals("schlechter als erwartet", CalendarText.note(items().getFirst()));
        assertTrue(CalendarText.published(items().getFirst()));
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            Demo US Corp                       | Demo US
            Demo Software SE ADR               | Demo Software
            Demo Search Inc. Class A           | Demo Search
            JDemo Chase & Co                   | JDemo Chase
            Demo Group Holding Ltd ADR         | Demo
            On Holding AG                      | On
            E.DEMO SE NA O.N.                  | E.DEMO
            Demo Telekom AG Namens-Aktien o.N. | Demo Telekom
            Group                              | Group
            """)
    void companiesAreCalledAsPeopleCallThem(String name, String shortName) {
        assertEquals(shortName, CompanyNames.shortName(name));
    }
}
