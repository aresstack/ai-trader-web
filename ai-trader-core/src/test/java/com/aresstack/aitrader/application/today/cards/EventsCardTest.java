package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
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
    private Set<String> held = Set.of();

    EventsCardTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(CALL, "Demo Call 120", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
    }

    private TodayContent load() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(market.now, ZoneOffset.UTC));
        calendar.record(events);
        OwnValues values = new OwnValues(() -> List.of(market.watchlist("Meine", ALPHA, CALL)), DepotSource.none(), market.instruments(),
                (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
        return new EventsCard(calendar, values, () -> held, () -> market.now, TodayMarket.AT_ONCE, market.nanos::get).load(market.moment());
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
        figure("Inflation Rate MoM", "USA", "2026-03-04", LocalTime.of(8, 30), percent("0.3"), null, null);
        figure("4-Week Bill Auction", "USA", "2026-03-04", LocalTime.of(11, 30), percent("3.6"), null, null);
        TodayContent content = load();
        assertEquals(List.of("14:30 | Inflation in den USA | erwartet 2,6 %, zuletzt 2,7 %", "ab 22:00 | Demo Software Inc. | Quartalszahlen, erwartet 2,67 $ je Aktie"), texts(content));
        assertTrue(content.lines().get(0).detail().contains("Zur selben Zeit: Kerninflation."), content.lines().get(0).detail());
        assertEquals("", content.title());
        assertEquals(PanelKind.EVENT_CALENDAR, content.lines().get(0).target().window());
        assertFalse(content.lines().get(0).target().reference().isEmpty());
    }

    @Test
    void whatConcernsTheUserCountsMostAlsoThroughAWarrant() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        earnings("DEMOC", SHARE, "Demo Chip Corporation Holdings", "2026-03-04", MarketPhase.BEFORE_OPEN, 12, expected("1.10"));
        events.add(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.company("", ALPHA, "Demo Alpha AG"), EventTiming.on(LocalDate.of(2026, 3, 4), MarketPhase.UNKNOWN, MarketSession.BERLIN),
                EventStatus.CONFIRMED, source()).withDetails(new EventDetails.Dividend(new BigDecimal("1.2"), "EUR")));
        TodayContent content = load();
        assertEquals(List.of("vor 15:30 | Demo Chip Corp. | Quartalszahlen, erwartet 1,10 $ je Aktie", "Demo Alpha AG | Erster Tag ohne die Dividende von 1,20 € je Aktie"), texts(content));
        assertTrue(content.lines().stream().allMatch(TodayLine::own));
        assertEquals(SHARE, content.lines().get(0).target().instrument().isin());
    }

    @Test
    void aTickerTheCalendarResolvedForAPositionCountsAsOwn() {
        held = Set.of("DEMOC");
        earnings("DEMOC", "", "Demo Chip Corporation", "2026-03-04", MarketPhase.UNKNOWN, 2, expected("1.10"));
        TodayLine line = load().lines().get(0);
        assertTrue(line.own());
        assertEquals("Demo Chip Corporation", line.text());
        assertEquals("", line.lead());
        assertTrue(line.detail().contains("Uhrzeit nicht bekannt"), line.detail());
    }

    @Test
    void whatIsPublishedShowsItsResultAndStepsBack() {
        market.now = TodayMarket.berlin("2026-03-04T16:30:00");
        figure("ISM Services PMI", "USA", "2026-03-04", LocalTime.of(10, 0), new Reading(new BigDecimal("52.1"), "", "Feb"), new Reading(new BigDecimal("52.0"), "", "Feb"), new Reading(new BigDecimal("53.4"), "", "Feb"));
        earnings("DEMOA", "", "Demo Software Inc.", "2026-03-04", MarketPhase.BEFORE_OPEN, 1400,
                new EventDetails.Earnings(new BigDecimal("2.67"), new BigDecimal("2.71"), null, null, "USD"));
        assertEquals(List.of("vor 15:30 | Demo Software Inc. | Quartalszahlen besser als erwartet: 2,71 $ statt 2,67 $ je Aktie | vorbei",
                "16:00 | Dienstleister-Umfrage (ISM) in den USA | 53,4 statt erwarteter 52,0 | vorbei"), texts(load()));
    }

    @Test
    void inTheEveningTomorrowJoinsIn() {
        market.now = TodayMarket.berlin("2026-03-04T19:00:00");
        figure("Non Farm Payrolls", "USA", "2026-03-06", LocalTime.of(8, 30), null, new Reading(new BigDecimal("60"), "K", "Feb"), null);
        figure("Initial Jobless Claims", "USA", "2026-03-05", LocalTime.of(8, 30), new Reading(new BigDecimal("215"), "K", ""), null, null);
        TodayContent content = load();
        assertEquals("Heute und morgen", content.title());
        assertEquals(List.of("Do 14:30 | Anträge auf Arbeitslosenhilfe in den USA | zuletzt 215 Tsd."), texts(content));
        market.now = TodayMarket.berlin("2026-03-06T19:00:00");
        assertEquals("Heute und Montag", load().title());
    }

    @Test
    void atTheWeekendTheNextWeekIsShownDayByDay() {
        market.now = TodayMarket.berlin("2026-03-14T11:00:00");
        figure("Fed Interest Rate Decision", "USA", "2026-03-18", LocalTime.of(14, 0), percent("3.75"), percent("3.75"), null);
        figure("Fed Press Conference", "USA", "2026-03-18", LocalTime.of(14, 30), null, null, null);
        figure("ZEW-Konjunkturerwartungen", "DE", "2026-03-17", null, null, null, null);
        TodayContent content = load();
        assertEquals("Nächste Woche", content.title());
        // New York changed its clocks a week before Berlin: two in the afternoon there is seven in the evening here.
        assertEquals(List.of("Di | ZEW-Umfrage", "Mi 19:00 | Zinsentscheid der US-Notenbank | erwartet 3,75 %, zuletzt 3,75 %", "Mi 19:30 | Pressekonferenz der US-Notenbank",
                "Fr | Großer Verfallstag | Optionen und Terminkontrakte laufen aus"), texts(content));
    }

    @Test
    void aHolidayAheadIsNamed() {
        market.now = TodayMarket.berlin("2026-11-21T11:00:00");
        List<String> texts = texts(load());
        assertTrue(texts.get(0).startsWith("Do | New York geschlossen | "), texts.toString());
        assertEquals("Fr | New York schließt um 19:00 Uhr", texts.get(1));
    }

    @Test
    void theLastDayOfAWarrantIsADateOfItsOwn() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 3, 4), null));
        TodayLine line = load().lines().get(0);
        assertEquals("Demo Call 120", line.text());
        assertEquals("Letzter Tag, danach verfällt der Schein", line.note());
    }

    @Test
    void anEmptyDayIsSaidToBeOne() {
        TodayContent content = load();
        assertEquals("Heute steht nichts Wichtiges an.", content.empty());
        assertFalse(content.pending());
    }

    @Test
    void anAmericanEveningBelongsToTheNextGermanDay() {
        figure("Fed Chair Speech", "USA", "2026-03-03", LocalTime.of(19, 0), null, null, null);
        assertEquals(List.of("1:00 | Rede an der Spitze der US-Notenbank | vorbei"), texts(load()));
    }
}
