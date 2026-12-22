package com.aresstack.aitrader.analysis.research.sectors.map;

import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout.Zoom;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap.Rect;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The market map model and its layout, on synthetic data only (acceptance T08, model part). */
class HeatMapTest {
    private static final LocalDate SESSION = LocalDate.of(2026, 12, 21);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    private static SectorStock stock(String symbol, String sector, String industry, String cap, String percent, String company) {
        return new SectorStock(symbol, "Test " + symbol, null, sector, industry, company, cap == null ? null : new BigDecimal(cap), "USD",
                percent == null ? Map.of() : Map.of(ReturnPeriod.DAY, PeriodReturn.price(percent, SESSION)));
    }

    private static SectorBoard board(List<SectorStock> stocks) {
        return new SectorBoard("test", "Testuniversum", "Test", "Fixture", Instant.EPOCH, true, null, null, Map.of(), List.of(), stocks);
    }

    private static HeatMap map(List<SectorStock> stocks, ScreenerHits hits, UpcomingEvents events) {
        return HeatMap.build(board(stocks), ReturnPeriod.DAY, hits, events, TODAY);
    }

    private static final List<SectorStock> STOCKS = List.of(
            stock("TESTA", "Technik", "Chips", "600", "-4.0", null),
            stock("TESTB", "Technik", "Chips", "200", "0", null),
            stock("TESTC", "Technik", "Software", "100", null, null),
            stock("TESTD", "Finanzen", "Banken", "100", "1.5", null),
            stock("TESTE", "Finanzen", "Banken", null, "2.0", null));

    @Test void areasAreProportionalToCapitalisation() {
        HeatMap map = map(STOCKS, ScreenerHits.none(), UpcomingEvents.none());
        HeatMapLayout layout = HeatMapLayout.of(map, Zoom.ALL, 1000, 600, 0, 0);
        double total = layout.tiles().stream().mapToDouble(box -> box.bounds().area()).sum();
        assertEquals(600_000, total, 1, "the tiles fill the map");
        assertEquals(0.6, layout.tileOf("TESTA").orElseThrow().bounds().area() / total, 1e-9);
        assertEquals(0.2, layout.tileOf("TESTB").orElseThrow().bounds().area() / total, 1e-9);
        assertEquals(0.1, layout.tileOf("TESTD").orElseThrow().bounds().area() / total, 1e-9);
        for (HeatMapLayout.Box a : layout.tiles()) {
            for (HeatMapLayout.Box b : layout.tiles()) {
                if (a != b) assertFalse(overlap(a.bounds(), b.bounds()), a.cell().key() + " overlaps " + b.cell().key());
            }
        }
    }

    @Test void t08_missingReturnIsNotZero() {
        HeatMap map = map(STOCKS, ScreenerHits.none(), UpcomingEvents.none());
        HeatMap.Cell zero = map.stock("TESTB").orElseThrow();
        HeatMap.Cell missing = map.stock("TESTC").orElseThrow();
        assertFalse(zero.missingReturn());
        assertEquals(0, zero.returnPercent().signum());
        assertTrue(missing.missingReturn());
        ColorScale scale = ColorScale.of(ColorScale.Palette.RED_GREEN, ReturnPeriod.DAY);
        assertNotEquals(scale.color(zero.returnPercent()), scale.color(missing.returnPercent()), "own colour for missing");
        assertEquals(ColorScale.MISSING, scale.color(null));
        for (ColorScale.Palette palette : ColorScale.Palette.values()) {
            ColorScale each = ColorScale.of(palette, ReturnPeriod.DAY);
            assertTrue(each.legend().stream().noneMatch(step -> step.color() == ColorScale.MISSING), "grey is reserved for missing");
        }
    }

    @Test void missingCapitalisationIsListedApartAndCoverageIsNamed() {
        HeatMap map = map(STOCKS, ScreenerHits.none(), UpcomingEvents.none());
        assertEquals(List.of("TESTE"), map.unplaced().stream().map(HeatMap.Unplaced::symbol).toList());
        assertEquals("Marktkapitalisierung fehlt", map.unplaced().getFirst().reason());
        assertTrue(map.stock("TESTE").isEmpty(), "no invented area");
        assertEquals(new HeatMap.Coverage(5, 4, 3), map.coverage());
        assertEquals("4 von 5 Werten auf der Karte, 3 mit Rendite", map.coverage().text());
    }

