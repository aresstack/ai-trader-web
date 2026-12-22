package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class SectorTableTest {
    private static final Instant NOW = Instant.parse("2026-12-22T08:00:00Z");
    private static final SectorTable.Options OPTIONS = new SectorTable.Options(MarketUniverse.SP500, GroupLevel.INDUSTRY,
            LocalDate.of(2026, 12, 21), "US-Gesamtmarkt", "USD");

    @Test void readsACopiedStockTable() {
        String text = """
                No.\tTicker\tCompany\tSector\tIndustry\tMarket Cap\tChange\tPerf Week\tVolume
                1\ttesta\tTest A Corp\tTestsektor\tTestchips\t38.25B\t-2.14%\t1.5%\t1,234,567
                2\tTESTB\tTest B Corp\tTestsektor\tTestchips\t950.5M\t0.00%\t-\t5
                3\t\tohne Ticker\t\t\t\t\t\t
                """;
        SectorTable.Result result = SectorTable.parse(text, OPTIONS, NOW);
        assertEquals(2, result.rows());
        assertEquals(1, result.skipped());
        SectorBoard board = result.board();
        assertFalse(board.synthetic());
        assertEquals("Tabellenimport", board.source());
        SectorStock a = board.stock("TESTA").orElseThrow();
        assertEquals(0, new BigDecimal("38250000000").compareTo(a.marketCap()));
        assertEquals(0, new BigDecimal("-2.14").compareTo(a.performance(ReturnPeriod.DAY).orElseThrow().percent()));
        assertEquals(LocalDate.of(2026, 12, 21), a.performance(ReturnPeriod.DAY).orElseThrow().session());
        SectorStock b = board.stock("TESTB").orElseThrow();
        assertEquals(0, b.performance(ReturnPeriod.DAY).orElseThrow().percent().signum(), "zero is a value");
        assertTrue(b.performance(ReturnPeriod.WEEK).isEmpty(), "a dash is missing, not zero");
        assertTrue(b.performance(ReturnPeriod.MONTH).isEmpty());
        assertNull(a.isin(), "no ISIN is invented");
    }

    @Test void readsAGermanGroupTableWithSemicolons() {
        String text = """
                Name;Marktkapitalisierung;Veränderung;1 Monat;Anzahl
                Testchips;1,5 Mrd.;−0,50 %;3,2 %;12
                "Banken; regional";900 Mio.;1,25 %;;4
                """;
        SectorTable.Result result = SectorTable.parse(text, OPTIONS, NOW);
        SectorBoard board = result.board();
        assertTrue(board.aggregatesOnly());
        assertEquals("US-Gesamtmarkt", board.groupScope());
        var chips = board.group(GroupLevel.INDUSTRY, "Testchips").orElseThrow();
        assertEquals(0, new BigDecimal("-0.5").compareTo(chips.performance(ReturnPeriod.DAY).orElseThrow().percent()));
        assertEquals(0, new BigDecimal("1500000000").compareTo(chips.marketCap()));
        assertEquals(12, chips.stockCount());
        assertTrue(board.group(GroupLevel.INDUSTRY, "Banken; regional").isPresent());
    }

    @Test void saysWhatIsMissing() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SectorTable.parse("nur eine Zeile", OPTIONS, NOW))
                .getMessage().contains("Kopfzeile"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> SectorTable.parse("A,B\n1,2", OPTIONS, NOW))
                .getMessage().contains("Ticker"));
        SectorTable.Result result = SectorTable.parse("Ticker,Company\nTESTA,Test A", OPTIONS, NOW);
        assertEquals(3, result.notes().size(), result.notes().toString());
    }

    @Test void laterImportsAddToEarlierOnes() {
        SectorBoard first = SectorTable.parse("Ticker\tIndustry\tChange\nTESTA\tTestchips\t-1%\nTESTB\tTestchips\t1%", OPTIONS, NOW).board();
        SectorBoard second = SectorTable.parse("Ticker\tIndustry\tChange\nTESTB\tTestchips\t2%\nTESTC\tTestchips\t3%", OPTIONS, NOW).board();
        SectorBoard merged = SectorTable.merge(first, second);
        assertEquals(3, merged.stocks().size());
        assertEquals(0, new BigDecimal("2").compareTo(merged.stock("TESTB").orElseThrow().performance(ReturnPeriod.DAY).orElseThrow().percent()));
    }

    @Test void numbers() {
        assertEquals(0, new BigDecimal("1234.5").compareTo(SectorTable.amount("1,234.5").orElseThrow()));
        assertEquals(0, new BigDecimal("1234.5").compareTo(SectorTable.amount("1.234,5").orElseThrow()));
        assertEquals(0, new BigDecimal("2000000000000").compareTo(SectorTable.amount("2T").orElseThrow()));
        assertTrue(SectorTable.amount("n/a").isEmpty());
    }
}
