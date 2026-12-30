package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.impact.CountryIndustries.Firm;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an industry did on its newest day, from closes that do not all reach as far. */
class IndustryDayTest {
    private static final Instant NOW = Instant.parse("2026-12-22T21:30:00Z");
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21), TUESDAY = LocalDate.of(2026, 12, 22);

    private final Map<String, Map<LocalDate, Double>> closes = new HashMap<>();
    private final Companies companies = new Companies(List.of(row("XX01", "Eins"), row("XX02", "Zwei"), row("XX03", "Drei"), row("XX04", "Vier")),
            Industries.bundled());

    private static String[] row(String isin, String name) {
        return new String[] {isin, name, "autos", "US", "US", "2", ""};
    }

    private static Firm firm(String isin) {
        return new Firm(isin, isin, "US", 2, "Autohersteller", null);
    }

    private void share(String isin, double friday, double monday, Double tuesday) {
        Map<LocalDate, Double> days = new java.util.TreeMap<>(Map.of(LocalDate.of(2026, 12, 18), friday, MONDAY, monday));
        if (tuesday != null) days.put(TUESDAY, tuesday);
        closes.put(isin, days);
    }

    private Optional<IndustryDay> day(String... isins) {
        CaseMoves moves = new CaseMoves(company -> Optional.ofNullable(closes.get(company.isin())).map(days -> new CasePrices.Closes("USD",
                days.keySet().stream().mapToLong(LocalDate::toEpochDay).toArray(), days.values().stream().mapToDouble(Double::doubleValue).toArray())),
                companies, Clock.fixed(NOW, ZoneOffset.UTC));
        return IndustryDay.of(Arrays.stream(isins).map(IndustryDayTest::firm).toList(), moves.since(NOW, List.of()));
    }

    @Test
    void theAverageOfItsCompaniesAgainstTheDayBefore() {
        share("XX01", 100, 100, 102.0);
        share("XX02", 100, 50, 52.0);
        IndustryDay day = day("XX01", "XX02", "XX04").orElseThrow();
        assertEquals(TUESDAY, day.day());
        assertEquals(3, day.percent(), 1e-9);
        assertEquals(2, day.count(), "a company without prices is left out");
    }

    @Test
    void theNewestDayHalfOfThemHaveCounts() {
        share("XX01", 100, 101, 110.0);
        share("XX02", 100, 102, null);
        share("XX03", 100, 103, null);
        IndustryDay behind = day("XX01", "XX02", "XX03").orElseThrow();
        assertEquals(MONDAY, behind.day(), "one share that is ahead does not speak for three");
        assertEquals(2, behind.count());
        assertEquals(TUESDAY, day("XX01", "XX02").orElseThrow().day(), "one of two is half of them");
    }

    @Test
    void withoutPricesThereIsNoMove() {
        assertTrue(day("XX01").isEmpty());
        assertTrue(day().isEmpty());
        share("XX01", 100, 101, null);
        assertTrue(day("").isEmpty(), "a company without an ISIN has no price");
    }
}
