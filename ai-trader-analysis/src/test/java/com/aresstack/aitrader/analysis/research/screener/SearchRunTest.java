package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a search finds, what it says about it, and what it does when something is not known. */
class SearchRunTest {
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);

    private static StockSearch search(String... conditions) {
        return new StockSearch("own", "Eigene", "", Arrays.stream(conditions).map(ConditionText::read).toList(), Operand.of(Measure.CHANGE), false);
    }

    private static StockFacts moved(String isin, Sector sector, double percent) {
        return Shares.share(isin, sector, i -> i == 299 ? 100 * (1 + percent / 100) : 100);
    }

    private static List<String> names(List<Hit> hits) {
        return hits.stream().map(hit -> hit.stock().isin()).toList();
    }

    @Test void theLargestLosersComeFirstWithTheirSectorBesideThem() {
        MarketFacts market = Shares.market(moved("A", Sector.ENERGY, -5), moved("B", Sector.ENERGY, -8), moved("C", Sector.ENERGY, 1),
                moved("D", Sector.HEALTH, -3.9));
        SearchResult result = SearchRun.run(ReadySearches.FALLEN, market);
        assertEquals(List.of("B", "A"), names(result.hits()));
        assertEquals("Um 8 % gefallen, Branche −4 %", result.hits().getFirst().reason());
        assertTrue(result.hits().getFirst().fresh(), "it had not fallen the day before");
        assertEquals(4, result.assessed());
        assertEquals(LAST, result.session());
    }

    @Test void withoutAHitTheNearestSharesSayWhatIsMissing() {
        SearchResult result = SearchRun.run(ReadySearches.FALLEN, Shares.market(moved("A", null, -3), moved("B", null, -1), moved("C", null, 2)));
        assertTrue(result.hits().isEmpty());
        assertEquals(List.of("A", "B", "C"), names(result.nearest()));
        assertEquals("Veränderung am Tag −3 %, gesucht: höchstens −4 %", result.nearest().getFirst().reason());
    }

    @Test void whatIsUnknownIsNeitherAHitNorAMiss() {
        StockFacts known = Shares.share("A", 300, LAST, null, Shares.figures("A", 1e9, 5e9, 6), i -> 100, i -> 1000, 1);
        SearchResult result = SearchRun.run(ReadySearches.DIVIDEND, Shares.market(known, moved("B", null, 0)));
        assertEquals(List.of("A"), names(result.hits()));
        assertEquals(1, result.assessed(), "nobody knows what B pays");
        assertEquals(2, result.members());
        assertTrue(result.hits().getFirst().reason().startsWith("6 % Dividende im Jahr, KGV 20"), result.hits().getFirst().reason());
    }

    @Test void freshMeansItWasNoHitADayEarlier() {
        StockFacts since = Shares.share("A", null, i -> i >= 298 ? 100 - (i - 297) * 5 : 100);
        StockFacts today = Shares.share("B", null, i -> i == 299 ? 94 : 100);
        SearchResult result = SearchRun.run(ReadySearches.FALLEN, Shares.market(since, today));
        assertEquals(2, result.hits().size());
        assertFalse(result.hit("A").orElseThrow().fresh());
        assertTrue(result.hit("B").orElseThrow().fresh());
        assertEquals(1, result.freshHits());
    }

    @Test void aPullbackNeedsTheRiseBeforeIt() {
        // Half a percent up every day for a year and a half, then eight days down.
        StockFacts dip = Shares.share("A", null, i -> i < 292 ? 100 * Math.pow(1.004, i) : 100 * Math.pow(1.004, 291) * (1 - (i - 291) * 0.01));
        StockFacts fall = Shares.share("B", null, i -> 300 - i * 0.6);
        SearchResult result = SearchRun.run(ReadySearches.PULLBACK, Shares.market(dip, fall));
        assertEquals(List.of("A"), names(result.hits()));
        assertTrue(result.hits().getFirst().reason().matches("8 % unter dem Hoch vom 26\\.2\\., der Trend steigt weiter, RSI \\d+"), result.hits().getFirst().reason());
    }

    @Test void crossingsAreFoundOnTheirDayAndForgottenAfterwards() {
        // Falls, then turns: the short average crosses the long one from below.
        StockFacts turn = Shares.share("A", null, i -> i < 285 ? 200 - i * 0.2 : 143 + (i - 285) * 3);
        MarketFacts market = Shares.market(turn);
        SearchResult within = SearchRun.run(search("sma(5) crosses above sma(20) within 15"), market);
        assertEquals(1, within.hits().size());
        assertTrue(within.hits().getFirst().reason().matches("5-Tage-Linie kreuzte die 20-Tage-Linie am \\d+\\.\\d+\\. nach oben"), within.hits().getFirst().reason());
        assertEquals(0, SearchRun.run(search("sma(5) crosses above sma(20) within 1"), market).hits().size());
        assertEquals(0, SearchRun.run(search("sma(5) crosses below sma(20) within 15"), market).hits().size());
    }

    @Test void ownConditionsAreExplainedWithTheRealNumbers() {
        StockFacts share = Shares.share("A", 300, LAST, Sector.HEALTH, Shares.figures("A", 1e9, 1e10, 2), i -> 100 + i * 0.1, i -> 1000, 1);
        SearchResult result = SearchRun.run(search("pe <= 15", "price >= sma(200)", "sector: Gesundheit"), Shares.market(share));
        assertEquals("KGV 13, Kurs 8,3 % über der 200-Tage-Linie, Gesundheit", result.hits().getFirst().reason());
    }

    @Test void aMarketWhereAFewSharesAlreadyHaveTodayIsSeenOnYesterday() {
        StockFacts ahead = Shares.share("A", 301, LAST.plusDays(1), null, null, i -> i == 300 ? 50 : i == 299 ? 95 : 100, i -> 1000, 1);
        StockFacts behind = Shares.share("D", 298, LAST.minusDays(4), null, null, i -> 100, i -> 1000, 1);
        MarketFacts market = Shares.market(ahead, moved("B", null, 0), moved("C", null, 0), behind);
        assertEquals(LAST, market.session());
        assertEquals(-5, market.value(ahead, Measure.CHANGE, 0), 1e-9, "today's bar of one share does not count yet");
        assertFalse(market.current(behind), "a share without the day is not searched");
        assertEquals(3, SearchRun.run(ReadySearches.FALLEN, market).assessed());
    }

    @Test void theVolumeOfARunningDayIsReadAgainstTheTimeOfDay() {
        double halfPast = VolumeCurve.US.share(30);
        StockFacts running = Shares.share("A", 300, LAST, null, null, i -> 100, i -> i == 299 ? 450 : 1000, halfPast);
        MarketFacts market = Shares.market(running);
        assertEquals(3, market.value(running, Measure.VOLUME_RATIO, 0), 1e-6, "450 pieces in the first half hour are three times the usual 150");
        assertEquals(1, market.value(running, Measure.VOLUME_RATIO, 1), 1e-6);
        assertTrue(Double.isNaN(VolumeCurve.US.share(5)));
        assertEquals(1, VolumeCurve.EUROPE.share(600));
        double before = 0;
        for (int minute = 15; minute <= 520; minute++) {
            assertTrue(VolumeCurve.EUROPE.share(minute) >= before);
            before = VolumeCurve.EUROPE.share(minute);
        }
    }

    @Test void sectorsAreComparedWithTheirNeighboursToo() {
        StockFacts bank = moved("A", Sector.FINANCIALS, -2);
        List<StockFacts> neighbours = List.of(moved("B", Sector.FINANCIALS, 1), moved("C", Sector.FINANCIALS, 4));
        MarketFacts alone = Shares.market(bank);
        assertTrue(Double.isNaN(alone.value(bank, Measure.AGAINST_SECTOR, 0)), "one share is no sector");
        MarketFacts wide = new MarketFacts("test", "Test", 1, List.of(bank), neighbours, Shares.TODAY, stock -> null);
        assertEquals(-3, wide.value(bank, Measure.AGAINST_SECTOR, 0), 1e-9);
        assertEquals(3, wide.peers(bank).size());
        assertEquals(1, wide.stocks().size(), "neighbours are not searched");
    }

    @Test void aMixedListKeepsTheDaysOfBothMarketsApart() {
        StockFacts york = moved("A", Sector.ENERGY, -6), london = Shares.euro("B", 301, LAST.plusDays(1), Sector.ENERGY, i -> i == 300 ? 95 : 100);
        StockFacts paris = Shares.euro("C", 301, LAST.plusDays(1), Sector.ENERGY, i -> 100);
        MarketFacts mixed = Shares.market(york, london, paris);
        assertTrue(mixed.current(york) && mixed.current(london), "New York has not opened yet, Europe has");
        assertEquals(List.of("A", "B"), names(SearchRun.run(ReadySearches.FALLEN, mixed).hits()));
        assertEquals(2, mixed.peers(london).size(), "compared with the energy shares at home");
    }

    @Test void largeCompaniesCountMoreWhenTheirSizeIsKnown() {
        StockFacts large = Shares.share("A", 300, LAST, null, Shares.figures("A", 9e9, 1e9, 0), i -> i == 299 ? 110 : 100, i -> 1000, 1);
        StockFacts small = Shares.share("B", 300, LAST, null, Shares.figures("B", 1e9, 1e9, 0), i -> i == 299 ? 90 : 100, i -> 1000, 1);
        assertEquals(8, Shares.market(large, small).marketChange(1, 0), 1e-9);
        assertEquals(0, Shares.market(moved("C", null, 10), moved("D", null, -10)).marketChange(1, 0), 1e-9, "unknown sizes: one share, one vote");
    }
}
