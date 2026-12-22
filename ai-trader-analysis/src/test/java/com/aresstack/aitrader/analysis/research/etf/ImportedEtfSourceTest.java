package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.NOW;
import static org.junit.jupiter.api.Assertions.*;

class ImportedEtfSourceTest {
    private final ImportedEtfSource source = new ImportedEtfSource("Finviz", new EtfNames());

    @Test void anImportedTableAnswersAProfileWithItsIndexFamily() {
        assertFalse(source.connected(), "nothing imported yet");
        source.replace(List.of(
                new EtfRawRow("", "", "DWLD", "Demo MSCI World ETF", "", new BigDecimal("0.24"), Money.of("4250000000", "USD"), new BigDecimal("512300"), Map.of()),
                new EtfRawRow("", "", "DXUS", "Demo MSCI World ex USA ETF", "", null, null, null, Map.of()),
                new EtfRawRow("", "", "DGLD", "Demo Gold Miners ETF", "", null, null, null, Map.of()),
                new EtfRawRow("DEMO00000201", "", "", "Demo Global Equity UCITS ETF", "MSCI World", null, null, null, Map.of())), NOW);

        EtfSourcePort.Result result = source.search(EtfProfile.msciWorld());

        assertEquals(3, result.products().size(), "the family's variants come along, other indices do not");
        assertEquals(1, result.dropped());
        assertEquals(new BigDecimal("0.24"), result.products().get(0).ongoingCharges());
        assertEquals("Finviz", result.products().get(0).provenance().get("laufende Kosten"));
        assertEquals("MSCI_WORLD", result.products().get(2).index().family(), "a stated index column wins over the name");
        assertEquals(NOW, result.asOf());

        source.replace(List.of(), NOW.plusSeconds(60));
        assertEquals(4, source.rows().size(), "an empty import keeps the last valid table");
        assertEquals(NOW, source.importedAt());
    }

    @Test void aDirectSearchFindsRowsByTextOrIdentifier() {
        source.replace(List.of(new EtfRawRow("", "", "DGLD", "Demo Gold Miners ETF", "", null, null, null, Map.of())), NOW);
        assertEquals(1, source.search(EtfProfile.adHoc("gold")).products().size());
        assertEquals(1, source.search(EtfProfile.adHoc("dgld")).products().size());
        assertTrue(source.search(EtfProfile.adHoc("silver")).products().isEmpty());
    }
}
