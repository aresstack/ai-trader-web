package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The application's own classification: every sector, valid identifiers, one industry per company everywhere. */
class StockSectorsTest {
    private final StockSectors sectors = new StockSectors();

    @Test void theShippedListIsUsable() {
        List<Classified> shipped = StockSectors.shipped();
        assertTrue(shipped.size() > 700, "shares: " + shipped.size());
        Set<Sector> used = EnumSet.noneOf(Sector.class);
        Set<String> symbols = new HashSet<>();
        for (Classified share : shipped) {
            assertTrue(Isin.valid(share.isin()), share.isin());
            assertTrue(share.symbol().isEmpty() || symbols.add(share.symbol()), "twice: " + share.symbol());
            String known = CompanyDirectory.bundled().industryOf(share.isin());
            if (!known.isEmpty()) assertEquals(known, share.industry(), "the same industry as on the company's page");
            used.add(share.sector());
        }
        assertEquals(EnumSet.allOf(Sector.class), used);
    }

    @Test void aCompanyOnlyTheDirectoryKnowsGetsTheSectorOfItsIndustry() {
        Set<String> shipped = new HashSet<>();
        StockSectors.shipped().forEach(share -> shipped.add(share.isin()));
        CompanyDirectory directory = CompanyDirectory.bundled();
        int added = 0;
        for (String industry : directory.industries()) {
            for (String isin : directory.members(industry)) {
                if (shipped.contains(isin)) continue;
                Classified share = sectors.find(isin).orElseThrow(() -> new AssertionError("no sector for " + industry));
                assertEquals(industry, share.industry());
                added++;
            }
        }
        assertTrue(added > 1000, "further shares: " + added);
        String bank = directory.members("Banken").stream().filter(isin -> !shipped.contains(isin)).findFirst().orElseThrow();
        assertEquals(Sector.FINANCIALS, sectors.find(bank).orElseThrow().sector());
    }

    @Test void sharesCanBeAddedButNotOverwritten() {
        assertTrue(sectors.find("XX0000000001").isEmpty());
        assertTrue(sectors.find(null).isEmpty());
        sectors.add(List.of(new Classified("xx0000000001", "DEMO", Sector.ENERGY, "")));
        assertEquals("Energie", sectors.find("XX0000000001").orElseThrow().industry());
        Classified shipped = StockSectors.shipped().getFirst();
        sectors.add(List.of(new Classified(shipped.isin(), "", shipped.sector() == Sector.ENERGY ? Sector.HEALTH : Sector.ENERGY, "")));
        assertEquals(shipped, sectors.find(shipped.isin().toLowerCase()).orElseThrow());
    }
}
