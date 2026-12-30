package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.VenueHours;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartRangeTest {
    private static LocalDate start(ChartRange range, String noon) {
        return ChartSpan.of(range, range.periods().getLast(), VenueHours.unknown(ZoneId.systemDefault()), Instant.parse(noon)).request().startDate();
    }

    @Test void onlyAllowsConfiguredPeriodsForEachTimeRange() {
        assertTrue(ChartRange.THREE_DAYS.periods().contains(AggregationPeriod.FIVE_MINUTES));
        assertFalse(ChartRange.SEVEN_DAYS.periods().contains(AggregationPeriod.FIVE_MINUTES));
        assertThrows(IllegalArgumentException.class, () -> ChartSpan.of(ChartRange.SEVEN_DAYS, AggregationPeriod.FIVE_MINUTES,
                VenueHours.unknown(ZoneId.systemDefault()), Instant.parse("2026-12-16T12:00:00Z")));
    }

    @Test void subtractsCalendarUnitsWithoutFixedMonthLengths() {
        assertEquals(LocalDate.of(2023, 2, 28), start(ChartRange.ONE_YEAR, "2024-02-29T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 2, 28), start(ChartRange.THREE_MONTHS, "2026-05-29T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 2, 28), start(ChartRange.THIRTY_DAYS, "2026-03-31T12:00:00Z"));
    }

    @Test void daysAreTradingDaysAndMonthsAreMonths() {
        assertEquals(List.of(1, 3, 5, 7, 10, 14, 0), List.of(ChartRange.TODAY, ChartRange.THREE_DAYS, ChartRange.FIVE_DAYS, ChartRange.SEVEN_DAYS,
                ChartRange.TEN_DAYS, ChartRange.FOURTEEN_DAYS, ChartRange.THIRTY_DAYS).stream().map(ChartRange::tradingDays).toList());
        assertEquals("1 Monat", ChartRange.THIRTY_DAYS.toString());
        assertEquals(Period.ofMonths(1), ChartRange.THIRTY_DAYS.span());
        assertEquals(LocalDate.of(2026, 12, 7), start(ChartRange.FIVE_DAYS, "2026-12-13T12:00:00Z"), "on a Sunday Friday back to Monday");
        for (ChartRange range : ChartRange.values()) assertTrue(range.tradingDays() == 0 ^ range.span().isZero(), range.name());
    }

    /** What the provider served in the trading hours of 2026-12-28; a finer period came back coarser. */
    @Test void everyRangeOffersOnlyPeriodsTheProviderServesForIt() {
        assertEquals(List.of(AggregationPeriod.ONE_SECOND, AggregationPeriod.ONE_MINUTE, AggregationPeriod.FIVE_MINUTES,
                AggregationPeriod.FIFTEEN_MINUTES, AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR), ChartRange.TODAY.periods());
        assertEquals(AggregationPeriod.FIVE_MINUTES, ChartRange.THREE_DAYS.periods().get(0));
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, ChartRange.FIVE_DAYS.periods().get(0), "five minutes over five days came as quarter hours");
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, ChartRange.SEVEN_DAYS.periods().get(0));
        assertEquals(AggregationPeriod.ONE_HOUR, ChartRange.TEN_DAYS.periods().get(0), "quarter hours over ten days came as hours");
        assertEquals(AggregationPeriod.ONE_HOUR, ChartRange.FOURTEEN_DAYS.periods().get(0));
        assertEquals(List.of(AggregationPeriod.ONE_DAY), ChartRange.THIRTY_DAYS.periods());
        assertEquals(ChartRange.TODAY, ChartRange.DEFAULT);
        assertTrue(ChartRange.DEFAULT.periods().contains(ChartRange.DEFAULT_PERIOD));
    }
}
