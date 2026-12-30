package com.aresstack.aitrader.application.currency;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceRateTableTest {
    private static final double NONE = Double.NaN;
    /** Thursday, Friday, Monday, then a currency that ends, and a table that ends on 18 June. */
    private static final List<LocalDate> DAYS = List.of(day("2026-06-04"), day("2026-06-05"), day("2026-06-08"), day("2026-06-17"), day("2026-06-18"));
    private static final ReferenceRateTable TABLE = ReferenceRateTable.of("Referenzkurs", DAYS, Map.of(
            "USD", new double[] {1.10, 1.12, 1.15, 1.20, 1.25},
            "GBP", new double[] {0.85, NONE, 0.86, 0.80, 0.80},
            "HRK", new double[] {7.5, 7.5, NONE, NONE, NONE}));

    @Test void aDayWithoutAFixingTakesTheOneBefore() {
        assertEquals(new BigDecimal("1.12"), rate("EUR", "USD", "2026-06-05"));
        assertEquals(new BigDecimal("1.12"), rate("EUR", "USD", "2026-06-07"), "a Sunday");
        assertEquals(day("2026-06-05"), TABLE.on("EUR", "USD", day("2026-06-07")).orElseThrow().day());
        assertEquals("0.89286", rate("USD", "EUR", "2026-06-07").setScale(5, RoundingMode.HALF_UP).toPlainString());
    }

    @Test void anotherPairIsCrossedWithFixingsOfOneDay() {
        assertEquals("1.33721", rate("GBP", "USD", "2026-06-08").setScale(5, RoundingMode.HALF_UP).toPlainString());
        // On Friday the pound was not fixed: both sides come from Thursday.
        assertEquals("1.29412", rate("GBP", "USD", "2026-06-05").setScale(5, RoundingMode.HALF_UP).toPlainString());
        assertEquals(day("2026-06-04"), TABLE.on("GBP", "USD", day("2026-06-05")).orElseThrow().day());
    }

    @Test void neverGuesses() {
        assertEquals(Optional.empty(), TABLE.on("EUR", "USD", day("2026-06-03")), "before the first fixing");
        assertEquals(Optional.empty(), TABLE.on("EUR", "XYZ", day("2026-06-05")), "unknown currency");
        assertEquals(Optional.empty(), TABLE.on("EUR", "HRK", day("2026-06-18")), "given up a fortnight ago");
        assertTrue(TABLE.on("EUR", "HRK", day("2026-06-09")).isPresent());
        assertTrue(TABLE.on("EUR", "USD", day("2026-07-10")).isPresent(), "newer rates could not be fetched yet");
        assertEquals(Optional.empty(), TABLE.on("EUR", "USD", day("2026-09-01")), "too old for the present");
        assertEquals(Optional.empty(), ReferenceRateTable.empty().on("EUR", "USD", day("2026-06-05")));
    }

    @Test void daysMustAscendAndRowsMustFit() {
        assertThrows(IllegalArgumentException.class, () -> ReferenceRateTable.of("", List.of(day("2026-06-05"), day("2026-06-04")), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> ReferenceRateTable.of("", DAYS, Map.of("USD", new double[] {1})));
    }

    private static BigDecimal rate(String from, String to, String day) {
        return TABLE.on(from, to, day(day)).orElseThrow().value();
    }

    private static LocalDate day(String text) {
        return LocalDate.parse(text);
    }
}
