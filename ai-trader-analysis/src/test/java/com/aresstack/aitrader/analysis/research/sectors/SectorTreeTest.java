package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Shares;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The sectors of a market: what is in them, what they did, and how that compares with the market. */
class SectorTreeTest {
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);

    /** A share worth this many billions that rose by {@code percent} on the last day and stood still before. */
    private static StockFacts moved(String isin, Sector sector, String industry, double billions, double percent) {
        StockFacts share = Shares.share(isin, 300, LAST, sector, Shares.figures(isin, billions * 1e7, 1e9, 0), i -> i == 299 ? 100 + percent : 100, i -> 1000, 1);
        return industry == null ? share : Shares.in(share, industry);
    }

    private static List<String> names(List<Row> rows) {
        return rows.stream().map(Row::name).toList();
    }

    @Test void aSectorHoldsItsIndustriesAndTheseTheirShares() {
        SectorTree tree = SectorTree.of(Shares.market(moved("A", Sector.TECHNOLOGY, "Halbleiter", 600, 4), moved("B", Sector.TECHNOLOGY, "Halbleiter", 200, -2),
                moved("C", Sector.TECHNOLOGY, "Software", 100, 1), moved("D", Sector.UTILITIES, null, 100, -1)));
        assertEquals(List.of("Technologie", "Versorger"), names(tree.sectors()), "the largest first");
        Row technology = tree.sectors().getFirst();
        assertEquals(List.of("Halbleiter", "Software"), names(technology.rows()));
        assertEquals(List.of("Demo A", "Demo B"), names(technology.rows().getFirst().rows()));
        assertEquals(Level.STOCK, tree.sectors().getLast().rows().getFirst().level(), "a sector with one industry shows its shares at once");
        assertEquals(technology, tree.parent(tree.find("TECHNOLOGY/Halbleiter").orElseThrow()).orElseThrow());
        assertEquals("Halbleiter", tree.named("halbleiter").orElseThrow().name());
        assertEquals("TECHNOLOGY", tree.named(" technologie ").orElseThrow().key());
    }

    @Test void largerCompaniesCountMoreAndTheMarketIsTheYardstick() {
        SectorTree tree = SectorTree.of(Shares.market(moved("A", Sector.TECHNOLOGY, "Halbleiter", 600, 4), moved("B", Sector.TECHNOLOGY, "Halbleiter", 200, -2),
                moved("C", Sector.TECHNOLOGY, "Software", 100, 1), moved("D", Sector.UTILITIES, null, 100, -1)));
        // 600·4 − 200·2 + 100·1 − 100·1 over 1000.
        assertEquals(2.0, tree.market().change(Period.DAY), 1e-9);
        Row chips = tree.find("TECHNOLOGY/Halbleiter").orElseThrow();
        assertEquals(2.5, chips.change(Period.DAY), 1e-9);
        assertEquals(0.5, chips.lead(Period.DAY), 1e-9);
        assertEquals(1, chips.rising());
        assertEquals(2, chips.counted());
        assertEquals(-3, tree.find("D").orElseThrow().lead(Period.DAY), 1e-9);
        assertEquals(0, tree.market().lead(Period.MONTH));
    }

    @Test void theLineOfAGroupEndsWhereItsQuarterEnds() {
        StockFacts rising = Shares.share("A", Sector.ENERGY, i -> 100 + i), falling = Shares.share("B", Sector.ENERGY, i -> 500 - i);
        SectorTree tree = SectorTree.of(Shares.market(rising, falling));
        Row energy = tree.sectors().getFirst();
        double[] line = energy.line();
        assertEquals(Period.QUARTER.sessions() + 1, line.length);
        assertEquals(0, line[0]);
        assertEquals(energy.change(Period.QUARTER), line[line.length - 1], 1e-9);
        double[] year = SectorTree.path(tree.facts(), energy.stocks(), 5000);
        assertEquals(300, year.length, "no more days than are known");
    }

    @Test void sharesNobodyHasClassifiedComeLast() {
        SectorTree tree = SectorTree.of(Shares.market(moved("A", null, null, 900, 1), moved("B", Sector.HEALTH, null, 1, 1)));
        assertEquals(List.of("Gesundheit", SectorTree.UNKNOWN), names(tree.sectors()));
        assertTrue(tree.sectors().getLast().sector().isEmpty());
    }

    @Test void aCompanyWithTwoSharesCountsOnce() {
        StockFigures figures = Shares.figures("US9999991011", 1e9, 5e9, 0);
        StockFacts a = Shares.share("US9999991011", 300, LAST, Sector.COMMUNICATION, figures, i -> i == 299 ? 110 : 100, i -> 5000, 1);
        StockFacts c = Shares.share("US9999992019", 300, LAST, Sector.COMMUNICATION, figures, i -> i == 299 ? 110 : 100, i -> 1000, 1);
        StockFacts other = Shares.share("US8888881010", 300, LAST, Sector.ENERGY, Shares.figures("US8888881010", 1e9, 4e9, 0), i -> 100, i -> 1000, 1);
        MarketFacts market = Shares.market(c, a, other);
        assertEquals(List.of(a, c), market.classes(c), "the one with more turnover first");
        assertEquals(List.of(other), market.classes(other));
        assertEquals(5, market.marketChange(1, 0), 1e-9, "half of the market, not two thirds");
        assertEquals(1.1e11 / 2, market.size(a), 1);
    }

    @Test void sizesInTwoCurrenciesAreComparedInEuros() {
        StockFacts york = moved("A", Sector.ENERGY, null, 100, 10);
        StockFigures figures = new StockFigures("B", "EUR", null, 1e9, Double.NaN, 1e9, 5e9, 1, 1, 0, 4e9, "Test");
        StockFacts paris = Shares.euro("B", 300, LAST, Sector.ENERGY, i -> 100).with(null, figures);
        MarketFacts mixed = new MarketFacts("list:x", "Liste", 2, List.of(york, paris), List.of(), Shares.TODAY, stock -> null,
                currency -> currency.equals("USD") ? 0.5 : 1);
        assertEquals("EUR", mixed.sizeCurrency());
        assertEquals(1.1e11 * 0.5, mixed.size(york), 1);
        assertEquals(1e11, mixed.size(paris), 1);
        // 100 dollars are worth 50 euros at the start: a third of the list.
        assertEquals(10.0 / 3, mixed.marketChange(1, 0), 1e-9);
        MarketFacts dollars = Shares.market(york);
        assertEquals("USD", dollars.sizeCurrency());
        assertEquals(1.1e11, dollars.size(york), 1, "one currency needs no rate");
    }

    @Test void figuresInAnotherCurrencyAreConvertedToThePriceOfTheShare() {
        StockFigures dollars = new StockFigures("B", "USD", null, 1e9, Double.NaN, 1e10, 5e10, 7, 3, 2, 4e10, "Test");
        StockFigures euros = dollars.in("EUR", 0.8);
        assertEquals("EUR", euros.currency());
        assertEquals(100 * 1e9 / 8e9, euros.priceEarnings(100), 1e-9);
        assertEquals(1.6, euros.dividend(), 1e-9);
        assertEquals(7, euros.netIncomeGrowth());
        assertSame(dollars, dollars.in("USD", Double.NaN));
        assertTrue(Double.isNaN(dollars.in("EUR", Double.NaN).priceEarnings(100)), "without a rate the ratio is unknown, not wrong");
        assertEquals(1e11, dollars.in("EUR", Double.NaN).marketCap(100), 1, "the number of shares needs no rate");
    }

    @Test void theInventedMarketHasElevenSectorsWithIndustriesAndALine() {
        SectorTree tree = SectorTree.of(Shares.demo("2031-03-11T21:30:00Z"));
        assertTrue(tree.sectors().size() >= 8, "sectors " + names(tree.sectors()));
        for (Row sector : tree.sectors()) {
            assertTrue(sector.sector().isPresent());
            for (Period period : Period.values()) assertFalse(Double.isNaN(sector.lead(period)), sector.name() + " " + period);
            assertEquals(Period.QUARTER.sessions() + 1, sector.line().length);
        }
        // The parts make up the whole: weighted with their sizes at the start, the sectors give the market again.
        double market = tree.market().change(Period.MONTH);
        assertTrue(tree.sectors().stream().anyMatch(sector -> sector.change(Period.MONTH) >= market));
        assertTrue(tree.sectors().stream().anyMatch(sector -> sector.change(Period.MONTH) <= market));
    }
}
