package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EtfCatalogTest {
    private final EtfCatalog catalog = new EtfCatalog();
    private final EtfPositions positions = new EtfPositions();

    @Test void everyAreaHasFundsToCompareWithRealNumbers() {
        Set<String> seen = new HashSet<>();
        assertEquals(List.of(EtfArea.values()), catalog.areas());
        for (EtfArea area : EtfArea.values()) {
            List<EtfFund> funds = catalog.in(area);
            assertTrue(funds.size() >= 4, area + " has only " + funds.size());
            for (EtfFund fund : funds) {
                assertTrue(Isin.valid(fund.isin()), fund.isin() + " has a wrong check digit");
                assertTrue(seen.add(fund.isin()), fund.isin() + " stands twice");
                assertFalse(fund.isin().startsWith("US"), "a fund private investors in the EU can buy: " + fund.name());
                assertFalse(fund.index().isEmpty(), fund.name());
                assertTrue(fund.charges().compareTo(BigDecimal.ONE) < 0 && fund.charges().signum() >= 0, fund.name() + " " + fund.charges());
                assertNotEquals(Distribution.UNKNOWN, fund.distribution());
                assertNotEquals(Replication.UNKNOWN, fund.replication());
                assertTrue(fund.company().isPresent() || area == EtfArea.GOLD, "whose fund is it: " + fund.name());
            }
            for (int i = 1; i < funds.size(); i++) {
                if (funds.get(i).size() != null) assertTrue(funds.get(i - 1).size().compareTo(funds.get(i).size()) >= 0, "the largest first: " + funds.get(i).name());
            }
        }
        assertEquals(seen.size(), catalog.all().size());
    }

    @Test void theFundsOfferedForASectorAreInItsArea() {
        for (SectorFunds.Fund fund : new SectorFunds().all()) {
            EtfFund known = catalog.find(fund.isin()).orElseThrow(() -> new AssertionError(fund.name()));
            assertEquals(EtfArea.of(fund.sector()), known.area(), fund.name());
        }
        for (Sector sector : Sector.values()) assertEquals(sector, EtfArea.of(sector).sector().orElseThrow());
    }

    @Test void theShortNameTellsFundsApartUpToTheUseOfTheirEarnings() {
        Map<String, String> expected = Map.of(
                "IE00B4L5Y983", "iShares Core MSCI World",
                "IE00BK5BQT80", "Vanguard FTSE All-World",
                "IE00B44Z5B48", "SPDR MSCI All Country World",
                "LU0274209740", "Xtrackers MSCI Japan",
                "IE00B4ND3602", "iShares Physical Gold",
                "DE000ETFL060", "Deka DAX",
                "IE00BMC38736", "VanEck Semiconductor");
        expected.forEach((isin, name) -> assertEquals(name, catalog.find(isin).orElseThrow().shortName()));
        for (EtfArea area : EtfArea.values()) {
            Set<String> names = new HashSet<>();
            for (EtfFund fund : catalog.in(area)) {
                assertFalse(fund.shortName().matches(".*(UCITS|\\(|\\)|\\b[12][CD]\\b).*"), fund.shortName());
                assertTrue(names.add(fund.shortName() + fund.distribution()), "two funds look the same: " + fund.name());
            }
        }
    }

    @Test void aSearchDoesNotDependOnTheSpelling() {
        assertEquals("S&P 500", catalog.search("sp500").getFirst().index());
        assertEquals("S&P 500", catalog.search("S&P 500").getFirst().index());
        assertEquals("Nasdaq-100", catalog.search("nasdaq 100").getFirst().index());
        assertEquals("DAX", catalog.search("dax").getFirst().index());
        assertEquals(EtfArea.EMERGING, catalog.search("schwellenländer").getFirst().area());
        assertEquals("IE00B4L5Y983", catalog.search("ie00b4l5y983").getFirst().isin());
        assertTrue(catalog.search("vanguard all-world").stream().allMatch(fund -> fund.name().startsWith("Vanguard FTSE All-World")));
        assertTrue(catalog.search("  ").isEmpty());
        assertTrue(catalog.search("gibt es nicht").isEmpty());
    }

    @Test void theLargestPositionsAreKnownForTheLargeFunds() {
        for (EtfPositions.Holdings holdings : positions.all()) {
            assertEquals(10, holdings.largest().size(), holdings.index());
            assertTrue(holdings.share() > 5 && holdings.share() <= 100, holdings.index() + " " + holdings.share());
            for (EtfPositions.Position position : holdings.largest()) assertTrue(Isin.valid(position.isin()), position.name() + " " + position.isin());
            for (int i = 1; i < 10; i++) assertTrue(holdings.largest().get(i - 1).weight() >= holdings.largest().get(i).weight(), holdings.index());
            assertTrue(catalog.all().stream().anyMatch(fund -> positions.of(fund).filter(holdings::equals).isPresent()), "no fund follows " + holdings.index());
        }
        for (EtfArea area : List.of(EtfArea.WORLD, EtfArea.USA, EtfArea.NASDAQ, EtfArea.EUROPE, EtfArea.EUROZONE, EtfArea.GERMANY, EtfArea.EMERGING, EtfArea.DIVIDENDS,
                EtfArea.SEMICONDUCTORS, EtfArea.DEFENCE, EtfArea.AI)) {
            assertTrue(positions.of(catalog.in(area).getFirst()).isPresent(), "positions of the largest fund: " + area);
        }
    }

    /** The same company has the same name everywhere, otherwise two funds seem to hold different ones. */
    @Test void oneCompanyHasOneName() {
        Map<String, String> names = new java.util.HashMap<>();
        for (EtfPositions.Holdings holdings : positions.all()) {
            for (EtfPositions.Position position : holdings.largest()) {
                String known = names.putIfAbsent(position.isin(), position.name());
                assertTrue(known == null || known.equals(position.name()), position.isin() + ": " + known + " and " + position.name());
            }
        }
    }

    @Test void whatThePageOfAFundSaysNowReplacesTheShippedFigures() {
        EtfFund fund = catalog.find("IE00B4L5Y983").orElseThrow();
        EtfMasterFacts page = new EtfMasterFacts(fund.isin(), "", "", "", null, null, null, new BigDecimal("0.17"), Money.of("99000000000", "USD"), "USD", "",
                "comdirect", "", Instant.parse("2027-02-01T10:00:00Z"), Map.of());
        EtfFund now = fund.stated(page);
        assertEquals(new BigDecimal("0.17"), now.charges());
        assertEquals(Money.of("99000000000", "USD"), now.size());
        assertEquals(LocalDate.of(2027, 2, 1), now.asOf());
        assertEquals(fund.index(), now.index());
        assertEquals(fund.distribution(), now.distribution());
        EtfMasterFacts older = new EtfMasterFacts(fund.isin(), "", "", "", null, null, null, new BigDecimal("0.50"), null, "", "", "comdirect", "",
                Instant.parse("2020-01-01T10:00:00Z"), Map.of());
        assertEquals(fund, fund.stated(older));
        assertEquals(new BigDecimal("20.00"), fund.chargesFor(Money.eur("10000")).orElseThrow().amount().setScale(2));
    }
}
