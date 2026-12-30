package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.company.QuarterResults.Expected;
import com.aresstack.aitrader.application.company.QuarterResults.Reported;
import com.aresstack.aitrader.application.events.PastFigures.Quarter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class QuarterResultsTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T08:00:00Z"), ZoneOffset.UTC);
    /** A company whose fiscal year ends in September: its first quarter of 2026 ended in December 2025. */
    private static final List<Reported> OWN = List.of(
            reported(2026, 4, "2026-09-26", "1.60"), reported(2026, 3, "2026-06-27", "1.40"), reported(2026, 2, "2026-03-28", "1.50"),
            reported(2026, 1, "2025-12-27", "2.10"), reported(2025, 4, "2025-09-27", "0.90"), reported(2025, 3, "2025-06-28", "0.80"),
            reported(2025, 2, "2025-03-29", "0.85"), reported(2025, 1, "2024-12-28", "1.20"));

    private static Reported reported(int year, int quarter, String end, String earnings) {
        return new Reported(year, quarter, LocalDate.parse(end), new BigDecimal(earnings), new BigDecimal("1000000000"), "USD");
    }

    private static Expected expected(int year, int quarter, String estimate, String actual) {
        return new Expected(year, quarter, new BigDecimal(estimate), new BigDecimal(actual));
    }

    @Test void anExpectationStandsNextToTheQuarterItWasMadeFor() {
        List<Quarter> quarters = QuarterResults.joined(OWN, List.of(expected(2026, 4, "1.55", "1.64"), expected(2026, 3, "1.42", "1.40"),
                expected(2026, 2, "1.45", "1.52"), expected(2026, 1, "2.00", "2.10")));
        assertEquals(8, quarters.size());
        Quarter newest = quarters.getFirst();
        assertEquals(LocalDate.parse("2026-09-26"), newest.periodEnd(), "the day the company names, not the end of a calendar quarter");
        assertEquals(new BigDecimal("1.55"), newest.epsEstimate());
        assertEquals(new BigDecimal("1.64"), newest.epsActual(), "the result on the terms of the expectation");
        assertEquals(new BigDecimal("2.00"), quarters.get(3).epsEstimate());
        assertEquals(LocalDate.parse("2025-12-27"), quarters.get(3).periodEnd());
        assertNull(quarters.get(4).epsEstimate(), "older quarters have the company's own result");
        assertEquals(new BigDecimal("0.90"), quarters.get(4).epsActual());
        assertNull(newest.reported());
    }

    @Test void aProviderThatCountsTheYearsDifferentlyIsNotBelieved() {
        // The same results, each called a year earlier.
        List<Quarter> quarters = QuarterResults.joined(OWN, List.of(expected(2025, 4, "1.55", "1.60"), expected(2025, 3, "1.42", "1.40"),
                expected(2025, 2, "1.45", "1.50"), expected(2025, 1, "2.00", "2.10")));
        assertTrue(quarters.stream().allMatch(quarter -> quarter.epsEstimate() == null));
        assertEquals(new BigDecimal("1.60"), quarters.getFirst().epsActual());
        assertTrue(QuarterResults.joined(OWN, List.of(expected(2026, 4, "9.55", "9.64"))).stream().allMatch(quarter -> quarter.epsEstimate() == null),
                "a result far from the company's own is another company or another counting");
        assertTrue(QuarterResults.joined(OWN, List.of(new Expected(2026, 4, new BigDecimal("1.55"), null))).stream().allMatch(quarter -> quarter.epsEstimate() == null));
    }

    @Test void theSourcesAreAskedOnceForManyLooksAndAFailingProviderLeavesTheOwnFigures() {
        AtomicInteger asked = new AtomicInteger();
        QuarterResults results = new QuarterResults(symbol -> {
            asked.incrementAndGet();
            assertEquals("DEMO", symbol);
            return OWN;
        }, symbol -> { throw new IllegalStateException("abgelehnt"); }, CLOCK);
        assertEquals(3, results.of(" demo ", 3).size());
        assertEquals(8, results.of("DEMO", 12).size());
        assertEquals(1, asked.get());
        assertEquals(List.of(), results.of("", 5));
        assertEquals(List.of(), new QuarterResults(symbol -> List.of(), symbol -> { throw new AssertionError("nothing to compare"); }, CLOCK).of("DEMO", 5));
    }
}
