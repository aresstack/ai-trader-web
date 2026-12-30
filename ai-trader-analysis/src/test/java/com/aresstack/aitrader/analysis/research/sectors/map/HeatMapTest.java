package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Shares;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Cell;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap.Size;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Box;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Frames;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The market map without its window: how large the tiles are, what they stand for, where they lie and which colour they have. */
class HeatMapTest {
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);
    private static final Frames NONE = new Frames(0, 0, 0);

    private static StockFacts share(String isin, Sector sector, String industry, StockFigures figures, double percent, double volume) {
        return Shares.in(Shares.share(isin, 300, LAST, sector, figures, i -> i == 299 ? 100 + percent : 100, i -> volume, 1), industry);
    }

    private static StockFacts worth(String isin, Sector sector, String industry, double billions, double percent) {
        return share(isin, sector, industry, Shares.figures(isin, billions * 1e9 / (100 + percent), 1e9, 0), percent, billions);
    }

    private static final List<StockFacts> FIVE = List.of(
            worth("A", Sector.TECHNOLOGY, "Halbleiter", 600, -4), worth("B", Sector.TECHNOLOGY, "Halbleiter", 200, 0), worth("C", Sector.TECHNOLOGY, "Software", 100, 2),
            worth("D", Sector.FINANCIALS, "Banken", 60, 1.5), worth("E", Sector.FINANCIALS, "Banken", 40, 2));

    private static HeatMap map(List<StockFacts> stocks, Size size) {
        return HeatMap.of(SectorTree.of(Shares.market(stocks.toArray(StockFacts[]::new))), Period.DAY, size);
    }

    @Test void theAreaOfATileIsTheValueOfTheCompany() {
        HeatMapLayout layout = HeatMapLayout.of(map(FIVE, Size.VALUE), null, 1000, 600, NONE);
        double total = layout.tiles().stream().mapToDouble(box -> box.bounds().area()).sum();
        assertEquals(600_000, total, 1, "the tiles fill the map");
        assertEquals(0.6, layout.tileOf("A").orElseThrow().bounds().area() / total, 1e-6);
        assertEquals(0.2, layout.tileOf("B").orElseThrow().bounds().area() / total, 1e-6);
        assertEquals(0.04, layout.tileOf("E").orElseThrow().bounds().area() / total, 1e-6);
        for (Box a : layout.tiles()) {
            for (Box b : layout.tiles()) if (a != b) assertFalse(overlap(a.bounds(), b.bounds()), a.cell().key() + " overlaps " + b.cell().key());
        }
    }

    private static boolean overlap(Rect a, Rect b) {
        double wide = Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
        double high = Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
        return wide > 1e-6 && high > 1e-6;
    }

    @Test void equalTilesCountEveryCompanyTheSame() {
        HeatMap map = map(FIVE, Size.EQUAL);
        assertTrue(map.tiles().stream().allMatch(tile -> tile.weight() == 1));
        assertEquals(3, map.frame("TECHNOLOGY").orElseThrow().weight());
    }

    @Test void aCompanyOfUnknownValueIsAsLargeAsItsTurnoverSuggests() {
        List<StockFacts> stocks = List.of(worth("A", Sector.TECHNOLOGY, "Halbleiter", 600, 0), worth("B", Sector.TECHNOLOGY, "Halbleiter", 200, 0),
                worth("D", Sector.FINANCIALS, "Banken", 60, 0), share("F", Sector.FINANCIALS, "Banken", null, 0, 30));
        HeatMap map = map(stocks, Size.VALUE);
        Cell guessed = map.tile("F").orElseThrow();
        assertTrue(guessed.estimated());
        assertFalse(map.tile("A").orElseThrow().estimated());
        // Every known company here is worth one billion for each share it trades a day.
        assertEquals(30e9, guessed.weight(), 1e6);
        assertTrue(HeatMap.valuesKnown(map.tree().facts()), "three of four are enough");
        MarketFacts mostlyUnknown = Shares.market(stocks.getFirst(), stocks.getLast(), share("G", Sector.FINANCIALS, "Banken", null, 0, 30));
        assertFalse(HeatMap.valuesKnown(mostlyUnknown));
        assertEquals(1, HeatMap.knownValues(mostlyUnknown));
        assertTrue(HeatMap.turnoverKnown(mostlyUnknown));
    }

    @Test void aShareWithoutAnyNumberStillHasATile() {
        StockFacts silent = share("S", Sector.FINANCIALS, "Banken", null, 0, 0);
        HeatMap map = map(List.of(worth("A", Sector.TECHNOLOGY, "Halbleiter", 600, 0), worth("B", Sector.TECHNOLOGY, "Halbleiter", 200, 0), silent), Size.VALUE);
        Cell tile = map.tile("S").orElseThrow();
        assertTrue(tile.weight() > 0 && tile.weight() < 200e9);
    }

    @Test void twoClassesOfOneCompanyShareATile() {
        StockFigures figures = Shares.figures("US9999991011", 1e9, 5e9, 0);
        StockFacts a = share("US9999991011", Sector.COMMUNICATION, "Internet", figures, 1, 5000), c = share("US9999992019", Sector.COMMUNICATION, "Internet", figures, 1.2, 1000);
        HeatMap map = map(List.of(c, a, worth("A", Sector.TECHNOLOGY, "Halbleiter", 101, 0)), Size.VALUE);
        assertEquals(2, map.tiles().size());
        Cell tile = map.tile("US9999992019").orElseThrow();
        assertEquals("US9999991011", tile.key(), "the class that is traded more stands on it");
        assertEquals(1, tile.change(), 1e-9);
        assertEquals(1.011e11, tile.weight(), 1e8, "the company counts once");
    }

    @Test void aZoomShowsOneSectorOrIndustryInTheWholeArea() {
        HeatMap map = map(FIVE, Size.VALUE);
        HeatMapLayout sector = HeatMapLayout.of(map, "TECHNOLOGY", 900, 500, new Frames(20, 14, 4));
        assertEquals(List.of("A", "B", "C"), sector.tiles().stream().map(box -> box.cell().key()).sorted().toList());
        Box chips = sector.boxes().stream().filter(Box::frame).findFirst().orElseThrow();
        assertEquals("Halbleiter", chips.cell().name());
        assertTrue(sector.captionAt(chips.caption().x() + 3, chips.caption().y() + 3).isPresent());
        assertEquals("B", sector.tileAt(center(sector.tileOf("B").orElseThrow().bounds())[0], center(sector.tileOf("B").orElseThrow().bounds())[1]).orElseThrow().cell().key());
        HeatMapLayout industry = HeatMapLayout.of(map, "TECHNOLOGY/Halbleiter", 900, 500, new Frames(20, 14, 4));
        assertEquals(2, industry.tiles().size());
        assertEquals(5, HeatMapLayout.of(map, "gone", 900, 500, NONE).tiles().size(), "a sector that is not there shows all");
    }

    private static double[] center(Rect r) {
        return new double[] {r.x() + r.width() / 2, r.y() + r.height() / 2};
    }

    @Test void coloursAreSymmetricAndTellUnknownFromZero() {
        for (boolean dark : new boolean[] {true, false}) {
            for (ColorScale.Palette palette : ColorScale.Palette.values()) {
                ColorScale scale = ColorScale.of(palette, Period.DAY, dark);
                assertEquals(scale.color(-3), scale.color(-20), "full from three percent on");
                assertEquals(scale.color(3), scale.color(9));
                assertNotEquals(scale.color(0), scale.color(Double.NaN));
                assertNotEquals(scale.color(1), scale.color(-1));
                assertEquals(5, scale.legend(5).size());
                assertEquals(scale.color(0), scale.legend(5).get(2).color());
            }
        }
        assertTrue(ColorScale.bright(ColorScale.of(ColorScale.Palette.RED_GREEN, Period.DAY, false).color(0)), "black letters on the light grey");
        assertFalse(ColorScale.bright(ColorScale.of(ColorScale.Palette.RED_GREEN, Period.DAY, true).color(0)));
        assertTrue(ColorScale.of(ColorScale.Palette.RED_GREEN, Period.QUARTER, true).max() > ColorScale.of(ColorScale.Palette.RED_GREEN, Period.DAY, true).max());
    }
}
