package com.aresstack.aitrader.adapter.finviz.etf;

import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic tables in the shape of a copied screener page and of a CSV export. */
class FinvizEtfTableTest {
    private final FinvizEtfTable reader = new FinvizEtfTable();

    @Test void readsACopiedTableByItsHeadings() {
        String copied = """
                No.\tTicker\tName\tAUM\tExpense\tAvg Volume\tPrice
                1\tDWLD\tDemo MSCI World ETF\t4.25B\t0.24%\t512.30K\t150.10
                2\tDXUS\tDemo MSCI World ex USA ETF\t950.00M\t-\t80,500\t61.20

                No.\tTicker\tName\tAUM\tExpense\tAvg Volume\tPrice
                3\tDACW\tDemo MSCI ACWI ETF\t-\t0.32%\t1.20M\t120.00
                """;
        List<EtfRawRow> rows = reader.read(copied);
        assertEquals(3, rows.size(), "the repeated header of the second page is no row");
        EtfRawRow first = rows.get(0);
        assertEquals("DWLD", first.ticker());
        assertEquals("Demo MSCI World ETF", first.name());
        assertEquals(0, new BigDecimal("4250000000").compareTo(first.fundVolume().amount()));
        assertEquals("USD", first.fundVolume().currency());
        assertEquals(new BigDecimal("0.24"), first.ongoingCharges());
        assertEquals(0, new BigDecimal("512300").compareTo(first.averageVolume()));
        assertNull(rows.get(1).ongoingCharges(), "a dash is no value, not zero");
        assertEquals(0, new BigDecimal("80500").compareTo(rows.get(1).averageVolume()));
        assertNull(rows.get(2).fundVolume());
        assertEquals("150.10", first.cells().get("Price"));
    }

    @Test void readsACsvWithIsinAndQuotedNames() {
        String csv = """
                ISIN;WKN;Name;Index;TER
                DEMO00000011;DEMO01;"Demo Core MSCI World UCITS ETF; USD (Acc)";MSCI World;0,20
                DEMO00000029;DEMO02;Demo MSCI World ex USA UCITS ETF 1C;MSCI World ex USA;0,15 %
                """;
        List<EtfRawRow> rows = reader.read(csv);
        assertEquals(2, rows.size());
        assertEquals("DEMO00000011", rows.get(0).isin());
        assertEquals("Demo Core MSCI World UCITS ETF; USD (Acc)", rows.get(0).name());
        assertEquals("MSCI World ex USA", rows.get(1).indexName());
        assertEquals(new BigDecimal("0.15"), rows.get(1).ongoingCharges());
        assertEquals("", rows.get(0).ticker());
    }

    @Test void textWithoutATableIsRefusedWithAReason() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> reader.read("Bitte anmelden")).getMessage().contains("Kopfzeile"));
        assertThrows(IllegalArgumentException.class, () -> reader.read("  "));
        assertTrue(reader.read("Ticker\tName\n").isEmpty(), "a header without rows is an empty table");
    }
}
