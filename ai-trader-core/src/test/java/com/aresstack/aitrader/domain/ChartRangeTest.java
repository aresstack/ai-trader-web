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

    @org.junit.jupiter.api.Test void secondCandlesStartCloseToNowAndLongIntradayRangesExactlySoManyDaysAgo() {
        java.time.ZoneId berlin = java.time.ZoneId.of("Europe/Berlin");
        java.time.Instant now = java.time.Instant.parse("2026-12-28T10:41:47.638Z");
        HistoryRequest seconds = ChartRange.TODAY.request(now, berlin, AggregationPeriod.ONE_SECOND);
        org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2026-12-28T10:11:47Z"), seconds.start(),
                "the provider delivers only the oldest 4000 second candles of a range");
        org.junit.jupiter.api.Assertions.assertTrue(ChartRange.SECONDS_WINDOW.plus(ChartRange.SECONDS_RENEWAL).getSeconds() < 4000);
        HistoryRequest minutes = ChartRange.TODAY.request(now, berlin, AggregationPeriod.ONE_MINUTE);
        org.junit.jupiter.api.Assertions.assertNull(minutes.start());
        org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2026-12-27T23:00:00Z"), minutes.startInstant(berlin));
        HistoryRequest fiveDays = ChartRange.FIVE_DAYS.request(now, berlin, AggregationPeriod.FIVE_MINUTES);
        org.junit.jupiter.api.Assertions.assertEquals(java.time.Instant.parse("2026-12-23T10:51:47Z"), fiveDays.start(),
                "not the start of that day, which would exceed five days and bring quarter-hour candles");
        HistoryRequest daily = ChartRange.FIVE_DAYS.request(now, berlin, AggregationPeriod.ONE_DAY);
        org.junit.jupiter.api.Assertions.assertNull(daily.start());
        org.junit.jupiter.api.Assertions.assertEquals(java.time.LocalDate.of(2026, 12, 23), daily.startDate());
    }
}
