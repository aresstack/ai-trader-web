package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.RelativePerformance.Comparison;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Acceptance T01 and T02 of the sector comparison, on synthetic data only. */
class SectorComparisonTest {
    private static final LocalDate SESSION = LocalDate.of(2026, 12, 21);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    private static PeriodReturn day(String percent) {
        return PeriodReturn.price(percent, SESSION);
    }

    private static SectorStock stock(String symbol, String industry, String percent) {
        return new SectorStock(symbol, "Test " + symbol, null, "Testsektor", industry, null, new BigDecimal("1000000000"), "USD",
                percent == null ? Map.of() : Map.of(ReturnPeriod.DAY, day(percent)));
    }

    private static SectorBoard board(List<SectorGroup> groups, List<SectorStock> stocks) {
        return new SectorBoard("test", "Testuniversum", "Testklassifikation", "Fixture", Instant.parse("2026-12-21T22:00:00Z"),
                true, "Testuniversum", "Testindex", Map.of(ReturnPeriod.DAY, day("0.2")), groups, stocks);
    }

    private static SectorGroup industry(String name, String percent) {
        return new SectorGroup(GroupLevel.INDUSTRY, name, "Testsektor", Map.of(ReturnPeriod.DAY, day(percent)), null, null);
    }

    // ------------------------------------------------------------------------------------ T01

    @Test void t01_stockBehindItsIndustryByThreeAndAHalfPoints() {
        SectorBoard board = board(List.of(industry("Testchips", "-0.5")), List.of(stock("TESTA", "Testchips", "-4.0")));
        SectorComparison.StockView view = SectorComparison.stock(board, "TESTA", ReturnPeriod.DAY).orElseThrow();
        assertEquals(0, new BigDecimal("-3.5").compareTo(view.vsIndustry().points().orElseThrow()));
        assertEquals("−3,5 PP", SectorText.points(view.vsIndustry().points().orElseThrow()));
        assertEquals(SectorComparison.NewsHint.COMPANY, view.hint(), "a clear lag offers company news");
        assertEquals(0, new BigDecimal("-4.2").compareTo(view.vsBenchmark().points().orElseThrow()));
    }

    @Test void t01_sameStockAheadOfAWeakIndustryByHalfAPoint() {
        SectorBoard board = board(List.of(industry("Testchips", "-4.5")), List.of(stock("TESTA", "Testchips", "-4.0")));
        SectorComparison.StockView view = SectorComparison.stock(board, "TESTA", ReturnPeriod.DAY).orElseThrow();
        assertEquals(0, new BigDecimal("0.5").compareTo(view.vsIndustry().points().orElseThrow()));
        assertEquals("+0,5 PP", SectorText.points(view.vsIndustry().points().orElseThrow()));
        assertEquals(SectorComparison.NewsHint.COMPANY_AND_INDUSTRY, view.hint(), "a weak industry offers industry news too");
    }

    @Test void t01_differentSessionsPreventTheComparison() {
        PeriodReturn friday = PeriodReturn.price("-0.5", SESSION.minusDays(3));
        Comparison comparison = RelativePerformance.compare(day("-4.0"), friday);
        assertTrue(comparison.points().isEmpty(), "no number across sessions");
        assertTrue(comparison.reason().contains("Verschiedene Sitzungen"), comparison.reason());

        SectorBoard board = board(List.of(new SectorGroup(GroupLevel.INDUSTRY, "Testchips", "Testsektor",
                Map.of(ReturnPeriod.DAY, friday), null, null)), List.of(stock("TESTA", "Testchips", "-4.0")));
        SectorComparison.StockView view = SectorComparison.stock(board, "TESTA", ReturnPeriod.DAY).orElseThrow();
        assertTrue(view.vsIndustry().points().isEmpty());
        assertEquals(SectorComparison.NewsHint.NONE, view.hint(), "no hint without a comparison");
    }

