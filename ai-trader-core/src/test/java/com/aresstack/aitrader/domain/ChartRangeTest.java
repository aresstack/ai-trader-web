package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ChartRangeTest {
    @Test void onlyAllowsConfiguredPeriodsForEachTimeRange() {
        assertTrue(ChartRange.THREE_DAYS.periods().contains(AggregationPeriod.FIVE_MINUTES));
        assertFalse(ChartRange.SEVEN_DAYS.periods().contains(AggregationPeriod.FIVE_MINUTES));
        assertThrows(IllegalArgumentException.class,
                () -> ChartRange.SEVEN_DAYS.request(LocalDate.of(2026, 12, 16), AggregationPeriod.FIVE_MINUTES));
    }

    @Test void subtractsCalendarUnitsWithoutFixedMonthLengths() {
        assertEquals(LocalDate.of(2023, 2, 28),
                ChartRange.ONE_YEAR.request(LocalDate.of(2024, 2, 29), AggregationPeriod.ONE_DAY).startDate());
        assertEquals(LocalDate.of(2026, 2, 28),
                ChartRange.THREE_MONTHS.request(LocalDate.of(2026, 5, 31), AggregationPeriod.ONE_DAY).startDate());
    }

    @org.junit.jupiter.api.Test void secondCandlesStartCloseToNowAndDaysAtTheBeginningOfTheirDay() {
        java.time.ZoneId berlin = java.time.ZoneId.of("Europe/Berlin");
        java.time.Instant now = java.time.Instant.parse("2026-12-28T10:41:47.638Z");
        HistoryRequest seconds = ChartRange.TODAY.request(now, berlin, AggregationPeriod.ONE_SECOND);
        org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2026-12-28T10:11:47Z"), seconds.start(),
                "the provider delivers only the oldest 4000 second candles of a range");
        org.junit.jupiter.api.Assertions.assertTrue(ChartRange.SECONDS_WINDOW.plus(ChartRange.SECONDS_RENEWAL).getSeconds() < 4000);
        HistoryRequest minutes = ChartRange.TODAY.request(now, berlin, AggregationPeriod.ONE_MINUTE);
        org.junit.jupiter.api.Assertions.assertNull(minutes.start());
        org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2026-12-27T23:00:00Z"), minutes.startInstant(berlin));
        HistoryRequest threeDays = ChartRange.THREE_DAYS.request(now, berlin, AggregationPeriod.FIVE_MINUTES);
        org.junit.jupiter.api.Assertions.assertNull(threeDays.start());
        org.junit.jupiter.api.Assertions.assertEquals(java.time.LocalDate.of(2026, 12, 25), threeDays.startDate());
    }

    /** What the provider served in the trading hours of 2026-12-28; a finer period came back coarser. */
    @org.junit.jupiter.api.Test void everyRangeOffersOnlyPeriodsTheProviderServesForIt() {
        assertEquals(java.util.List.of(AggregationPeriod.ONE_SECOND, AggregationPeriod.ONE_MINUTE, AggregationPeriod.FIVE_MINUTES,
                AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR), ChartRange.TODAY.periods());
        assertEquals(AggregationPeriod.FIVE_MINUTES, ChartRange.THREE_DAYS.periods().get(0));
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, ChartRange.FIVE_DAYS.periods().get(0), "five minutes over five days came as quarter hours");
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, ChartRange.SEVEN_DAYS.periods().get(0));
        assertEquals(AggregationPeriod.ONE_HOUR, ChartRange.TEN_DAYS.periods().get(0), "quarter hours over ten days came as hours");
        assertEquals(AggregationPeriod.ONE_HOUR, ChartRange.FOURTEEN_DAYS.periods().get(0));
        assertEquals(java.util.List.of(AggregationPeriod.ONE_DAY), ChartRange.THIRTY_DAYS.periods());
        assertEquals(ChartRange.TODAY, ChartRange.DEFAULT);
        assertTrue(ChartRange.DEFAULT.periods().contains(ChartRange.DEFAULT_PERIOD));
    }
}
