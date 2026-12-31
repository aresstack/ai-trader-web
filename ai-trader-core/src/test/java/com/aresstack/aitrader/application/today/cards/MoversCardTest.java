package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayStore;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.events.EventDetails;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoversCardTest {
    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02", GAMMA = "XX000000DE03", CALL = "XX000000DE04", SHARE = "XX000000US01";
    private final TodayMarket market = new TodayMarket("2026-03-04T13:30:00");
    private Map<String, Underlyings.Behind> behind = Map.of();
    private DepotSource depot = DepotSource.none();
    private List<Watchlist> lists;
    private final EventCalendar calendar = new EventCalendar(Clock.fixed(market.now, ZoneOffset.UTC));

    MoversCardTest() {
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
        market.add(GAMMA, "Demo Gamma AG", "EUR");
        market.add(CALL, "Demo Call 120", "EUR");
        market.add(SHARE, "Demo Chip Corp.", "USD");
        market.price(ALPHA, 106, 100, "2026-03-04T13:29:00");
        market.price(BETA, 46, 50, "2026-03-04T13:29:00");
        market.price(GAMMA, 20.01, 20, "2026-03-04T13:29:00");
        lists = List.of(market.watchlist("Meine", ALPHA, BETA, GAMMA));
    }

    private MoversCard card() {
        OwnValues values = new OwnValues(() -> lists, depot, DepotSource.none(), market.instruments(), (Instrument security) -> Optional.ofNullable(behind.get(security.isin())));
        return new MoversCard(values, market.quotes(), market.courses(), market.closes(), market.headlines(), calendar);
    }

    private static EventSource source(Instant at) {
        return new EventSource("Demo", "", at);
    }

    @Test
    void theLargestMovesComeFirstAndWhatStandsStillIsLeftOut() {
        TodayContent content = card().load(market.moment());
        assertEquals(List.of("Demo Beta AG", "Demo Alpha AG"), content.lines().stream().map(TodayLine::text).toList());
        assertEquals("Meine Werte in Bewegung", content.title());
        TodayLine first = content.lines().get(0);
        assertEquals("−8,00 %", first.change());
        assertEquals("46,00 €", first.value());
        assertEquals("", first.note());
        assertEquals(PanelKind.CHART, first.target().window());
        assertFalse(content.pending());
    }

    @Test
    void theReasonStandsBehindTheNameWhenThereIsOne() {
        calendar.record(List.of(MarketEvent.earnings(EventSubject.company("", BETA, "Demo Beta AG"), EventTiming.on(LocalDate.of(2026, 3, 4), MarketPhase.BEFORE_OPEN, MarketSession.BERLIN),
                EventStatus.CONFIRMED, source(market.now)).withDetails(new EventDetails.Earnings(new BigDecimal("1.20"), new BigDecimal("0.90"), null, null, "EUR"))));
        market.news.add(new NewsHeadline("7", TodayMarket.berlin("2026-03-04T09:10:00"), "dpa-AFX: Demo Alpha hebt Prognose für das Jahr deutlich an", "dpa-AFX", List.of("I-" + ALPHA)));
        TodayContent content = card().load(market.moment());
        assertTrue(content.lines().get(0).note().startsWith("Neue Quartalszahlen, schlechter als erwartet"), content.lines().get(0).note());
        assertEquals("Demo Alpha hebt Prognose für das Jahr deutlich an", content.lines().get(1).note());
        assertTrue(content.lines().get(1).detail().contains("9:10 Uhr"), content.lines().get(1).detail());
    }

    @Test
    void aWarrantMovesBecauseOfTheShareBehindIt() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        market.price(CALL, 1.5, 1.25, "2026-03-04T13:29:00");
        market.price(SHARE, 121, 118, "2026-03-04T13:29:00");
        depot = () -> Optional.of(new DepotSource.Depot("", "EUR", null, List.of(TodayMarket.position(CALL, 100, 1)), List.of(), List.of(), null));
        market.news.add(new NewsHeadline("9", TodayMarket.berlin("2026-03-04T08:00:00"), "Demo Chip hebt Prognose für das Jahr an", "dpa-AFX", List.of("I-" + SHARE)));
        TodayLine line = card().load(market.moment()).lines().get(0);
        assertEquals("Demo Call 120", line.text());
        assertEquals("+20,00 %", line.change());
        assertEquals("Demo Chip Corp. +2,54 %: Demo Chip hebt Prognose für das Jahr an", line.note());
        assertTrue(line.detail().contains("Der Schein folgt dem Kurs von Demo Chip Corp."), line.detail());
        // What the share did the day before is not what it does today.
        market.price(SHARE, 121, 118, "2026-03-03T21:59:00");
        assertEquals("Demo Chip Corp.: Demo Chip hebt Prognose für das Jahr an", card().load(market.moment()).lines().get(0).note());
    }

    @Test
    void untilTodayBringsAPriceYesterdayIsCalledYesterday() {
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        TodayContent content = card().load(market.moment());
        assertEquals("Meine Werte gestern", content.title());
        assertEquals(2, content.lines().size());
        market.price(GAMMA, 21, 20.01, "2026-03-05T08:01:00");
        content = card().load(market.moment());
        assertEquals("Meine Werte in Bewegung", content.title());
        assertEquals(List.of("Demo Gamma AG"), content.lines().stream().map(TodayLine::text).toList());
    }

    @Test
    void whatYesterdayBroughtStaysWhenTheBrokerAlreadyMeasuresTheNextDay() {
        market.now = TodayMarket.berlin("2026-03-05T07:30:00");
        for (String isin : List.of(ALPHA, BETA, GAMMA)) {
            double last = market.prices.get(market.listings.get(isin).id()).last().orElseThrow().price().doubleValue();
            double before = market.prices.get(market.listings.get(isin).id()).previousClose().orElseThrow().doubleValue();
            market.closes(isin, LocalDate.of(2026, 3, 4), before, last);
            market.price(isin, last, last, "2026-03-04T17:35:00");
        }
        TodayContent content = card().load(market.moment());
        assertEquals("Meine Werte gestern", content.title());
        assertEquals(List.of("Demo Beta AG −8,00 %", "Demo Alpha AG +6,00 %"), content.lines().stream().map(line -> line.text() + " " + line.change()).toList());
    }

    @Test
    void withoutOwnValuesTheIndexListStandsIn() {
        lists = List.of(new Watchlist("dax", "DAX", market.watchlist("x", ALPHA, BETA).entries(), new IndexWatchlistLink("DE0008469008", "DAX", market.now, market.now)));
        TodayContent content = card().load(market.moment());
        assertEquals("Werte im DAX in Bewegung", content.title());
        assertEquals(2, content.lines().size());
        lists = List.of();
        assertFalse(card().load(market.moment()).visible());
    }

    @Test
    void atTheWeekendTheWholeWeekCounts() {
        market.now = TodayMarket.berlin("2026-03-07T11:00:00");
        market.closes(ALPHA, LocalDate.of(2026, 3, 6), 98, 100, 101, 102, 103, 104, 110);
        TodayContent content = card().load(market.moment());
        assertEquals("Meine Werte in dieser Woche", content.title());
        assertEquals("+10,00 %", content.lines().get(0).change());
        assertEquals(6, content.lines().get(0).course().values().size());
    }

    @Test
    void theCourseOfTheDayStandsBesideWhatIsShown() {
        market.quarters.put(market.listings.get(ALPHA).id(), List.of(TodayMarket.candle(TodayMarket.berlin("2026-03-03T17:15:00"), 101, 100),
                TodayMarket.candle(TodayMarket.berlin("2026-03-04T09:00:00"), 101, 103), TodayMarket.candle(TodayMarket.berlin("2026-03-04T13:00:00"), 103, 105)));
        List<TodayLine> lines = card().load(market.moment()).lines();
        assertEquals(List.of("Demo Beta AG", "Demo Alpha AG"), lines.stream().map(TodayLine::text).toList());
        assertNull(lines.get(0).course());
        TodayLine.Course course = lines.get(1).course();
        assertEquals(List.of(101.0, 103.0, 105.0, 106.0), course.values());
        assertEquals(100.0, course.reference());
    }

    @Test
    void aQuietDayIsSaidToBeOne() {
        lists = List.of(market.watchlist("Meine", GAMMA));
        assertEquals("Bisher kaum Bewegung.", card().load(market.moment()).empty());
    }

    @Test
    void withoutALoginTheKeptClosesTellWhatMovedAndTheShareStandsForItsWarrant() {
        behind = Map.of(CALL, new Underlyings.Behind(market.instrument(SHARE), market.listings.get(SHARE), LocalDate.of(2026, 9, 18), null));
        lists = List.of(market.watchlist("Meine", ALPHA, BETA, GAMMA, CALL));
        market.keep(HomeMarket.GERMANY, ALPHA, LocalDate.of(2026, 3, 3), "2026-03-03T18:20:00", 100, 102);
        market.keep(HomeMarket.GERMANY, GAMMA, LocalDate.of(2026, 3, 2), "2026-03-02T18:20:00", 20, 30);
        market.keep(HomeMarket.US, SHARE, LocalDate.of(2026, 3, 3), "2026-03-03T22:20:00", 50, 47);
        market.news.add(new NewsHeadline("N1", TodayMarket.berlin("2026-03-03T14:00:00"), "Demo Alpha hebt Prognose für das Gesamtjahr an", "dpa-AFX", List.of("I-" + ALPHA)));
        market.now = TodayMarket.berlin("2026-03-04T08:00:00");
        TodayStore.Stored kept = card().offline(market.moment()).orElseThrow();
        assertEquals("Meine Werte gestern", kept.content().title());
        assertEquals(List.of("Demo Chip Corp. 47,00 $ −6,00 %", "Demo Alpha AG 102,00 € +2,00 %"),
                kept.content().lines().stream().map(line -> line.text() + " " + line.value() + " " + line.change()).toList(), "what moved the day before does not mix with it");
        assertEquals("Demo Alpha hebt Prognose für das Gesamtjahr an", kept.content().lines().get(1).note());
        assertEquals(TodayMarket.berlin("2026-03-03T22:00:00"), kept.at());
        assertTrue(market.streams.isEmpty(), "nothing is asked of the broker");
    }

    @Test
    void withoutALoginAndWithoutKeptClosesTheCardHasNothingToSay() {
        assertEquals(Optional.empty(), card().offline(market.moment()));
    }
}
