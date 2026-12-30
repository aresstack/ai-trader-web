package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.briefing.ReportReactions;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarReader;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.ExpiryDays;
import com.aresstack.aitrader.application.events.OwnValue;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventDetails.Reading;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventsCardTest {
    private static final String ALPHA = "XX000000DE01", CALL = "XX000000DE04", SHARE = "XX000000US01";
    private final TodayMarket market = new TodayMarket("2026-03-04T10:00:00");
    private Map<String, Underlyings.Behind> behind = Map.of();
    private final List<MarketEvent> events = new ArrayList<>();
    private final List<OwnValue> mine = new ArrayList<>();
    private EventsCard.Reports reports = EventsCard.Reports.none();
    private boolean read = true;
    /** Days the calendar was asked to read before everything else. */
    private final List<String> wanted = new ArrayList<>();
    private DepotSource depot = DepotSource.none(), practice = DepotSource.none();

    EventsCardTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(CALL, "Demo Call 120", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
    }

    private EventsCard card() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(market.now, ZoneOffset.UTC));
        calendar.record(events);
        calendar.record(new ExpiryDays(TodayMoment.newYork(), TodayMoment.xetra(), calendar.clock())
                .load(EventQuery.between(market.moment().today().minusDays(10), market.moment().today().plusDays(30))).events());
        CalendarReader reader = new CalendarReader() {
            @Override public List<CalendarItem> between(LocalDate from, LocalDate to) {
                return new CalendarItems(EconomicTopics.standard(), mine, Set.of()).of(calendar.entries(EventQuery.between(from.minusDays(1), to.plusDays(1)))).stream()
                        .filter(item -> !item.day().isBefore(from) && !item.day().isAfter(to)).toList();
            }

            @Override public List<OwnValue> own() {
                return mine;
            }

            @Override public void readFirst(LocalDate from, LocalDate to) {
                wanted.add(from + " " + to);
            }
        };
        OwnValues values = new OwnValues(() -> List.of(market.watchlist("Meine", ALPHA, CALL)), depot, practice, market.instruments(),
                (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
        return new EventsCard(reader, day -> read, reports, values, market.nanos::get);
    }

    private TodayContent load() {
        return card().load(market.moment());
    }

    private EventSource source() {
        return new EventSource("Demo", "", market.now);
    }

    private static List<String> texts(TodayContent content) {
        return content.lines().stream().map(line -> (line.lead().isEmpty() ? "" : line.lead() + " | ") + line.text() + (line.note().isEmpty() ? "" : " | " + line.note())
                + (line.past() ? " | vorbei" : "")).toList();
    }

    private void earnings(String symbol, String isin, String name, String day, MarketPhase phase, double billions, EventDetails.Earnings details) {
        EventSubject subject = EventSubject.company(symbol, isin, name);
        if (billions > 0) subject = subject.withMarketCap(BigDecimal.valueOf(billions * 1e9), "USD");
        events.add(MarketEvent.earnings(subject, EventTiming.us(LocalDate.parse(day), phase), EventStatus.CONFIRMED, source()).withDetails(details));
    }

    private void figure(String title, String country, String day, LocalTime time, Reading previous, Reading consensus, Reading actual) {
        boolean american = country.equals("USA");
        EventTiming timing = time == null ? EventTiming.on(LocalDate.parse(day), MarketPhase.UNKNOWN, MarketSession.BERLIN)
                : EventTiming.at(LocalDate.parse(day), time, american ? MarketSession.NEW_YORK : MarketSession.BERLIN);
        events.add(MarketEvent.of(EventKind.ECONOMIC_RELEASE, EventSubject.country(country), timing, EventStatus.CONFIRMED, source())
                .withDetails(new EventDetails.Economic(title, previous, consensus, actual)));
    }

    private static Reading percent(String value) {
        return new Reading(new BigDecimal(value), "%", "Feb 2026");
    }

    private static EventDetails.Earnings expected(String estimate) {
        return new EventDetails.Earnings(new BigDecimal(estimate), null, null, null, "USD");
    }

    @Test
    void theDayIsToldByTheClockInPlainGerman() {
        earnings("DEMOA", "", "Demo Software Inc.", "2026-03-04", MarketPhase.AFTER_CLOSE, 1400, expected("2.67"));
        earnings("DEMOB", "", "Demo Kleinkram Inc.", "2026-03-04", MarketPhase.AFTER_CLOSE, 3, expected("0.12"));
        figure("Inflation Rate YoY", "USA", "2026-03-04", LocalTime.of(8, 30), percent("2.7"), percent("2.6"), null);
        figure("Core Inflation Rate YoY", "USA", "2026-03-04", LocalTime.of(8, 30), percent("3.1"), percent("3.0"), null);
        figure("4-Week Bill Auction", "USA", "2026-03-04", LocalTime.of(11, 30), percent("3.6"), null, null);
        TodayContent content = load();
        assertEquals(List.of("14:30 | US-Inflation | erwartet 2,6 %", "ab 22:00 | Demo Software | Quartalszahlen, erwartet 2,67 $ je Aktie"), texts(content));
        assertTrue(content.lines().get(0).detail().startsWith("Mittwoch, 4. März, 14:30 Uhr"), content.lines().get(0).detail());
        assertTrue(content.lines().get(0).detail().contains("Kernrate"), content.lines().get(0).detail());
        assertEquals("", content.title());
        assertEquals(PanelKind.EVENT_CALENDAR, content.lines().get(0).target().window());
        assertFalse(content.lines().get(0).target().reference().isEmpty());
        assertFalse(content.pending());
    }

    @Test
    void whatConcernsTheUserCountsMostAlsoThroughAWarrant() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        mine.add(new OwnValue("Demo Chip Corp.", Set.of(SHARE, "DEMOC"), OwnValue.Relation.UNDERLYING, "Demo Call 120", market.instrument(CALL)));
        mine.add(new OwnValue("Demo Alpha AG", Set.of(ALPHA), OwnValue.Relation.WATCHED, "Meine", market.instrument(ALPHA)));
        earnings("DEMOC", SHARE, "Demo Chip Corporation Holdings", "2026-03-04", MarketPhase.BEFORE_OPEN, 12, expected("1.10"));
        events.add(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.company("", ALPHA, "Demo Alpha AG"), EventTiming.on(LocalDate.of(2026, 3, 4), MarketPhase.UNKNOWN, MarketSession.BERLIN),
                EventStatus.CONFIRMED, source()).withDetails(new EventDetails.Dividend(new BigDecimal("1.2"), "EUR")));
        TodayContent content = load();
        assertEquals(List.of("vor 15:30 | Demo Chip | Quartalszahlen, erwartet 1,10 $ je Aktie", "Demo Alpha | Erster Tag ohne die Dividende von 1,20 € je Aktie"), texts(content));
        assertTrue(content.lines().stream().allMatch(TodayLine::own));
        assertTrue(content.lines().get(0).detail().contains("Basiswert von Demo Call 120"), content.lines().get(0).detail());
        assertEquals(SHARE, content.lines().get(0).target().instrument().isin());
    }

    @Test
    void onAFullDayTheDepotComesFirstAndACentralBankIsNeverPushedOut() {
        mine.add(new OwnValue("Demo Chip Corp.", Set.of(SHARE), OwnValue.Relation.HELD, "", market.instrument(SHARE)));
        earnings("DEMOC", SHARE, "Demo Chip Corp.", "2026-03-04", MarketPhase.AFTER_CLOSE, 2, expected("1.10"));
        for (int i = 0; i < 6; i++) earnings("DEMO" + i, "", "Demo Firma" + i + " Inc.", "2026-03-04", MarketPhase.AFTER_CLOSE, 600 + i, expected("2.10"));
        figure("Fed Interest Rate Decision", "USA", "2026-03-04", LocalTime.of(14, 0), percent("3.75"), percent("3.75"), null);
        List<String> texts = texts(load());
        assertEquals(5, texts.size());
        assertTrue(texts.get(0).startsWith("20:00 | Zinsentscheid der Fed"), texts.toString());
        assertTrue(texts.stream().anyMatch(text -> text.contains("Demo Chip")), texts.toString());
        assertFalse(texts.stream().anyMatch(text -> text.contains("Demo Firma0")), texts.toString());
    }

    private static DepotSource holding(String isin) {
        return () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position(isin, 10, 50)), List.of(), List.of(), null));
    }

    @Test
    void theReportOfAWatchedCompanyIsNotPushedOutByLargeOnesNobodyWatches() {
        mine.add(new OwnValue("Demo Alpha AG", Set.of(ALPHA), OwnValue.Relation.WATCHED, "Meine", market.instrument(ALPHA)));
        earnings("", ALPHA, "Demo Alpha AG", "2026-03-04", MarketPhase.AFTER_CLOSE, 2, expected("1.10"));
        for (int i = 0; i < 6; i++) earnings("DEMO" + i, "", "Demo Firma" + i + " Inc.", "2026-03-04", MarketPhase.AFTER_CLOSE, 300 + i, expected("2.10"));
        figure("Fed Interest Rate Decision", "USA", "2026-03-04", LocalTime.of(14, 0), percent("3.75"), percent("3.75"), null);
        List<String> texts = texts(load());
        assertEquals(5, texts.size());
        assertTrue(texts.get(0).startsWith("20:00 | Zinsentscheid der Fed"), texts.toString());
        assertTrue(texts.stream().anyMatch(text -> text.contains("Demo Alpha")), texts.toString());
    }

    @Test
    void whatIsOnlyInThePracticeAccountIsNotTakenForAHolding() {
        practice = holding(ALPHA);
        // The practice account is the chosen depot, so the calendar calls what it holds "im Depot".
        mine.add(new OwnValue("Demo Alpha AG", Set.of(ALPHA), OwnValue.Relation.HELD, "", market.instrument(ALPHA)));
        earnings("", ALPHA, "Demo Alpha AG", "2026-03-04", MarketPhase.AFTER_CLOSE, 2, expected("1.10"));
        for (int i = 0; i < 5; i++) figure(List.of("Inflation Rate YoY", "Non Farm Payrolls", "ISM Manufacturing PMI", "Fed Interest Rate Decision", "GDP Growth Rate QoQ").get(i), "USA",
                "2026-03-04", LocalTime.of(8 + i, 30), percent("2.7"), percent("2.6"), null);
        TodayLine line = load().lines().stream().filter(date -> date.text().equals("Demo Alpha")).findFirst().orElseThrow();
        assertTrue(line.detail().contains("Im Übungskonto") && !line.detail().contains("Im Depot"), line.detail());
        // Once it is in the depot as well, that is what counts.
        depot = holding(ALPHA);
        line = load().lines().stream().filter(date -> date.text().equals("Demo Alpha")).findFirst().orElseThrow();
        assertTrue(line.detail().contains("Im Depot") && !line.detail().contains("Übungskonto"), line.detail());
        assertEquals(ALPHA, line.target().instrument().isin());
    }

    @Test
    void whatIsPublishedShowsItsResultAndThePriceMove() {
        market.now = TodayMarket.berlin("2026-03-04T16:30:00");
        figure("Inflation Rate YoY", "USA", "2026-03-04", LocalTime.of(8, 30), percent("2.7"), percent("2.6"), percent("2.9"));
        earnings("DEMOA", "", "Demo Software Inc.", "2026-03-04", MarketPhase.BEFORE_OPEN, 1400,
                new EventDetails.Earnings(new BigDecimal("2.67"), new BigDecimal("2.71"), null, null, "USD"));
        reports = company -> new EarningsRecord(company, List.of(report(LocalDate.of(2026, 3, 4), 4.2)), "", market.now);
        TodayContent content = load();
        assertEquals(List.of("14:30 | US-Inflation | 2,9 %, erwartet 2,6 % | vorbei", "vor 15:30 | Demo Software | Quartalszahlen, besser als erwartet | vorbei"), texts(content));
        assertTrue(content.lines().get(0).detail().contains("schneller als erwartet"), content.lines().get(0).detail());
        assertEquals("+4,20 %", content.lines().get(1).change());
        assertEquals(TodayLine.Trend.UP, content.lines().get(1).trend());
    }

    private static PastReport report(LocalDate day, double reaction) {
        return new PastReport(day, MarketPhase.BEFORE_OPEN, "", null, ReportReactions.Surprise.BETTER, java.util.OptionalDouble.of(reaction), day, false, "");
    }

    @Test
    void beforeAReportTheUsualMoveTellsMoreThanTheProfitInCents() {
        earnings("DEMOA", "", "Demo Software Inc.", "2026-03-04", MarketPhase.AFTER_CLOSE, 1400, expected("2.67"));
        List<PastReport> past = new ArrayList<>();
        for (int i = 1; i <= 8; i++) past.add(report(LocalDate.of(2026, 3, 4).minusMonths(3L * i), i % 2 == 0 ? 6 : -6));
        reports = company -> new EarningsRecord(company, past, "", market.now);
        TodayLine line = load().lines().get(0);
        assertEquals("Quartalszahlen, üblich ±6 %", line.note());
        assertTrue(line.detail().contains("Der Kurs bewegt sich nach Zahlen meist um 6 %"), line.detail());
        assertEquals("", line.change());
    }

    @Test
    void inTheEveningTomorrowJoinsIn() {
        market.now = TodayMarket.berlin("2026-03-04T19:00:00");
        figure("Non Farm Payrolls", "USA", "2026-03-05", LocalTime.of(8, 30), null, new Reading(new BigDecimal("60"), "K", "Feb"), null);
        TodayContent content = load();
        assertEquals("Heute und morgen", content.title());
        assertEquals(1, content.lines().size());
        assertEquals("Do 14:30", content.lines().get(0).lead());
        market.now = TodayMarket.berlin("2026-03-06T19:00:00");
        assertEquals("Heute und Montag", load().title());
    }

    @Test
    void whatAQuietDayLeavesFreeIsFilledWithWhatComesNext() {
        figure("Fed Interest Rate Decision", "USA", "2026-03-06", LocalTime.of(14, 0), percent("3.75"), percent("3.75"), null);
        TodayContent content = load();
        assertEquals("Heute und die nächsten Tage", content.title());
        assertEquals(List.of("Heute steht nichts Wichtiges an.", "Fr 20:00 | Zinsentscheid der Fed | erwartet 3,75 %"), texts(content));
        figure("Inflation Rate YoY", "USA", "2026-03-04", LocalTime.of(8, 30), percent("2.7"), percent("2.6"), null);
        content = load();
        assertEquals("Heute und die nächsten Tage", content.title());
        assertEquals(List.of("14:30 | US-Inflation | erwartet 2,6 %", "Fr 20:00 | Zinsentscheid der Fed | erwartet 3,75 %"), texts(content));
    }

    @Test
    void atTheWeekendTheNextWeekIsShownDayByDay() {
        market.now = TodayMarket.berlin("2026-03-14T11:00:00");
        figure("Fed Interest Rate Decision", "USA", "2026-03-18", LocalTime.of(14, 0), percent("3.75"), percent("3.75"), null);
        figure("Fed Press Conference", "USA", "2026-03-18", LocalTime.of(14, 30), null, null, null);
        TodayContent content = load();
        assertEquals("Nächste Woche", content.title());
        // New York changed its clocks a week before Berlin: two in the afternoon there is seven in the evening here.
        assertEquals(List.of("Mi 19:00 | Zinsentscheid der Fed | erwartet 3,75 %", "Fr | Großer Verfallstag | Optionen und Terminkontrakte laufen aus"), texts(content));
    }

    @Test
    void aHolidayAheadIsNamed() {
        market.now = TodayMarket.berlin("2026-11-21T11:00:00");
        List<String> texts = texts(load());
        assertTrue(texts.get(0).startsWith("Do | New York geschlossen | "), texts.toString());
        assertEquals("Fr | New York bis 19:00 Uhr", texts.get(1));
    }

    @Test
    void theLastDayOfAWarrantIsADateOfItsOwn() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 3, 4), null));
        TodayLine line = load().lines().get(0);
        assertEquals("Demo Call 120", line.text());
        assertEquals("Letzter Tag, danach verfällt der Schein", line.note());
    }

    @Test
    void anEmptyDayIsSaidToBeOneOnlyOnceTheCalendarIsRead() {
        TodayContent content = load();
        assertEquals("Heute steht nichts Wichtiges an.", content.empty());
        assertFalse(content.pending());
        read = false;
        EventsCard card = card();
        assertTrue(card.load(market.moment()).pending());
        // Without a connection the calendar is never read; the page does not wait for it forever.
        market.nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertFalse(card.load(market.moment()).pending());
    }

    @Test
    void daysTheCalendarDoesNotKnowAreReadBeforeEverythingElse() {
        load();
        assertEquals(List.of(), wanted, "what is known needs no hurry");
        read = false;
        EventsCard card = card();
        card.load(market.moment());
        card.load(market.moment());
        assertEquals(List.of("2026-03-04 2026-03-05"), wanted, "today and the next trading day, asked for once");
        wanted.clear();
        market.now = TodayMarket.berlin("2026-03-07T11:00:00");
        load();
        assertEquals(List.of("2026-03-09 2026-03-10"), wanted, "on a Saturday the week that comes");
    }
}