    @Test void withoutAnyCapitalisationAllStocksAreShownEquallyLargeAndTheMapSaysSo() {
        HeatMap map = map(List.of(stock("TESTA", "Technik", null, null, "-4.0", null), stock("TESTB", "Technik", null, null, null, null),
                stock("TESTC", "Finanzen", null, null, "1.0", null)), ScreenerHits.none(), UpcomingEvents.none());
        assertTrue(map.equalAreas());
        assertTrue(map.unplaced().isEmpty());
        assertEquals(new HeatMap.Coverage(3, 3, 2), map.coverage());
        assertEquals(1.0, map.stock("TESTA").orElseThrow().weight());
        assertTrue(map.stock("TESTB").orElseThrow().missingReturn());
    }

    @Test void shareClassesOfOneCompanyShareOneTile() {
        List<SectorStock> stocks = List.of(
                stock("TESTA", "Technik", "Chips", "600", "-1.0", "TESTCO"),
                stock("TESTAB", "Technik", "Chips", "600", "-1.2", "TESTCO"),
                stock("TESTB", "Technik", "Chips", "400", "0.5", null));
        HeatMap map = map(stocks, ScreenerHits.of("Test", Set.of("TESTAB")), UpcomingEvents.none());
        HeatMap.Cell company = map.stock("TESTAB").orElseThrow();
        assertEquals(List.of("TESTA", "TESTAB"), company.symbols());
        assertSame(company, map.stock("TESTA").orElseThrow());
        assertTrue(company.hit(), "a hit on any class marks the tile");
        assertEquals(1000, map.sector("Technik").orElseThrow().weight(), 1e-9, "the company's capitalisation counts once");
        assertEquals(3, map.coverage().placed());
    }

    @Test void colourScaleIsSymmetricAroundZero() {
        ColorScale scale = new ColorScale(ColorScale.Palette.RED_GREEN, 3);
        assertEquals(0x3B4252, scale.color(BigDecimal.ZERO));
        assertEquals(scale.color(new BigDecimal("-3")), scale.color(new BigDecimal("-30")), "saturates at the limit");
        assertEquals(0xD63C46, scale.color(new BigDecimal("-3")));
        assertEquals(0x2FA862, scale.color(new BigDecimal("3")));
        List<ColorScale.Step> legend = scale.legend();
        assertEquals(7, legend.size());
        assertEquals(-3, legend.getFirst().percent(), 1e-9);
        assertEquals(0, legend.get(3).percent(), 1e-9);
        assertEquals(3, legend.getLast().percent(), 1e-9);
        assertNotEquals(scale.color(new BigDecimal("1")), new ColorScale(ColorScale.Palette.ORANGE_BLUE, 3).color(new BigDecimal("1")));
    }

    @Test void hitsAndEventsMarkTilesWhileTheRestStaysVisible() {
        UpcomingEvents events = (symbol, from) -> symbol.equals("TESTD")
                ? Optional.of(new UpcomingEvents.Event(TODAY.plusDays(1), "Quartalszahlen", "vorbörslich")) : Optional.empty();
        HeatMap map = map(STOCKS, ScreenerHits.of("Test", Set.of("TESTA")), events);
        assertTrue(map.stock("TESTA").orElseThrow().hit());
        assertFalse(map.stock("TESTB").orElseThrow().hit());
        assertEquals("Quartalszahlen", map.stock("TESTD").orElseThrow().event().label());
        assertEquals(4, map.leaves().size(), "the rest of the market stays on the map");
        assertTrue(map.sector("Technik").orElseThrow().hit(), "frames know they hold a hit");
    }

    @Test void tileKnowsItsGapToTheIndustry() {
        HeatMap map = map(STOCKS, ScreenerHits.none(), UpcomingEvents.none());
        // Chips computed from members: (600 * -4 + 200 * 0) / 800 = -3
        assertEquals(0, new BigDecimal("-1").compareTo(map.stock("TESTA").orElseThrow().gap().points().orElseThrow()));
        assertTrue(map.stock("TESTC").orElseThrow().gap().points().isEmpty());
    }

