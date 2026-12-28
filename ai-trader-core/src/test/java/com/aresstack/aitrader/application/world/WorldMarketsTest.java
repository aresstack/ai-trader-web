package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldMarketsTest {
    private static final LeadIndex DAX = new LeadIndex("DE", "DAX", "DE0008469008", "");
    private static final LeadIndex CAC = new LeadIndex("FR", "CAC 40", "FR0003500008", "");
    private static final LeadIndex SMI = new LeadIndex("CH", "SMI", "CH0009980894", "");

    private static WorldMarkets.DayClose close(String day, String value) {
        return new WorldMarkets.DayClose(LocalDate.parse(day), new BigDecimal(value));
    }

    private static WorldMarkets.Series dax() {
        // Given out of order on purpose: the series sorts itself.
        return new WorldMarkets.Series(DAX, "PKT", List.of(close("2026-12-23", "20200"), close("2026-12-21", "20000"),
                close("2026-12-22", "19800"), close("2026-12-28", "20402")));
    }

    @Test
    void movesAgainstTheTradingDayBefore() {
        WorldMarkets markets = WorldMarkets.read(List.of(DAX), (index, sessions) -> Optional.of(dax()), 30, null);

        WorldMarkets.Move tuesday = markets.move("DE", LocalDate.parse("2026-12-22")).orElseThrow();
        assertEquals(-1.0, tuesday.percent(), 1e-9);
        assertEquals(LocalDate.parse("2026-12-22"), tuesday.session());
        WorldMarkets.Move monday = markets.move("DE", LocalDate.parse("2026-12-28")).orElseThrow();
        assertEquals(1.0, monday.percent(), 1e-9);
        assertEquals(new BigDecimal("20200"), monday.previousClose());
    }

    @Test
    void aWeekendShowsTheLastTradingDayAndSaysWhichOneItWas() {
        WorldMarkets markets = WorldMarkets.read(List.of(DAX), (index, sessions) -> Optional.of(dax()), 30, null);

        WorldMarkets.Move sunday = markets.move("DE", LocalDate.parse("2026-12-27")).orElseThrow();
        assertEquals(LocalDate.parse("2026-12-23"), sunday.session());
        assertEquals(2.0202, sunday.percent(), 1e-3);
    }

    @Test
    void showsNothingWhereTheClosesDoNotReachOrAreTooOld() {
        WorldMarkets markets = WorldMarkets.read(List.of(DAX), (index, sessions) -> Optional.of(dax()), 30, null);

        // The first close has no day before it to compare with.
        assertTrue(markets.move("DE", LocalDate.parse("2026-12-21")).isEmpty());
        assertTrue(markets.move("DE", LocalDate.parse("2026-12-01")).isEmpty());
        // Weeks after the last close it no longer stands for the day asked for.
        assertTrue(markets.move("DE", LocalDate.parse("2027-01-20")).isEmpty());
        assertTrue(markets.move("FR", LocalDate.parse("2026-12-28")).isEmpty());
    }

    @Test
    void oneFailingIndexIsCountedAndTheOthersAreStillRead() {
        List<WorldMarkets> steps = new ArrayList<>();
        WorldMarkets markets = WorldMarkets.read(List.of(DAX, CAC, SMI), (index, sessions) -> {
            if (index == CAC) throw new IllegalStateException("Keine Verbindung.");
            if (index == SMI) return Optional.empty();
            return Optional.of(dax());
        }, 30, steps::add);

        assertEquals(3, markets.asked());
        assertEquals(1, markets.failed());
        assertEquals("Keine Verbindung.", markets.failure());
        assertEquals(List.of("DE"), List.copyOf(markets.byCountry().keySet()));
        assertEquals(LocalDate.parse("2026-12-28"), markets.latestSession().orElseThrow());
        assertEquals(LocalDate.parse("2026-12-22"), markets.earliestSession().orElseThrow());
        assertEquals(1, markets.moves(LocalDate.parse("2026-12-28")).size());
        assertFalse(WorldMarkets.none().latestSession().isPresent());
    }

    @Test
    void theBundledListNamesEachCountryOnceWithAnIsin() {
        List<LeadIndex> indexes = LeadIndexes.bundled();

        assertTrue(indexes.size() >= 30);
        assertEquals(indexes.size(), indexes.stream().map(LeadIndex::countryCode).distinct().count());
        assertEquals(indexes.size(), indexes.stream().map(LeadIndex::isin).distinct().count());
        assertTrue(indexes.stream().allMatch(index -> index.isin().length() == 12 && index.countryCode().length() == 2));
        assertEquals("DE0008469008", indexes.stream().filter(index -> index.countryCode().equals("DE")).findFirst().orElseThrow().isin());
    }
}
