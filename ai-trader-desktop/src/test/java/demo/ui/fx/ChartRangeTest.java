package demo.ui.fx;

import com.aresstack.aitrader.domain.AggregationPeriod;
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
}
