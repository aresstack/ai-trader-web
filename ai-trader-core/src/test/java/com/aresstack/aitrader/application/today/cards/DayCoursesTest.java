package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.application.today.cards.TodayMarket.berlin;
import static com.aresstack.aitrader.application.today.cards.TodayMarket.candle;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DayCoursesTest {
    private static final Duration STEP = Duration.ofMinutes(15);

    private static final VenueHours XETRA = VenueHours.of(null, new Listing(new ListingId("L"), "I", "ETR", "Xetra", "EUR", BigDecimal.ONE));
    private static final VenueHours CURRENCIES = VenueHours.of(null, new Listing(new ListingId("L"), "I", "FX", "Devisen", "USD", BigDecimal.ONE));

    @Test
    void theLineFillsOnlyThePartOfTheDayThatIsOver() {
        List<Candle> candles = List.of(candle(berlin("2026-03-03T17:15:00"), 99, 100), candle(berlin("2026-03-04T09:00:00"), 100, 101),
                candle(berlin("2026-03-04T09:15:00"), 101, 102));
        Course course = DayCourses.day(candles, STEP, XETRA, new BigDecimal("102.5"), berlin("2026-03-04T13:18:00"), new BigDecimal("100"), berlin("2026-03-04T13:18:00"));
        assertEquals(0.0, course.places().get(0));
        // Xetra trades 516 minutes with the closing auction; 258 of them are over.
        assertEquals(0.5, course.places().get(course.places().size() - 1), 1e-9);
        assertEquals(List.of(100.0, 101.0, 102.0, 102.5), course.values());
        assertEquals(100, course.reference());
    }

    @Test
    void theLastDayStandsInFullUntilTheNextOneHasPrices() {
        List<Candle> candles = new ArrayList<>(List.of(candle(berlin("2026-03-02T17:15:00"), 97, 98), candle(berlin("2026-03-03T09:00:00"), 99, 99),
                candle(berlin("2026-03-03T17:30:00"), 99, 100)));
        Course course = DayCourses.day(candles, STEP, XETRA, new BigDecimal("100"), berlin("2026-03-03T17:35:00"), null, berlin("2026-03-04T08:00:00"));
        assertEquals(1.0, course.places().get(course.places().size() - 1));
        assertEquals(98, course.reference());
        assertEquals((100.0 / 98 - 1) * 100, DayCourses.change(course).orElseThrow(), 1e-9);
        // The first price of the new day has no candle yet: the line of the day before would not fit the change beside it.
        assertNull(DayCourses.day(candles, STEP, XETRA, new BigDecimal("103"), berlin("2026-03-04T09:00:20"), new BigDecimal("100"), berlin("2026-03-04T09:00:30")));
        candles.add(candle(berlin("2026-03-04T09:00:00"), 102, 103));
        course = DayCourses.day(candles, STEP, XETRA, new BigDecimal("104"), berlin("2026-03-04T09:02:00"), new BigDecimal("100"), berlin("2026-03-04T09:02:00"));
        assertEquals(List.of(102.0, 104.0), course.values());
        assertEquals(100, course.reference());
        assertTrue(course.places().get(1) < 0.01);
    }

    @Test
    void theLineTellsOfTheDayOfThePriceBesideIt() {
        // The last trade was yesterday, today there have only been offers, which make candles as well.
        List<Candle> candles = List.of(candle(berlin("2026-03-02T17:15:00"), 97, 98), candle(berlin("2026-03-03T09:00:00"), 99, 99),
                candle(berlin("2026-03-03T17:15:00"), 99, 100), candle(berlin("2026-03-04T09:00:00"), 104, 105));
        Course course = DayCourses.day(candles, STEP, XETRA, new BigDecimal("100"), berlin("2026-03-03T17:20:00"), new BigDecimal("98"), berlin("2026-03-04T09:20:00"));
        assertEquals(List.of(99.0, 99.0, 100.0), course.values());
        assertEquals(98, course.reference());
        // Without the time of the price it is the newest day there is.
        course = DayCourses.day(candles, STEP, XETRA, null, null, null, berlin("2026-03-04T09:20:00"));
        assertEquals(List.of(104.0, 105.0), course.values());
        assertEquals(100, course.reference());
    }

    @Test
    void theDayOfACurrencyBeginsTheEveningBefore() {
        List<Candle> candles = List.of(candle(berlin("2026-03-03T09:00:00"), 1.10, 1.10), candle(berlin("2026-03-03T22:45:00"), 1.10, 1.11),
                candle(berlin("2026-03-03T23:00:00"), 1.12, 1.13), candle(berlin("2026-03-04T10:45:00"), 1.13, 1.14));
        Course course = DayCourses.day(candles, STEP, CURRENCIES, null, null, null, berlin("2026-03-04T11:00:00"));
        assertEquals(1.11, course.reference());
        assertEquals(List.of(1.12, 1.13, 1.14), course.values());
        assertEquals(0.5, course.places().get(2), 1e-9);
    }

    @Test
    void withoutCandlesThereIsNoLine() {
        assertNull(DayCourses.day(List.of(), STEP, XETRA, BigDecimal.TEN, berlin("2026-03-04T10:00:00"), BigDecimal.TEN, berlin("2026-03-04T10:00:00")));
    }

    private static final String ALPHA = "XX000000DE01", BETA = "XX000000DE02";

    private static BigDecimal close(TodayMarket market, DayCourses courses, String isin) {
        TodayInstruments.Found paper = new TodayInstruments.Found(market.instrument(isin), market.listings.get(isin));
        return courses.settled(paper, market.prices.get(paper.listing().id())).previousClose().orElse(null);
    }

    @Test
    void aDayThatIsOverIsMeasuredAgainstTheCloseBeforeItWhateverTheBrokerCallsPrevious() {
        TodayMarket market = new TodayMarket("2026-03-04T17:35:30");
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.closes(ALPHA, LocalDate.of(2026, 3, 4), 98, 100, 106);
        DayCourses courses = market.courses();
        market.price(ALPHA, 106, 100, "2026-03-04T17:35:00");
        assertEquals(new BigDecimal("100.0"), close(market, courses, ALPHA));
        // In the night the broker goes over to the close of the day itself.
        market.now = berlin("2026-03-05T01:00:00");
        market.price(ALPHA, 106, 106, "2026-03-04T17:35:00");
        assertEquals(new BigDecimal("100.0"), close(market, courses, ALPHA));
        // The new day runs, unchanged so far: that is what the broker says and what is shown.
        market.now = berlin("2026-03-05T09:01:00");
        market.price(ALPHA, 106, 106, "2026-03-05T09:00:30");
        assertEquals(new BigDecimal("106.0"), close(market, courses, ALPHA));
    }

    @Test
    void untilTheCloseBeforeIsKnownNothingIsNotCalledAChange() {
        TodayMarket market = new TodayMarket("2026-03-05T01:00:00");
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.price(ALPHA, 106, 106, "2026-03-04T17:35:00");
        assertNull(close(market, market.courses(), ALPHA));
        market.price(ALPHA, 106, 100, "2026-03-04T17:35:00");
        assertEquals(new BigDecimal("100.0"), close(market, market.courses(), ALPHA));
    }

    @Test
    void whatHadNoPriceOnTheNewestDayHasNotMovedOnIt() {
        TodayMarket market = new TodayMarket("2026-03-05T01:00:00");
        market.add(ALPHA, "Demo Alpha AG", "EUR");
        market.add(BETA, "Demo Beta AG", "EUR");
        market.closes(ALPHA, LocalDate.of(2026, 3, 4), 98, 100, 106);
        market.closes(BETA, LocalDate.of(2026, 3, 2), 40, 50);
        market.price(ALPHA, 106, 106, "2026-03-04T17:35:00");
        market.price(BETA, 50, 50, "2026-03-02T12:00:00");
        List<TodayInstruments.Found> papers = List.of(new TodayInstruments.Found(market.instrument(ALPHA), market.listings.get(ALPHA)),
                new TodayInstruments.Found(market.instrument(BETA), market.listings.get(BETA)));
        Map<ListingId, MarketDataSnapshot> settled = market.courses().settled(papers, market.prices);
        assertEquals(new BigDecimal("100.0"), settled.get(papers.get(0).listing().id()).previousClose().orElseThrow());
        assertEquals(new BigDecimal("50.0"), settled.get(papers.get(1).listing().id()).previousClose().orElseThrow());
    }

    @Test
    void theFirstCandleOfANewDayIsAskedForUntilItIsThere() {
        TodayMarket market = new TodayMarket("2026-03-04T08:00:00");
        TodayInstruments.Found paper = new TodayInstruments.Found(new Instrument("I-" + ALPHA, "Demo Alpha AG", "", "EUR"), market.add(ALPHA, "Demo Alpha AG", "EUR"));
        List<Candle> yesterday = List.of(candle(berlin("2026-03-03T09:00:00"), 99, 100));
        market.quarters.put(paper.listing().id(), yesterday);
        DayCourses courses = market.courses();
        market.price(ALPHA, 100, 99, "2026-03-03T17:35:00");
        assertEquals(99, courses.course(paper, market.prices.get(paper.listing().id())).orElseThrow().values().get(0));
        market.now = berlin("2026-03-04T09:00:10");
        market.price(ALPHA, 101, 100, "2026-03-04T09:00:05");
        market.quarters.put(paper.listing().id(), List.of(yesterday.get(0), candle(berlin("2026-03-04T09:00:00"), 101, 101)));
        market.nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        courses.course(paper, market.prices.get(paper.listing().id()));
        assertEquals(List.of(101.0, 101.0), courses.course(paper, market.prices.get(paper.listing().id())).orElseThrow().values());
    }

    @Test
    void aWeekGoesFromTheCloseBeforeItToTheLastPrice() {
        TodayMarket market = new TodayMarket("2026-03-07T11:00:00");
        market.add("XX000000DE01", "Demo Alpha AG", "EUR");
        market.closes("XX000000DE01", LocalDate.of(2026, 3, 6), 95, 100, 101, 103, 102, 104, 106);
        DayCourses.Week week = market.courses().week(market.listings.get("XX000000DE01"), null).orElseThrow();
        assertEquals(6, week.change(), 1e-9);
        assertEquals(LocalDate.of(2026, 2, 27), week.from());
        assertEquals(List.of(0.0, 0.2, 0.4, 0.6, 0.8, 1.0), week.course().places());
        assertTrue(market.courses().week(market.add("XX000000DE02", "Demo Beta AG", "EUR"), null).isEmpty());
    }
}
