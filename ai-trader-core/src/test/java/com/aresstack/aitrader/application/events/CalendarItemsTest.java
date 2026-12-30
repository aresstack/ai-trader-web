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

    /** Reminders and other windows open a date by its key. */
    @Test void twoDecisionsOfOneGovernmentOnOneDayCanBeToldApart() {
        calendar.record(List.of("US-Zölle auf Demomöbel steigen", "Neue Preise für Demomittel gelten").stream()
                .map(title -> MarketEvent.of(EventKind.POLITICS, EventSubject.country("USA"), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN),
                        EventStatus.CONFIRMED, EventSource.of("Demo", NOW)).withDetails(new EventDetails.Economic(title, null, null, null))).toList());

        assertEquals(2, items().stream().map(CalendarItem::key).distinct().count());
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

    /** In a month with ten giants the dates that move all of them must not drop out of the list of what counts. */
    @Test void whatMovesAllPricesComesBeforeTheLargestCompany() {
        calendar.record(List.of(report("DMG", "Demo Giant Corp", 3000, DAY, MarketPhase.AFTER_CLOSE), report("DML", "Demo Large Corp", 1500, DAY, MarketPhase.AFTER_CLOSE),
                economic("Fed Interest Rate Decision", "USA", DAY, LocalTime.of(14, 0), "4.25", null, null), economic("Inflation Rate YoY", "USA", DAY, LocalTime.of(8, 30), "2.7", null, null),
                economic("Non Farm Payrolls", "USA", DAY, LocalTime.of(8, 30), "150", null, null), economic("Retail Sales MoM", "USA", DAY, LocalTime.of(8, 30), "0.1", null, null)));

        assertEquals(List.of("Zinsentscheid der Fed", "Demo Giant", "US-Inflation", "US-Arbeitsmarktbericht", "Demo Large", "US-Einzelhandelsumsatz"),
                items().stream().sorted(CalendarItems.BY_IMPORTANCE).map(CalendarItem::title).toList());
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
        assertEquals(List.of(), titles(items, CalendarSelection.COMPANY));
        assertEquals(5, titles(items, CalendarSelection.ALL).size());
        assertFalse(titles(items, CalendarSelection.IMPORTANT).contains("US-Handelsumsatz der Woche"));
        assertEquals("Ex-Tag, 0,25 $ je Aktie", CalendarText.note(items.stream().filter(CalendarSelection.DIVIDENDS::shows).findFirst().orElseThrow()));
    }

    @Test void theDayADividendIsPaidConcernsOnlyWhoeverHoldsTheShare() {
        calendar.record(List.of(dated(EventKind.DIVIDEND_PAYMENT, EventSubject.company("DMS", "DE000DEMO109", "Demo Software SE"), DAY, ""),
                dated(EventKind.EX_DIVIDEND, EventSubject.company("DMS", "DE000DEMO109", "Demo Software SE"), DAY.minusDays(2), "")));
        for (OwnValue.Relation relation : OwnValue.Relation.values()) {
            List<CalendarItem> items = items(new OwnValue("Demo Software", Set.of("DE000DEMO109"), relation, "", null));
            List<CalendarItem.Group> shown = items.stream().filter(CalendarSelection.MINE::shows).map(CalendarItem::group).toList();
            assertEquals(relation == OwnValue.Relation.HELD ? List.of(CalendarItem.Group.EX_DIVIDEND, CalendarItem.Group.DIVIDEND_PAYMENT) : List.of(CalendarItem.Group.EX_DIVIDEND),
                    shown, relation.name());
            assertEquals(2, items.stream().filter(CalendarSelection.DIVIDENDS::shows).count());
        }
    }

    private static MarketEvent dated(EventKind kind, EventSubject subject, LocalDate day, String words) {
        return MarketEvent.of(kind, subject, EventTiming.on(day, MarketPhase.UNKNOWN, MarketSession.BERLIN).withRawText(words), EventStatus.CONFIRMED, COMDIRECT);
    }

    private static MarketEvent closed(String country, LocalDate day, String holiday) {
        return dated(EventKind.EXCHANGE_HOLIDAY, EventSubject.country(country), day, holiday).withDetails(new EventDetails.Economic("Börse geschlossen", null, null, null));
    }

    private static CalendarItem only(List<CalendarItem> items, CalendarItem.Group group) {
        return items.stream().filter(item -> item.group() == group).reduce((one, two) -> { throw new AssertionError(one + " and " + two); }).orElseThrow();
    }

    @Test void whatElseACompanyAnnouncesHasAChoiceOfItsOwnAndSaysWhatItMeans() {
        EventSubject german = EventSubject.company("", "DE000DEMO109", "Demo Software SE"), american = EventSubject.company("DMU", "US000DEMO019", "Demo US Corp");
        calendar.record(List.of(dated(EventKind.GENERAL_MEETING, german, DAY.plusDays(1), ""), dated(EventKind.STOCK_SPLIT, american, DAY, "Aktiensplit 5:1"),
                dated(EventKind.CAPITAL_MEASURE, german, DAY, "Kapitalerhöhung mit Bezugsrecht"), dated(EventKind.LISTING, EventSubject.company("", "", "Demo Neuland AG"), DAY, ""),
                dated(EventKind.LISTING, EventSubject.company("", "", "Demo Neufeld AG"), DAY, "")));
        List<CalendarItem> items = items();

        assertEquals(Set.of("Demo Software", "Demo US", "Demo Neuland", "Demo Neufeld"), Set.copyOf(titles(items, CalendarSelection.COMPANY)));
        assertEquals(List.of(), titles(items, CalendarSelection.ECONOMY));
        CalendarItem split = only(items, CalendarItem.Group.SPLIT), capital = only(items, CalendarItem.Group.CAPITAL), meeting = only(items, CalendarItem.Group.MEETING);
        assertEquals("Aktiensplit 5:1", CalendarText.note(split));
        assertEquals("Hauptversammlung", CalendarText.note(meeting));
        assertTrue(CalendarText.line(split, DAY).endsWith("Aktiensplit Demo US, Aktiensplit 5:1"), CalendarText.line(split, DAY));
        assertTrue(consequence(split).startsWith("Aus einer Aktie werden mehrere") && consequence(split).endsWith(CapitalStep.PRODUCTS), consequence(split));
        assertTrue(consequence(capital).startsWith("Die Firma gibt neue Aktien aus"), consequence(capital));
        // The meeting is on a Friday, so the share trades without the dividend from Monday on.
        assertTrue(consequence(meeting).contains("hier am Montag, 18. Januar."), consequence(meeting));
        CalendarItem listing = items.stream().filter(item -> item.title().equals("Demo Neuland")).findFirst().orElseThrow();
        assertEquals("listing-demo-neuland-ag-2027-01-14", listing.key().replace(" ", "-"));
        assertTrue(consequence(listing).startsWith("Die Aktie wird zum ersten Mal"), consequence(listing));
    }

    private static String consequence(CalendarItem item) {
        return CalendarText.consequence(item, VenueCalendars.of("ETR"), DAY);
    }

    @ParameterizedTest
    @CsvSource({"Aktiensplit 1:4, SPLIT", "Reverse Split 1:10, MERGER", "Aktienzusammenlegung, MERGER", "Ausgabe von Berichtigungsaktien, FREE_SHARES", "Spin-off, SPIN_OFF",
            "Kapitalerhöhung, NEW_SHARES", "Kapitalherabsetzung, REDUCTION", "Kapitalmaßnahme, OTHER"})
    void theStepIsReadFromTheWordsOfTheSource(String words, CapitalStep step) {
        calendar.record(List.of(dated(EventKind.CAPITAL_MEASURE, EventSubject.company("", "DE000DEMO109", "Demo Software SE"), DAY, words)));
        assertEquals(step, CapitalStep.of(items().getFirst().entry()));
    }

    @Test void exchangesThatStayClosedOnOneDayAreOneItem() {
        calendar.record(List.of(closed("Japan", DAY, "Tag der Erwachsenen"), closed("Großbritannien", DAY, "Boxing Day"), closed("Japan", DAY.plusDays(1), ""),
                closed("Schweiz", DAY, "Berchtoldstag"), closed("Österreich", DAY, "Neujahr")));
        List<CalendarItem> items = items();

        assertEquals(List.of("London, Tokio und 2 weitere geschlossen", "Tokio geschlossen"), items.stream().map(CalendarItem::title).toList());
        assertEquals(List.of("London: Boxing Day", "Tokio: Tag der Erwachsenen", "Zürich: Berchtoldstag", "Wien: Neujahr"), CalendarText.closed(items.getFirst()));
        assertEquals(List.of("London", "Tokio", "Zürich", "Wien"), CalendarText.closedCities(items.getFirst()));
        assertEquals(List.of("Tokio"), CalendarText.closed(items.get(1)));
        assertEquals(CalendarItem.Group.HOLIDAY, items.getFirst().group());
        assertTrue(CalendarSelection.ECONOMY.shows(items.getFirst()) && !CalendarSelection.IMPORTANT.shows(items.getFirst()));
        assertFalse(consequence(items.getFirst()).isEmpty());
    }

    @Test void aReportThatTwoSourcesPutOnDifferentDaysIsOneItemOnTheSurerDay() {
        EventDetails.Earnings expected = new EventDetails.Earnings(new BigDecimal("1.50"), null, null, null, "USD");
        MarketEvent guessed = MarketEvent.earnings(EventSubject.company("DMS", "", "Demo Software SE ADR").withMarketCap(BigDecimal.valueOf(250e9), "USD"),
                EventTiming.us(DAY.plusDays(4), MarketPhase.AFTER_CLOSE), EventStatus.UNKNOWN, FINVIZ).withDetails(expected);
        EventSubject german = EventSubject.company("", "DE000DEMO109", "Demo Software SE");
        calendar.record(List.of(guessed, MarketEvent.earnings(german, EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED, COMDIRECT),
                MarketEvent.earnings(german, EventTiming.on(DAY.plusDays(90), MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.ESTIMATED, COMDIRECT)));
        List<CalendarItem> items = items();

        assertEquals(List.of(DAY, DAY.plusDays(90)), items.stream().map(CalendarItem::day).toList());
        CalendarItem report = items.getFirst();
        assertEquals(CalendarItem.Size.LARGE, report.size());
        assertEquals("erwartet 1,50 $ je Aktie", CalendarText.note(report));
        assertEquals("", report.moment().shortText());
        assertEquals("Die Quellen sind sich nicht einig: Finviz 18.01.27 nach Handelsschluss, comdirect 14.01.27.", CalendarText.certainty(report));
        assertEquals("Finviz, comdirect", CalendarText.sources(report));
        assertFalse(items.get(1).conflicting());
    }

    /** The guess brings the expected profit, so it is the entry that tells most; the day is the announced one all the same. */
    @Test void aGuessedDayBesideAnAnnouncedOneIsNeitherAContradictionNorMakesTheReportAGuess() {
        MarketEvent guessed = MarketEvent.earnings(EventSubject.company("DMS", "", "Demo Software SE ADR"), EventTiming.us(DAY.plusDays(4), MarketPhase.UNKNOWN),
                EventStatus.ESTIMATED, FINVIZ).withDetails(new EventDetails.Earnings(new BigDecimal("1.50"), null, null, null, "USD"));
        calendar.record(List.of(guessed, MarketEvent.earnings(EventSubject.company("", "DE000DEMO109", "Demo Software SE"),
                EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED, COMDIRECT)));
        CalendarItem report = items().getFirst();

        assertEquals(1, items().size());
        assertEquals(DAY, report.day());
        assertEquals(EventStatus.ESTIMATED, report.entry().status());
        assertFalse(report.estimated() || report.conflicting());
        assertEquals("", CalendarText.certainty(report));
        assertEquals("erwartet 1,50 $ je Aktie", ItemBrief.of(report, null).text());
    }

    @Test void twoCompaniesThatShareAShortNameStayTwo() {
        calendar.record(List.of(report("DMO", "Demo & Co. Inc", 200, DAY, MarketPhase.BEFORE_OPEN), report("DMT", "Demo Test Inc", 200, DAY, MarketPhase.BEFORE_OPEN),
                MarketEvent.earnings(EventSubject.company("", "DE000DEMO117", "Demo KGaA"), EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED, COMDIRECT),
                MarketEvent.earnings(EventSubject.company("", "US000DEMO027", "Demo Test"), EventTiming.on(DAY.plusDays(1), MarketPhase.UNKNOWN, MarketSession.BERLIN), EventStatus.CONFIRMED, COMDIRECT)));
        assertEquals(List.of("DE000DEMO117", "DMO", "DMT"), items().stream().map(item -> item.entry().subject().display()).sorted().toList());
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
        assertEquals(shortName, CompanyNames.spoken(name));
    }

    @ParameterizedTest @CsvSource(delimiter = '|', textBlock = """
            International Business Machines Corp    | IBM
            IBM Corp.                               | IBM
            Taiwan Semiconductor Manufacturing ADR  | TSMC
            Unitedhealth Group Inc                  | UnitedHealth
            Bank Of America Corp                    | Bank of America
            Estee Lauder Cos., Inc                  | Estée Lauder
            America Movil SAB de CV ADR             | América Móvil
            First Citizens Bancshares Inc (NC)      | First Citizens Bancshares
            Peoples Bancorp Inc (Marietta, OH)      | Peoples Bancorp
            Demo Bank (China) Limited ADR           | Demo Bank (China)
            Demo Brew SA/NV ADR                     | Demo Brew
            Demo Coin Inc - VR PRF PERPETUAL USD 100 - Ser A | Demo Coin Vorzugsaktie A
            Demo Coin Inc - 8 PRF PERPETUAL USD 100 | Demo Coin Vorzugsaktie
            DemoGLOBAL - Global Income Fund Inc     | DemoGLOBAL - Global Income Fund
            Merck & Co. Inc.                        | Merck (USA)
            Merck KGaA                              | Merck
            GE Aerospace                            | GE Aerospace
            """)
    void aNameEverybodyKnowsStandsForTheRegisteredOne(String name, String spoken) {
        assertEquals(spoken, CompanyNames.spoken(name));
    }

    @Test void whatAPreferredSharePaysIsNoDividendOfTheShareEverybodyKnows() {
        EventSubject preferred = EventSubject.company("DMCP", "", "Demo Coin Inc - VR PRF PERPETUAL USD 100 - Ser A").withClassification("Financial", "Asset Management");
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, preferred, EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, FINVIZ)));

        assertEquals(List.of(), items());
        assertEquals(List.of("Demo Coin Vorzugsaktie A"), items(new OwnValue("Demo Coin Vorzug", Set.of("DMCP"), OwnValue.Relation.WATCHED, "", null)).stream().map(CalendarItem::title).toList());
    }

    @Test void whatFundsPayOutIsToldToWhoeverHasOne() {
        EventSubject fund = EventSubject.company("DEMF", "", "Demo Income ETF").withClassification("Financial", "Exchange Traded Fund");
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, fund, EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, FINVIZ),
                MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.company("DMU", "", "Demo US Corp"), EventTiming.us(DAY, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, FINVIZ)));

        assertEquals(List.of("Demo US"), items().stream().map(CalendarItem::title).toList());
        OwnValue mine = new OwnValue("Demo Income ETF", Set.of("DEMF"), OwnValue.Relation.WATCHED, "", null);
        assertEquals(List.of("Demo Income ETF", "Demo US"), items(mine).stream().map(CalendarItem::title).toList());
    }

    @Test void figuresBelowOneMillionAreToldInThousandsWhenAllOfThemAre() {
        CalendarItem homes = homes("0.632", "0.652", "0.562");
        assertEquals("562 Tsd., erwartet 652 Tsd.", CalendarText.note(homes));
        assertEquals(List.of(new CalendarText.Row("Verkaufte neue Häuser im Jahr", "", "632 Tsd.", "652 Tsd.", "562 Tsd.", -1)), CalendarText.rows(homes));
        assertEquals("erwartet 650 Tsd.", CalendarText.note(homes("0.614", "0.65", null)));
        assertEquals("0,95 Mio., erwartet 1,05 Mio.", CalendarText.note(homes("0.9", "1.05", "0.95")), "side by side they keep one unit");
        assertEquals("0,95 Mio., erwartet 0,97 Mio.", CalendarText.note(homes("1.02", "0.97", "0.95")));
        assertEquals("0 Mio.", CalendarText.note(homes(null, null, "0")));
    }

    private static CalendarItem homes(String previous, String consensus, String actual) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, ZoneId.of("Europe/Berlin")));
        calendar.record(List.of(MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country("USA"), EventTiming.at(DAY, LocalTime.of(10, 0), MarketSession.NEW_YORK),
                EventStatus.CONFIRMED, FINVIZ).withDetails(new EventDetails.Economic("New Home Sales", millions(previous), millions(consensus), millions(actual)))));
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(calendar.all()).getFirst();
    }

    private static EventDetails.Reading millions(String value) {
        return value == null ? null : new EventDetails.Reading(new BigDecimal(value), "M", "Nov 2026");
    }

    @Test void aRowThatIsNotTheKeyFigureNeverSpeaksForTheWholeRelease() {
        LocalTime morning = LocalTime.of(8, 30);
        calendar.record(List.of(economic("Balance of Trade", "USA", DAY, morning, null, null, null), economic("Exports", "USA", DAY, morning, "331.4", null, null),
                economic("Imports", "USA", DAY, morning, "451.6", null, null)));

        CalendarItem trade = items().getFirst();

        assertEquals("US-Außenhandel", trade.title());
        assertEquals("", CalendarText.note(trade), "331,4 are the exports, not the balance");
        assertEquals(List.of("Ausfuhren", "Einfuhren"), CalendarText.rows(trade).stream().map(CalendarText.Row::name).toList());
    }
}
