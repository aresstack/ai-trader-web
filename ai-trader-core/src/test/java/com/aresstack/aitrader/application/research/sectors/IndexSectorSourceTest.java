package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Boards from collected index members and daily closes; every name and number here is invented. */
class IndexSectorSourceTest {
    private static final Instant AT = Instant.parse("2026-03-02T10:00:00Z");
    private static final LocalDate LAST = LocalDate.of(2026, 2, 27);
    private static final MarketIndex MAIN = index("XX0000000001", "TEST Hauptindex", "region", "Testland");
    private static final MarketIndex PRICE = index("XX0000000002", "TEST Kursindex", "region", "Testland");
    private static final MarketIndex BIG = index("XX0000000003", "TEST Großindex", "region", "Testland");
    private static final MarketIndex MACHINES = index("XX0000000004", "TEST Maschinen", "sector", "Maschinen");
    private static final IndexMember ALPHA = member("XX0000000011", "DEMO Alpha");
    private static final IndexMember BETA = member("XX0000000012", "DEMO Beta");
    private static final IndexMember GAMMA = member("XX0000000013", "DEMO Gamma");
    private static final MarketUniverse UNIVERSE = new MarketUniverse("test", "Testindex");
    private static final MarketUniverse LARGE = new MarketUniverse("large", "Großindex");

    private final Map<String, IndexSectorSource.Series> series = new HashMap<>();
    private final List<String> requests = new ArrayList<>();
    private boolean connected = true;
    private Instant now = AT;
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    };
    private final MarketMap map = MarketMap.of(new IndexCatalog(AT, "Test", "", List.of(MAIN, PRICE, BIG, MACHINES)), isin -> Optional.ofNullable(
            Map.of(MAIN.isin(), composition(MAIN, ALPHA, BETA, GAMMA), BIG.isin(), composition(BIG, ALPHA, BETA, GAMMA),
                    MACHINES.isin(), composition(MACHINES, ALPHA, BETA)).get(isin)));
    private final IndexSectorSource source = new IndexSectorSource(() -> map, (isin, name) -> {
        requests.add(isin);
        return Optional.ofNullable(series.get(isin));
    }, () -> connected, clock, List.of(
            new IndexSectorSource.Definition(UNIVERSE, "TEST Hauptindex", "TEST Kursindex", ReturnBasis.PRICE),
            new IndexSectorSource.Definition(LARGE, "TEST Großindex", "TEST Großindex", ReturnBasis.PRICE)), 3, Duration.ofMinutes(3));

    IndexSectorSourceTest() {
        series.put(ALPHA.isin(), rising("DAL", 100, 110));
        series.put(BETA.isin(), rising("DBE", 100, 95));
        series.put(PRICE.isin(), rising("", 1000, 1010));
    }

    @Test void membersGetReturnsOfAllPeriodsFromOneRequestEach() {
        SectorBoard board = source.load(UNIVERSE);
        assertEquals(List.of(ALPHA.isin(), BETA.isin(), GAMMA.isin(), PRICE.isin()), requests, "one request per member and one for the index");
        SectorStock alpha = board.stock("DAL").orElseThrow();
        PeriodReturn day = alpha.performance(ReturnPeriod.DAY).orElseThrow();
        assertEquals(0, new BigDecimal("10").compareTo(day.percent()));
        assertEquals(LAST, day.session());
        assertEquals(ReturnBasis.PRICE, day.basis());
        assertEquals("EUR", day.currency());
        // 30 flat closes before the last one: week and month show the same move from an earlier session.
        assertEquals(0, new BigDecimal("10").compareTo(alpha.performance(ReturnPeriod.MONTH).orElseThrow().percent()));
        assertEquals(LAST.minusDays(IndexSectorSource.SESSIONS_PER_WEEK), alpha.performance(ReturnPeriod.WEEK).orElseThrow().from());
        assertEquals(0, new BigDecimal("1").compareTo(board.benchmark(ReturnPeriod.DAY).orElseThrow().percent()));
        assertEquals("TEST Kursindex", board.benchmarkName());
        assertFalse(board.synthetic());
    }

    @Test void sectorsComeFromSectorIndexesAndGapsStayVisible() {
        SectorBoard board = source.load(UNIVERSE);
        assertEquals("Maschinen", board.stock("DAL").orElseThrow().sector());
        SectorStock gamma = board.stock(GAMMA.isin()).orElseThrow();
        assertEquals(IndexSectorSource.NO_SECTOR, gamma.sector(), "no sector index lists it");
        assertTrue(gamma.returns().isEmpty(), "no prices: listed without returns, never as 0 %");
        assertNull(gamma.marketCap());
        assertEquals(3, board.stocks().size());
    }

    @Test void aBoardIsReusedForAFewMinutes() {
        SectorBoard first = source.load(UNIVERSE);
        int after = requests.size();
        assertSame(first, source.load(UNIVERSE));
        assertEquals(after, requests.size());
        now = AT.plus(Duration.ofMinutes(4));
        source.load(UNIVERSE);
        assertEquals(2 * after, requests.size());
    }

    @Test void onlyCollectedIndexesOfModestSizeAreOffered() {
        IndexSectorSource narrow = new IndexSectorSource(() -> map, (isin, name) -> Optional.empty(), () -> true, clock, List.of(
                new IndexSectorSource.Definition(UNIVERSE, "TEST Hauptindex", "TEST Kursindex", ReturnBasis.PRICE),
                new IndexSectorSource.Definition(LARGE, "TEST Großindex", "TEST Großindex", ReturnBasis.PRICE),
                new IndexSectorSource.Definition(new MarketUniverse("none", "Unbekannt"), "TEST fehlt", "TEST fehlt", ReturnBasis.PRICE)),
                2, Duration.ZERO);
        assertEquals(List.of(), narrow.universes(), "three members exceed the limit of two");
        assertEquals(List.of(UNIVERSE, LARGE), source.universes());
        assertTrue(assertThrows(IllegalStateException.class, () -> narrow.load(LARGE)).getMessage().contains("überlasten"));
    }

    @Test void withoutConnectionOrPricesTheReasonIsNamed() {
        connected = false;
        assertTrue(assertThrows(IllegalStateException.class, () -> source.load(UNIVERSE)).getMessage().contains("Brokerverbindung"));
        assertTrue(requests.isEmpty());
        connected = true;
        series.clear();
        assertTrue(assertThrows(IllegalStateException.class, () -> source.load(UNIVERSE)).getMessage().contains("kein Mitglied"));
    }

    /** Thirty flat sessions at {@code before}, then one close at {@code last}. */
    private static IndexSectorSource.Series rising(String symbol, int before, int last) {
        List<IndexSectorSource.Close> closes = new ArrayList<>();
        for (int back = 30; back >= 1; back--) closes.add(new IndexSectorSource.Close(LAST.minusDays(back), BigDecimal.valueOf(before)));
        closes.add(new IndexSectorSource.Close(LAST, BigDecimal.valueOf(last)));
        return new IndexSectorSource.Series(symbol, "EUR", closes);
    }

    private static MarketIndex index(String isin, String name, String kind, String label) {
        return new MarketIndex(isin, name, "https://example.invalid/" + isin, null, null, null,
                List.of(new MarketIndex.IndexFilter(kind, label.toLowerCase(), label)));
    }

    private static IndexMember member(String isin, String name) {
        return new IndexMember(isin, name, null, null, null);
    }

    private static IndexComposition composition(MarketIndex index, IndexMember... members) {
        return new IndexComposition(index.isin(), index.name(), AT, IndexComposition.Status.COMPLETE, members.length, List.of(members), "Test", null);
    }
}
