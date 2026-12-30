package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.adapter.sec.SecFacts.Fact;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Splits seen from the average numbers of shares that later reports restate; all numbers are invented. */
class ShareSplitsTest {
    private static Fact average(String start, String end, long shares, String filed) {
        return new Fact(LocalDate.parse(start), LocalDate.parse(end), BigDecimal.valueOf(shares), "10-Q", LocalDate.parse(filed), filed, 2025, false);
    }

    private static double since(ShareSplits splits, String filed) {
        return splits.since(LocalDate.parse(filed)).doubleValue();
    }

    @Test void aRestatementByAWholeFactorIsASplit() {
        ShareSplits splits = new ShareSplits();
        assertTrue(splits.read(List.of(average("2024-07-01", "2024-09-30", 100_000_000, "2024-11-01"), average("2024-07-01", "2024-09-30", 1_001_000_000, "2025-11-01"))));
        assertEquals(10, since(splits, "2024-11-01"));
        assertEquals(1, since(splits, "2025-11-01"));
    }

    @Test void twoSplitsWithinAYearAreToldApart() {
        // Two for one before December and once more before the next September.
        ShareSplits splits = new ShareSplits();
        assertTrue(splits.read(List.of(
                average("2024-05-01", "2024-07-31", 240_000_000, "2024-09-10"), average("2024-05-01", "2024-07-31", 960_000_000, "2025-09-10"),
                average("2024-08-01", "2024-10-31", 481_000_000, "2024-12-05"), average("2024-08-01", "2024-10-31", 962_000_000, "2025-12-05"),
                average("2023-08-01", "2023-10-31", 239_000_000, "2023-12-05"), average("2023-08-01", "2023-10-31", 478_000_000, "2024-12-05"))));
        assertEquals(4, since(splits, "2024-09-10"));
        assertEquals(2, since(splits, "2024-12-05"));
        assertEquals(1, since(splits, "2025-09-10"));
    }

    @Test void anOrdinaryCorrectionIsNone() {
        ShareSplits splits = new ShareSplits();
        assertFalse(splits.read(List.of(average("2024-07-01", "2024-09-30", 100_000_000, "2024-11-01"), average("2024-07-01", "2024-09-30", 101_000_000, "2025-11-01"),
                average("2024-04-01", "2024-06-30", 100_000_000, "2024-08-01"), average("2024-04-01", "2024-06-30", 117_000_000, "2025-08-01"))));
        assertEquals(1, since(splits, "2024-08-01"));
    }

    @Test void sharesPutTogetherCountTheOtherWayRound() {
        ShareSplits splits = new ShareSplits();
        assertTrue(splits.read(List.of(average("2024-07-01", "2024-09-30", 800_000_000, "2024-11-01"), average("2024-07-01", "2024-09-30", 100_000_000, "2025-11-01"))));
        assertEquals(0.125, since(splits, "2024-11-01"));
    }
}
