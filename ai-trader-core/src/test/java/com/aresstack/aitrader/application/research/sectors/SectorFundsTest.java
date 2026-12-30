package com.aresstack.aitrader.application.research.sectors;

import com.aresstack.aitrader.application.research.sectors.SectorFunds.Region;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SectorFundsTest {
    @Test void everySectorHasAFundInBothRegionsWithARealNumber() {
        SectorFunds funds = new SectorFunds();
        Set<String> isins = new HashSet<>();
        for (Region region : Region.values()) {
            for (Sector sector : Sector.values()) {
                SectorFunds.Fund fund = funds.find(sector, region).orElseThrow(() -> new AssertionError(region + " " + sector));
                assertTrue(Isin.valid(fund.isin()), fund.isin() + " has a wrong check digit");
                assertTrue(isins.add(fund.isin()), fund.isin() + " stands twice");
                assertTrue(fund.name().contains("UCITS ETF"), "a fund for private investors in the EU: " + fund.name());
            }
        }
        assertEquals(isins.size(), funds.all().size());
    }

    @Test void sharesInDollarsAreAmericanAllOthersEuropean() {
        assertEquals(Region.USA, Region.of("USD"));
        assertEquals(Region.EUROPE, Region.of("EUR"));
        assertEquals(Region.EUROPE, Region.of("GBX"));
    }

    @Test void theDemoModeHasFundsOfItsOwnOnly() {
        SectorFunds.Fund invented = new SectorFunds.Fund(Region.USA, Sector.ENERGY, "DEMO", "Demo Energie UCITS ETF");
        SectorFunds funds = new SectorFunds(List.of(invented));
        assertEquals(invented, funds.find(Sector.ENERGY, Region.USA).orElseThrow());
        assertTrue(funds.find(Sector.HEALTH, Region.USA).isEmpty());
    }
}
