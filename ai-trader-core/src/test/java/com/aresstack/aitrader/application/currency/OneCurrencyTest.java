package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OneCurrencyTest {
    private static final LocalDate DAY = LocalDate.of(2026, 3, 2);
    private final CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(DAY),
            Map.of("USD", new double[]{1.25}, "GBP", new double[]{0.8}))), Clock.fixed(Instant.parse("2026-03-02T17:00:00Z"), ZoneId.of("Europe/Berlin")), Runnable::run);

    private static Map<String, Money> amounts(String... entries) {
        Map<String, Money> amounts = new LinkedHashMap<>();
        for (String entry : entries) {
            String[] parts = entry.split(" ");
            amounts.put(parts[0], Money.of(parts[1], parts[2]));
        }
        return amounts;
    }

    @Test void theCurrencyMostOfThemAreInIsKept() {
        OneCurrency<String> found = OneCurrency.of(amounts("A 100 EUR", "B 200 USD", "C 300 USD", "D 80 GBP"), rates);
        assertTrue(found.complete());
        assertEquals("USD", found.currency());
        assertEquals(List.of("A", "B", "C", "D"), List.copyOf(found.amounts().keySet()));
        assertEquals(0, new BigDecimal("125").compareTo(found.amounts().get("A")));
        assertEquals(new BigDecimal("200"), found.amounts().get("B"), "nothing is done to what is in it already");
        assertEquals(0, new BigDecimal("125").compareTo(found.amounts().get("D")), "80 pounds are 100 euros");
    }

    @Test void equallyFrequentOnesGoIntoTheFirst() {
        assertEquals("EUR", OneCurrency.of(amounts("A 100 EUR", "B 200 USD"), rates).currency());
        assertEquals("USD", OneCurrency.of(amounts("B 200 USD", "A 100 EUR"), rates).currency());
    }

    @Test void aCurrencyWithoutARateLeavesNoHalfAnswer() {
        OneCurrency<String> found = OneCurrency.of(amounts("A 100 EUR", "B 200 EUR", "C 300 JPY"), rates);
        assertFalse(found.complete());
        assertTrue(found.amounts().isEmpty());
        assertFalse(found.missing().isBlank());
    }

    @Test void oneCurrencyNeedsNoRate() {
        // Also a text nobody knows: the amounts still belong together.
        assertTrue(OneCurrency.of(amounts("A 1 XXX", "B 3 XXX"), CurrencyRates.none()).complete());
        assertEquals("", OneCurrency.of(Map.of(), CurrencyRates.none()).currency());
        OneCurrency<String> mixed = OneCurrency.of(amounts("A 1 XXX", "B 3 XXX", "C 3 EUR"), rates);
        assertEquals("Bei einem Teil der Beträge ist die Währung nicht bekannt.", mixed.missing());
        assertTrue(mixed.amounts().isEmpty());
    }
}
