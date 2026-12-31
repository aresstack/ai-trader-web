package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolArgumentsTest {
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 3, 4);

    @Test
    void numbersAreReadInGermanAndInEnglish() {
        assertEquals(new BigDecimal("1234.5"), number("1.234,5"));
        assertEquals(new BigDecimal("1234.5"), number("1,234.5"));
        assertEquals(new BigDecimal("12.50"), number("12,50 €"));
        assertEquals(new BigDecimal("-3"), number("−3 %"));
        assertEquals(new BigDecimal("12.5"), number(12.5));
        assertEquals(Optional.empty(), ToolArguments.of(null).number("value"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> number("viel")).getMessage().contains("viel"));
    }

    @Test
    void daysAreReadInWordsAndDigits() {
        assertEquals(WEDNESDAY, day("heute"));
        assertEquals(WEDNESDAY.plusDays(1), day("Morgen"));
        assertEquals(LocalDate.of(2026, 3, 6), day("Freitag"));
        assertEquals(WEDNESDAY, day("mittwoch"), "A weekday is the next one, today included");
        assertEquals(LocalDate.of(2026, 12, 29), day("2026-12-29"));
        assertEquals(LocalDate.of(2026, 12, 29), day("2026-12-29T08:00:00Z"));
        assertEquals(LocalDate.of(2027, 1, 5), day("5.1.2027"));
        assertEquals(LocalDate.of(2026, 1, 5), day("05.01."));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> day("bald")).getMessage().contains("bald"));
        assertThrows(IllegalArgumentException.class, () -> day("2026-13-01"));
        for (String none : List.of("31.2.", "31.11.2026", "29.2.2027")) assertThrows(IllegalArgumentException.class, () -> day(none), none);
    }

    @Test
    void aDayWithoutItsYearIsTheOneThatIsMeant() {
        LocalDate december = LocalDate.of(2026, 12, 30);
        ToolArguments given = ToolArguments.of(Map.of("near", "5.1.", "past", "28.12.", "friday", "Freitag", "today", "heute"));
        assertEquals(LocalDate.of(2027, 1, 5), given.day("near", december).orElseThrow());
        assertEquals(LocalDate.of(2026, 12, 28), given.day("past", december).orElseThrow());
        assertEquals(LocalDate.of(2027, 12, 28), given.dayFrom("past", december, december).orElseThrow(), "what is still to come does not lie behind");
        LocalDate first = LocalDate.of(2027, 1, 4);
        assertEquals(LocalDate.of(2027, 1, 8), given.dayFrom("friday", december, first).orElseThrow(), "from Monday to Friday is one week, not the Friday before");
        assertEquals(december, given.dayFrom("today", december, first).orElseThrow());
        assertEquals(Optional.empty(), given.dayFrom("missing", december, first));
    }

    /** News come out on a day that is over, so nobody means the one ahead. */
    @Test
    void aDayThatLiesBehindIsTheLastOneSoCalled() {
        LocalDate december = LocalDate.of(2026, 12, 30);
        ToolArguments given = ToolArguments.of(Map.of("ahead", "5.1.", "past", "28.12.", "friday", "Freitag", "wednesday", "Mittwoch", "yesterday", "gestern"));
        assertEquals(LocalDate.of(2026, 1, 5), given.dayUntil("ahead", december).orElseThrow());
        assertEquals(LocalDate.of(2026, 12, 28), given.dayUntil("past", december).orElseThrow());
        assertEquals(LocalDate.of(2026, 12, 25), given.dayUntil("friday", december).orElseThrow());
        assertEquals(december, given.dayUntil("wednesday", december).orElseThrow(), "today counts");
        assertEquals(LocalDate.of(2026, 12, 29), given.dayUntil("yesterday", december).orElseThrow());
        assertEquals(Optional.empty(), given.dayUntil("missing", december));
    }

    @Test
    void severalEntriesComeAsTextOrAsList() {
        assertEquals(List.of("SAP", "DAX", "EUR/USD"), several("SAP, DAX;EUR/USD\nSAP"));
        assertEquals(List.of("SAP", "DAX"), several(Arrays.asList("SAP", null, " DAX ")));
        assertEquals(List.of(), several(""));
    }

    @Test
    void everyEntryOfAListIsReadLikeACallOfItsOwn() {
        ToolArguments arguments = ToolArguments.of(Map.of("steps", List.of(Map.of("say", " Hier. ", "price", "1.234,5"), Map.of("say", "Da.")), "broken", "Hier."));
        assertEquals(List.of("Hier.", "Da."), arguments.entries("steps").stream().map(entry -> entry.text("say")).toList());
        assertEquals(new BigDecimal("1234.5"), arguments.entries("steps").get(0).number("price").orElseThrow());
        assertEquals(List.of(), arguments.entries("missing"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arguments.entries("broken")).getMessage().startsWith("broken ist eine Liste"));
    }

    @Test
    void wholeNumbersStayWithinTheirLimit() {
        assertEquals(5, ToolArguments.of(Map.of("limit", "5")).whole("limit", 20, 50));
        assertEquals(50, ToolArguments.of(Map.of("limit", 500)).whole("limit", 20, 50));
        assertEquals(20, ToolArguments.of(Map.of("limit", "alle")).whole("limit", 20, 50));
        assertEquals(20, ToolArguments.of(Map.of()).whole("limit", 20, 50));
    }

    @Test
    void flagsAndMissingValues() {
        assertTrue(ToolArguments.of(Map.of("own", true)).flag("own"));
        assertTrue(ToolArguments.of(Map.of("own", "ja")).flag("own"));
        Map<String, Object> nothing = new HashMap<>();
        nothing.put("own", null);
        assertFalse(ToolArguments.of(nothing).flag("own"));
        assertFalse(ToolArguments.of(nothing).has("own"));
    }

    private static BigDecimal number(Object value) {
        return ToolArguments.of(Map.of("value", value)).number("value").orElseThrow();
    }

    private static LocalDate day(String words) {
        return ToolArguments.of(Map.of("day", words)).day("day", WEDNESDAY).orElseThrow();
    }

    private static List<String> several(Object value) {
        return ToolArguments.of(Map.of("names", value)).several("names");
    }
}