    @Test void comparisonNeedsSameWindowBasisAndCurrency() {
        PeriodReturn base = day("-1.0");
        assertTrue(RelativePerformance.compare(base, new PeriodReturn(BigDecimal.ONE, SESSION, null, ReturnBasis.TOTAL, "USD"))
                .reason().contains("Renditebasis"));
        assertTrue(RelativePerformance.compare(base, new PeriodReturn(BigDecimal.ONE, SESSION, null, ReturnBasis.PRICE, "EUR"))
                .reason().contains("Währungen"));
        assertTrue(RelativePerformance.compare(base, new PeriodReturn(BigDecimal.ONE, SESSION, SESSION.minusDays(7), ReturnBasis.PRICE, "USD"))
                .reason().contains("Zeitfenster"));
        assertTrue(RelativePerformance.compare(base, new PeriodReturn(BigDecimal.ONE, null, null, ReturnBasis.PRICE, "USD"))
                .reason().contains("Sitzung unbekannt"));
        assertEquals("Vergleichsrendite fehlt", RelativePerformance.compare(base, null).reason());
        assertEquals("Rendite fehlt", RelativePerformance.compare(null, base).reason());
    }

    // ------------------------------------------------------------------------------------ T02

    /** Ten available members, three of them falling; the screener only shows two of the losers. */
    @Test void withoutCapitalisationTheGroupReturnIsThePlainMeanAndSaysSo() {
        List<SectorStock> stocks = List.of(bare("TESTA", "-3.0"), bare("TESTB", "1.0"), bare("TESTC", null));
        GroupReference reference = GroupReference.of(board(List.of(), stocks), GroupLevel.SECTOR, "Testsektor", ReturnPeriod.DAY);
        assertEquals(GroupReference.Origin.EQUAL_WEIGHTED, reference.origin());
        assertEquals(0, new BigDecimal("-1.0").compareTo(reference.value().percent()), "the member without a return is not counted as 0 %");
    }

    private static SectorStock bare(String symbol, String percent) {
        return new SectorStock(symbol, "Test " + symbol, null, "Testsektor", null, null, null, null,
                percent == null ? Map.of() : Map.of(ReturnPeriod.DAY, day(percent)));
    }

    private static SectorBoard tenMembers() {
        List<SectorStock> stocks = new ArrayList<>();
        String[] returns = {"-4.0", "-2.5", "-0.3", "0.0", "0.4", "0.8", "1.1", "1.5", "2.0", "3.2"};
        for (int i = 0; i < returns.length; i++) stocks.add(stock("TEST" + i, "Testchips", returns[i]));
        return board(List.of(industry("Testchips", "0.1")), stocks);
    }

    @Test void t02_threeOfTenFallingIsThirtyPercentWhateverTheScreenerShows() {
        SectorBoard board = tenMembers();
        ScreenerHits twoLosers = ScreenerHits.of("Testprofil", Set.of("TEST0", "TEST1"));
        SectorComparison.GroupRow row = SectorComparison.groups(board, GroupLevel.INDUSTRY, ReturnPeriod.DAY, twoLosers).getFirst();
        assertEquals(3, row.breadth().falling(), "counter");
        assertEquals(10, row.breadth().comparable(), "denominator");
        assertEquals(10, row.breadth().members());
        assertEquals(0, new BigDecimal("30").compareTo(row.breadth().fallingShare().orElseThrow()));
        assertEquals("30 %", SectorText.share(row.breadth().fallingShare().orElseThrow()));
        assertEquals(0, new BigDecimal("100").compareTo(row.breadth().coverage().orElseThrow()));
        assertEquals(2, row.hits(), "hits are marked");

        List<SectorComparison.MemberRow> members = SectorComparison.members(board, GroupLevel.INDUSTRY, "Testchips",
                ReturnPeriod.DAY, twoLosers, UpcomingEvents.none(), TODAY);
        assertEquals(10, members.size(), "all members are listed, not only the hits");
        assertEquals(2, members.stream().filter(SectorComparison.MemberRow::hit).count());
    }

    @Test void breadthCountsOnlyComparableMembersAndNamesTheCoverage() {
        List<SectorStock> stocks = new ArrayList<>(tenMembers().stocks());
        stocks.add(stock("TESTX", "Testchips", null));
        stocks.add(new SectorStock("TESTY", "Test Y", null, "Testsektor", "Testchips", null, null, null,
                Map.of(ReturnPeriod.DAY, PeriodReturn.price("-9.0", SESSION.minusDays(1)))));
        Breadth breadth = Breadth.of(stocks, ReturnPeriod.DAY);
        assertEquals(3, breadth.falling(), "the stale loser is not counted");
        assertEquals(10, breadth.comparable());
        assertEquals(12, breadth.members());
        assertEquals("83,3 %", SectorText.share(breadth.coverage().orElseThrow()));
    }

