package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.application.volatility.WarrantVolatility.Reading;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarrantVolatilityTest {
    private static final Instant NOW = Instant.parse("2026-03-02T16:00:00Z");

    private static Reading reading(String key, String issuer, double strike, long days, double volatility) {
        return new Reading(key, issuer, strike, strike / 100 - 1, days, volatility);
    }

    @Test void theMiddleOfTheIssuersCountsNotTheOneWithTheMostWarrants() {
        ExpectedVolatility found = WarrantVolatility.expected(List.of(
                reading("A1", "Demo Bank A", 95, 100, 0.50), reading("A2", "Demo Bank A", 97, 100, 0.51), reading("A3", "Demo Bank A", 99, 100, 0.52),
                reading("A4", "Demo Bank A", 100, 100, 0.53), reading("B1", "Demo Bank B", 98, 120, 0.30), reading("C1", "Demo Bank C", 98, 140, 0.34)), NOW).orElseThrow();
        assertEquals(0.34, found.value(), 1e-9);
        assertEquals(6, found.products());
        assertEquals(3, found.issuers());
        assertEquals(100, found.days());
    }

    @Test void warrantsFarFromThePriceDoNotCountAndTwoAreTooFew() {
        List<Reading> few = List.of(reading("A1", "A", 98, 90, 0.3), reading("B1", "B", 99, 90, 0.3), reading("C1", "C", 70, 90, 0.9));
        assertTrue(WarrantVolatility.expected(few, NOW).isEmpty());
    }

    @Test void aWarrantIsComparedWithSimilarOnesOnlyAndNeverWithItself() {
        List<Reading> all = List.of(reading("OWN", "A", 100, 90, 0.60), reading("B1", "B", 101, 95, 0.30), reading("C1", "C", 99, 80, 0.31),
                reading("D1", "D", 102, 100, 0.33), reading("E1", "E", 100, 400, 0.20), reading("F1", "F", 88, 90, 0.80));
        assertEquals(0.31, WarrantVolatility.like("OWN", 100, 90, all).orElseThrow(), 1e-9);
        assertTrue(WarrantVolatility.like("OWN", 88, 90, all).isEmpty());
    }
}
