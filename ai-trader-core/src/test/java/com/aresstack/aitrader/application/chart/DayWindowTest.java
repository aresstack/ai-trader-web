package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DayWindowTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final VenueHours NYSE = VenueHours.of(VenueHoursTest.share("US0000000001"), VenueHoursTest.listing("NYS", "NYSE"));
    private static final VenueHours XETRA = VenueHours.of(VenueHoursTest.share("DE0000000001"), VenueHoursTest.listing("XTR", "Xetra"));

    private static List<Candle> minutes(String start, int count) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            candles.add(new Candle(Instant.parse(start).plusSeconds(60L * i), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1L));
        }
        return candles;
    }

    @Test void atNightTheLastTradingDayIsAskedFor() {
        Instant night = Instant.parse("2026-12-30T03:00:00Z");
        DayWindow window = DayWindow.of(NYSE, night, AggregationPeriod.ONE_MINUTE);
        assertEquals(LocalDate.of(2026, 12, 29), window.day());
        assertEquals(Instant.parse("2026-12-29T05:00:00Z"), window.request().startInstant(BERLIN), "midnight in New York");
        assertTrue(window.finished(minutes("2026-12-29T14:30:00Z", 390)));
        assertTrue(window.widened(minutes("2026-12-29T14:30:00Z", 390)).isEmpty());
    }

    @Test void whileTheVenueTradesItIsTheRunningDay() {
        Instant noon = Instant.parse("2026-12-29T11:00:00Z");
        DayWindow window = DayWindow.of(XETRA, noon, AggregationPeriod.ONE_MINUTE);
        HistoryRequest request = window.request();
        assertEquals(Instant.parse("2026-12-28T23:00:00Z"), request.startInstant(BERLIN), "midnight in Berlin");
        assertFalse(window.finished(minutes("2026-12-29T08:00:00Z", 180)));
    }

    @Test void theFirstMinutesOfADayComeWithTheDayBefore() {
        Instant early = Instant.parse("2026-12-29T08:03:00Z");
        DayWindow window = DayWindow.of(XETRA, early, AggregationPeriod.ONE_MINUTE);
        DayWindow wider = window.widened(minutes("2026-12-29T08:00:00Z", 3)).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 28), wider.day());
        assertEquals(Instant.parse("2026-12-27T23:00:00Z"), wider.request().startInstant(BERLIN));
        List<Candle> both = new ArrayList<>(minutes("2026-12-28T08:00:00Z", 510));
        both.addAll(minutes("2026-12-29T08:00:00Z", 3));
        assertTrue(wider.widened(both).isEmpty());
        assertEquals(both, wider.cut(both));
        assertTrue(window.widened(minutes("2026-12-29T08:00:00Z", 15)).isEmpty(), "a quarter of an hour can be read");
    }

    @Test void aDayWithoutPricesLeadsBackToTheLastOneThatHasSome() {
        Instant monday = Instant.parse("2026-12-14T09:00:00Z");
        VenueHours unknown = VenueHours.unknown(BERLIN);
        DayWindow window = DayWindow.of(unknown, monday, AggregationPeriod.ONE_MINUTE);
        DayWindow sunday = window.widened(List.of()).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 13), sunday.day());
        DayWindow widest = sunday.widened(List.of()).orElseThrow();
        assertEquals(DayWindow.Reach.WIDEST, widest.reach());
        assertTrue(java.time.Duration.between(widest.start(), monday).compareTo(java.time.Duration.ofDays(5)) < 0, "longer comes back in quarter hours");
        List<Candle> candles = new ArrayList<>(minutes("2026-12-10T09:00:00Z", 60));
        candles.addAll(minutes("2026-12-11T09:00:00Z", 60));
        assertEquals(minutes("2026-12-11T09:00:00Z", 60), widest.cut(candles), "only the latest day with prices");
        assertTrue(widest.finished(candles), "a venue without known hours that has been silent for days is closed");
        candles.addAll(minutes("2026-12-14T08:58:00Z", 2));
        assertEquals(62, widest.cut(candles).size(), "two candles alone are too thin, so the day before stays");
        assertFalse(widest.finished(candles));
        assertTrue(widest.widened(minutes("2026-12-14T08:58:00Z", 2)).isEmpty(), "two fine candles are what there is");
        DayWindow beyond = widest.widened(List.of()).orElseThrow();
        assertEquals(monday.minus(java.time.Duration.ofDays(14)), beyond.start(), "no price for days: coarser candles of the last trades");
        assertTrue(beyond.widened(List.of()).isEmpty());
        List<Candle> coarse = new ArrayList<>(minutes("2026-12-02T09:00:00Z", 5));
        coarse.addAll(minutes("2026-12-04T09:00:00Z", 3));
        coarse.addAll(minutes("2026-12-07T09:00:00Z", 6));
        assertEquals(9, beyond.cut(coarse).size(), "the latest days with prices until there are enough candles");
    }

    @Test void afterALongWeekendTheStartStaysWithinWhatTheProviderServes() {
        // Xetra is closed from Thursday the 24th to Sunday the 27th.
        Instant monday = Instant.parse("2026-12-28T07:59:00Z");
        DayWindow minute = DayWindow.of(XETRA, monday, AggregationPeriod.ONE_MINUTE);
        assertEquals(LocalDate.of(2026, 12, 23), minute.day());
        assertEquals(monday.minus(DayWindow.served(AggregationPeriod.ONE_MINUTE)), minute.start());
        DayWindow five = DayWindow.of(XETRA, monday, AggregationPeriod.FIVE_MINUTES);
        assertEquals(Instant.parse("2026-12-22T23:00:00Z"), five.start(), "coarser candles are better than an empty chart");
    }

    @Test void secondsBeginCloseToTheEndOfTheDay() {
        Instant night = Instant.parse("2026-12-30T03:00:00Z");
        assertEquals(Instant.parse("2026-12-29T20:30:00Z"), DayWindow.of(NYSE, night, AggregationPeriod.ONE_SECOND).start());
        Instant noon = Instant.parse("2026-12-29T11:00:00Z");
        assertEquals(Instant.parse("2026-12-29T10:30:00Z"), DayWindow.of(XETRA, noon, AggregationPeriod.ONE_SECOND).start());
        assertTrue(DayWindow.of(XETRA, noon, AggregationPeriod.ONE_SECOND).widened(List.of()).isEmpty());
    }

    @Test void aChartLeftOpenAsksAnewOnlyWhenItHoldsMoreThanTwoDays() {
        DayWindow monday = DayWindow.of(XETRA, Instant.parse("2026-12-14T11:00:00Z"), AggregationPeriod.ONE_MINUTE);
        assertFalse(monday.outgrown(Instant.parse("2026-12-14T16:00:00Z")));
        assertFalse(monday.outgrown(Instant.parse("2026-12-15T11:00:00Z")), "yesterday may stay");
        assertFalse(monday.outgrown(Instant.parse("2026-12-16T07:00:00Z")));
        assertTrue(monday.outgrown(Instant.parse("2026-12-16T08:00:00Z")));
    }
}