    @Test void zoomShowsOneIndustryAndGoesBackLevelByLevel() {
        HeatMap map = map(STOCKS, ScreenerHits.none(), UpcomingEvents.none());
        HeatMapLayout all = HeatMapLayout.of(map, Zoom.ALL, 1000, 600, 16, 2);
        HeatMapLayout.Box caption = all.boxes().stream().filter(box -> box.cell().key().equals("Chips")).findFirst().orElseThrow();
        assertFalse(caption.caption().area() <= 0, "industries carry a caption band to click");
        Rect band = caption.caption();
        assertEquals("Chips", all.captionAt(band.x() + 1, band.y() + 1).orElseThrow().cell().key());

        Zoom zoom = new Zoom("Technik", "Chips");
        HeatMapLayout zoomed = HeatMapLayout.of(map, zoom, 1000, 600, 16, 2);
        assertEquals(List.of("TESTA", "TESTB"), zoomed.tiles().stream().map(box -> box.cell().key()).toList());
        assertEquals(new Zoom("Technik", null), zoom.out());
        assertEquals(Zoom.ALL, zoom.out().out());
        HeatMapLayout.Box tile = zoomed.tileOf("TESTB").orElseThrow();
        Rect bounds = tile.bounds();
        assertEquals("TESTB", zoomed.tileAt(bounds.x() + bounds.width() / 2, bounds.y() + bounds.height() / 2).orElseThrow().cell().key());
    }

    @Test void aggregatesOnlyGiveAnIndustryMapWithoutInventedStocks() {
        Map<ReturnPeriod, PeriodReturn> down = Map.of(ReturnPeriod.DAY, PeriodReturn.price("-0.5", SESSION));
        SectorBoard board = new SectorBoard("us", "USA", "Test", "Fixture", Instant.EPOCH, true, "US-Gesamtmarkt", null, Map.of(), List.of(
                new SectorGroup(GroupLevel.SECTOR, "Technik", null, down, new BigDecimal("900"), 3),
                new SectorGroup(GroupLevel.INDUSTRY, "Chips", "Technik", down, new BigDecimal("600"), 2),
                new SectorGroup(GroupLevel.INDUSTRY, "Software", "Technik", Map.of(), new BigDecimal("300"), 1)), List.of());
        HeatMap map = HeatMap.build(board, ReturnPeriod.DAY, ScreenerHits.none(), UpcomingEvents.none(), TODAY);
        assertTrue(map.aggregatesOnly());
        assertFalse(map.equalAreas());
        assertTrue(map.leaves().stream().noneMatch(cell -> cell.kind() == HeatMap.Kind.STOCK));
        assertEquals(List.of("Chips", "Software"), map.leaves().stream().map(HeatMap.Cell::key).toList());
        assertTrue(map.industry("Software").orElseThrow().missingReturn());

        SectorBoard withoutCaps = new SectorBoard("us", "USA", "Test", "Fixture", Instant.EPOCH, true, null, null, Map.of(), List.of(
                new SectorGroup(GroupLevel.SECTOR, "Technik", null, down, null, null),
                new SectorGroup(GroupLevel.SECTOR, "Finanzen", null, down, new BigDecimal("5"), null)), List.of());
        assertTrue(HeatMap.build(withoutCaps, ReturnPeriod.DAY, ScreenerHits.none(), UpcomingEvents.none(), TODAY).equalAreas());
    }

    @Test void squarifyKeepsTilesReasonablySquare() {
        List<Rect> rects = Treemap.squarify(List.of(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0), new Rect(0, 0, 600, 400));
        assertEquals(240_000, rects.stream().mapToDouble(Rect::area).sum(), 1e-6);
        for (Rect rect : rects) {
            double ratio = Math.max(rect.width() / rect.height(), rect.height() / rect.width());
            assertTrue(ratio < 4.1, "aspect ratio " + ratio);
        }
        assertEquals(Rect.EMPTY, Treemap.squarify(List.of(1.0, 0.0), new Rect(0, 0, 10, 10)).get(1));
    }

    private static boolean overlap(Rect a, Rect b) {
        double epsilon = 1e-6;
        return a.x() + epsilon < b.x() + b.width() && b.x() + epsilon < a.x() + a.width()
                && a.y() + epsilon < b.y() + b.height() && b.y() + epsilon < a.y() + a.height();
    }
}
