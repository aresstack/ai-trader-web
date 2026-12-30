package com.aresstack.aitrader.application.tools;

import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YearlessDayTest {
    private static final LocalDate DECEMBER = LocalDate.of(2026, 12, 30);
    private static final LocalDate JANUARY = LocalDate.of(2027, 1, 5);

    @Test
    void aroundNewYearTheClosestDayLiesInTheOtherYear() {
        assertEquals(JANUARY, day("5.1.").nearest(DECEMBER));
        assertEquals(DECEMBER, day("30.12.").nearest(JANUARY));
        assertEquals(DECEMBER, day("30.12").nearest(DECEMBER), "today is the closest one, also without the last dot");
        assertEquals(LocalDate.of(2026, 11, 1), day("01.11.").nearest(DECEMBER));
    }

    @Test
    void whatIsToComeAndWhatHasHappenedLookInOneDirectionOnly() {
        assertEquals(LocalDate.of(2027, 12, 29), day("29.12.").from(DECEMBER));
        assertEquals(DECEMBER, day("30.12.").from(DECEMBER));
        assertEquals(LocalDate.of(2026, 1, 5), day("5.1.").until(DECEMBER));
        assertEquals(DECEMBER, day("30.12.").until(JANUARY));
    }

    @Test
    void theLastOfFebruaryBelongsToALeapYear() {
        assertEquals(LocalDate.of(2028, 2, 29), day("29.2.").from(DECEMBER));
        assertEquals(LocalDate.of(2024, 2, 29), day("29.2.").until(DECEMBER));
        assertEquals(LocalDate.of(2028, 2, 29), day("29.2.").nearest(DECEMBER));
        assertEquals(LocalDate.of(2104, 2, 29), day("29.2.").from(LocalDate.of(2096, 3, 1)), "2100 has none");
    }

    @Test
    void onlyADayAndAMonthAreRead() {
        for (String other : new String[]{"heute", "5.1.2027", "2027-01-05", "1.234,5", ""}) assertTrue(YearlessDay.of(other).isEmpty(), other);
        assertThrows(DateTimeException.class, () -> YearlessDay.of("31.2."));
        assertThrows(DateTimeException.class, () -> YearlessDay.of("5.13."));
    }

    private static YearlessDay day(String words) {
        return YearlessDay.of(words).orElseThrow();
    }
}