    @Test void breadthStaysOpenWithoutMemberData() {
        SectorBoard board = board(List.of(industry("Testchips", "-0.5")), List.of());
        SectorComparison.GroupRow row = SectorComparison.groups(board, GroupLevel.INDUSTRY, ReturnPeriod.DAY, ScreenerHits.none()).getFirst();
        assertTrue(row.breadth().fallingShare().isEmpty());
        assertTrue(row.breadth().medianReturn().isEmpty());
        assertEquals(GroupReference.Origin.DELIVERED, row.reference().origin());
    }

    @Test void medianOfTheOthersLeavesTheSelectedStockOut() {
        SectorBoard board = tenMembers();
        SectorComparison.StockView view = SectorComparison.stock(board, "TEST0", ReturnPeriod.DAY).orElseThrow();
        assertEquals(0, new BigDecimal("0.6").compareTo(view.breadth().median()), "median of all ten");
        assertEquals(9, view.others().comparable());
        assertEquals(0, new BigDecimal("0.8").compareTo(view.others().median()), "median of the other nine");
        assertEquals(0, new BigDecimal("-4.8").compareTo(view.vsOthersMedian().orElseThrow()));
        assertEquals(GroupReference.Origin.DELIVERED, view.industry().origin(), "kept apart from the delivered group return");
    }

    @Test void groupReturnIsComputedAndLabelledWhenTheSourceDeliversNone() {
        List<SectorStock> stocks = List.of(
                new SectorStock("TESTA", null, null, "Testsektor", "Testchips", null, new BigDecimal("3000"), "USD", Map.of(ReturnPeriod.DAY, day("-2.0"))),
                new SectorStock("TESTB", null, null, "Testsektor", "Testchips", null, new BigDecimal("1000"), "USD", Map.of(ReturnPeriod.DAY, day("2.0"))));
        GroupReference reference = GroupReference.of(board(List.of(), stocks), GroupLevel.INDUSTRY, "Testchips", ReturnPeriod.DAY);
        assertEquals(GroupReference.Origin.COMPUTED, reference.origin());
        assertEquals(0, new BigDecimal("-1.0").compareTo(reference.value().percent()));
        assertEquals("Testuniversum", reference.scope());
    }

    @Test void deliveredAggregateKeepsItsOwnScope() {
        SectorBoard board = new SectorBoard("sp500", "S&P 500", "Test", "Fixture", Instant.EPOCH, true, "US-Gesamtmarkt", null, Map.of(),
                List.of(industry("Testchips", "-0.5")), List.of(stock("TESTA", "Testchips", "-4.0")));
        assertFalse(board.groupsMatchUniverse(), "a US aggregate is not an S&P 500 aggregate");
        assertEquals("US-Gesamtmarkt", GroupReference.of(board, GroupLevel.INDUSTRY, "Testchips", ReturnPeriod.DAY).scope());
    }

    @Test void sortsByLargestLagAndByFallingShare() {
        SectorBoard board = tenMembers();
        List<SectorComparison.MemberRow> members = new ArrayList<>(SectorComparison.members(board, GroupLevel.INDUSTRY, "Testchips",
                ReturnPeriod.DAY, ScreenerHits.none(), UpcomingEvents.none(), TODAY));
        members.sort(SectorComparison.byLargestLag());
        assertEquals("TEST0", members.getFirst().stock().symbol());
        assertEquals("TEST9", members.getLast().stock().symbol());

        List<SectorStock> stocks = new ArrayList<>(board.stocks());
        stocks.add(stock("TESTZ", "Testbanken", "-1.0"));
        List<SectorComparison.GroupRow> groups = new ArrayList<>(SectorComparison.groups(board(List.of(), stocks),
                GroupLevel.INDUSTRY, ReturnPeriod.DAY, ScreenerHits.none()));
        groups.sort(SectorComparison.byFallingShare());
        assertEquals("Testbanken", groups.getFirst().name(), "one of one falling leads");
    }

    @Test void textsKeepSignsVisibleAndMissingApartFromZero() {
        assertEquals("−4,00 %", SectorText.percent(new BigDecimal("-4")));
        assertEquals("+0,50 %", SectorText.percent(new BigDecimal("0.5")));
        assertEquals("0,00 %", SectorText.percent(BigDecimal.ZERO));
        assertEquals("0,00 %", SectorText.percent(new BigDecimal("-0.001")), "no signed zero");
        assertEquals("k. A.", SectorText.percent(null));
        assertEquals("38,3 Mrd. USD", SectorText.capital(new BigDecimal("38250000000"), "USD"));
    }
}
