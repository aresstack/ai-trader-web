package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.etf.FundCourse;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Shares;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A line of business without an index: the rules of docs/oberflaeche/marktuebersicht.md in numbers. All companies are invented. */
class BranchCourseTest {
    private static final double NONE = Double.NaN;
    private static final Instant AT = Instant.parse("2031-03-07T22:00:00Z");
    private static final LocalDate MONDAY = LocalDate.of(2031, 3, 3);

    @Test
    void rises() {
        BranchCourse course = course(share("A", 1, 100, 110, 121), share("B", 1, 50, 55, 60.5), share("C", 1, 10, 11, 12.1));
        assertArrayEquals(new double[] {100, 110, 121}, course.facts().closes(9), 1e-9);
        assertEquals(10, course.facts().change(1, 0), 1e-9);
        assertEquals(LocalDate.of(2031, 3, 5), course.facts().session());
    }

    @Test
    void falls() {
        BranchCourse course = course(share("A", 1, 100, 80), share("B", 1, 50, 40), share("C", 1, 10, 8));
        assertArrayEquals(new double[] {100, 80}, course.facts().closes(9), 1e-9);
        assertEquals(-20, course.facts().change(1, 0), 1e-9);
    }

    @Test
    void staysWhereItIs() {
        BranchCourse course = course(share("A", 1, 100, 100, 100), share("B", 1, 50, 50, 50), share("C", 1, 10, 10, 10));
        assertArrayEquals(new double[] {100, 100, 100}, course.facts().closes(9), 0);
        assertEquals(0, course.facts().change(1, 0), 0, "nothing moved, which is not the same as nothing known");
    }

    /** 800 and 200 and 1,000 million: +10 % of the largest weighs as much as the other two together. */
    @Test
    void largerCompaniesCountMore() {
        BranchCourse course = course(share("A", 10, 100, 110), share("B", 4, 50, 50), share("C", 80, 10, 9));
        assertTrue(course.sized());
        assertEquals((1000 * 10 + 200 * 0 + 800 * -10) / 2000.0, course.facts().change(1, 0), 1e-9);
    }

    /** Weights are those of the day before, so the whole line is what an investment in all of them has made. */
    @Test
    void isAnInvestmentInAllOfThem() {
        double[] a = {100, 120, 90, 95}, b = {50, 45, 48, 60}, c = {10, 10, 14, 13};
        BranchCourse course = course(share("A", 10, a), share("B", 4, b), share("C", 80, c));
        double[] value = new double[4];
        for (int day = 0; day < 4; day++) value[day] = 10 * a[day] + 4 * b[day] + 80 * c[day];
        double[] expected = Arrays.stream(value).map(worth -> worth / value[0] * 100).toArray();
        assertArrayEquals(expected, course.facts().closes(9), 1e-9);
    }

    @Test
    void withTooManyUnknownValuesEveryCompanyCountsTheSame() {
        BranchCourse course = course(share("A", 10, 100, 112), share("B", NONE, 50, 50), share("C", 80, 10, 9));
        assertFalse(course.sized());
        assertEquals((12 + 0 - 10) / 3.0, course.facts().change(1, 0), 1e-9);
        assertEquals(3, course.shares());
    }

    /** Four of five values are known: the fifth company has no weight, so it is not one of those the line is computed from. */
    @Test
    void aSingleCompanyOfUnknownValueIsLeftOut() {
        BranchCourse course = course(share("A", 1, 100, 101), share("B", 1, 100, 101), share("C", 1, 100, 101), share("D", 1, 100, 101), share("E", NONE, 100, 300));
        assertTrue(course.sized());
        assertEquals(1, course.facts().change(1, 0), 1e-9);
        assertEquals(4, course.shares());
        assertEquals(5, course.of());
    }

    @Test
    void aMissingPriceIsNoZeroAndIsMadeUpForByTheNextOne() {
        BranchCourse course = course(share("A", 1, 100, 110, 110), share("B", 1, 100, NONE, 130), share("C", 1, 100, 100, 100), share("D", 1, 100, 100, 100));
        double second = 100 * (110 + 100 + 100) / 300.0;
        assertEquals(second, course.facts().close(1), 1e-9, "the company without a price is left out of that day");
        // On the third day its change of two days counts, with its value of the first.
        double third = second * (110 * 1.0 + 100 * 1.3 + 100 + 100) / (110 + 100 + 100 + 100);
        assertEquals(third, course.facts().close(0), 1e-9);
    }

    @Test
    void aNewCompanyDoesNotMoveTheLineByJoining() {
        BranchCourse course = course(share("A", 1, 100, 100, 100, 100), share("B", 1, 100, 100, 100, 100), share("C", 1, 100, 100, 100, 100), share("D", 1, NONE, NONE, 500, 600));
        assertArrayEquals(new double[] {100, 100, 100, 100 * (300 + 600) / 800.0}, course.facts().closes(9), 1e-9);
    }

    /** A holiday at one venue, or a day of which only the first prices have been read. */
    @Test
    void aDayWithTooFewPricesIsNoneAndTakesNothingWithIt() {
        BranchCourse course = course(share("A", 1, 100, 150, 120), share("B", 1, 100, NONE, 100), share("C", 1, 100, NONE, 100), share("D", 1, 100, NONE, 100));
        assertEquals(List.of(MONDAY, MONDAY.plusDays(2)), List.of(course.facts().day(1), course.facts().day(0)));
        assertEquals(5, course.facts().change(1, 0), 1e-9, "what the one company did since Monday, and not since Tuesday");
    }

    @Test
    void theLineBeginsWhereHalfOfTheCompaniesDo() {
        BranchCourse course = course(share("A", 1, 90, 100, 100, 100), share("B", 1, 90, 100, 100, 100), share("C", 1, 90, 100, 100, 100), share("D", 1, NONE, 100, 100, 100),
                share("E", 1, NONE, NONE, 100, 100), share("F", 1, NONE, NONE, 100, 100), share("G", 1, NONE, NONE, 100, 100));
        assertArrayEquals(new double[] {100, 100, 100}, course.facts().closes(9), 0);
        assertEquals(MONDAY.plusDays(1), course.facts().day(2), "three of seven are not enough on Monday");
        assertEquals(7, course.shares());
    }

    @Test
    void twoCompaniesOrFewerThanHalfOfThemAreNoLineOfBusiness() {
        StockFacts a = share("A", 1, 100, 101), b = share("B", 1, 100, 101), c = share("C", 1, 100, 101);
        assertEquals(Optional.empty(), BranchCourse.of("Handel", List.of(a, b), 2, market(a, b)));
        assertEquals(Optional.empty(), BranchCourse.of("Handel", List.of(a, b, c), 7, market(a, b, c)), "the days of the others are not read yet");
        assertTrue(BranchCourse.of("Handel", List.of(a, b, c), 6, market(a, b, c)).isPresent());
        assertEquals(Optional.empty(), BranchCourse.of("Handel", List.of(a, b, share("C", 1, NONE, 101)), 3, market(a, b, c)), "one price is no course");
        assertEquals(Optional.empty(), BranchCourse.of("Handel", List.of(), 0, new MarketFacts("test", "Test", 0, List.of(), List.of(), MONDAY, null)));
    }

    /** Some shares are read before the others: the line ends where the market does. */
    @Test
    void endsWithTheMarketsDay() {
        StockFacts a = share("A", 1, 100, 101, 150), b = share("B", 1, 100, 101), c = share("C", 1, 100, 101), d = share("D", 1, 100, 101), e = share("E", 1, 100, 101);
        BranchCourse course = BranchCourse.of("Handel", List.of(a, b, c), 3, market(a, b, c, d, e)).orElseThrow();
        assertEquals(MONDAY.plusDays(1), course.facts().session());
        assertEquals(1, course.facts().change(1, 0), 1e-9);
    }

    @Test
    void saysWhetherItsLastDayIsOver() {
        assertTrue(course(share("A", 1, 100, 101), share("B", 1, 100, 101), share("C", 1, 100, 101)).facts().dayOver());
        List<StockFacts> open = List.of(Shares.share("A", 30, MONDAY, null, null, i -> 100 + i, i -> 1, 0.4), Shares.share("B", 30, MONDAY, null, null, i -> 100 + i, i -> 1, 0.4),
                Shares.share("C", 30, MONDAY, null, null, i -> 100 + i, i -> 1, 0.4));
        assertFalse(BranchCourse.of("Handel", open, 3, market(open.toArray(StockFacts[]::new))).orElseThrow().facts().dayOver());
    }

    /** The windows Branchen and Marktkarte average a day the same way, so nobody sees two numbers for one line of business. */
    @Test
    void agreesWithTheAverageOfTheOtherWindows() {
        MarketFacts market = Shares.demo("2031-03-11T22:30:00Z");
        List<StockFacts> technology = market.stocks().stream().filter(stock -> stock.sector().filter(Sector.TECHNOLOGY::equals).isPresent()).toList();
        BranchCourse course = BranchCourse.of("Technologie", technology, technology.size(), market).orElseThrow();
        assertEquals(market.session(), course.facts().session());
        assertEquals(market.average(technology, 1, 0), course.facts().change(1, 0), 1e-9);
        assertEquals(market.average(technology, StockFacts.MONTH, 0), course.facts().change(StockFacts.MONTH, 0), 1e-9);
        assertEquals(market.average(technology, StockFacts.YEAR, 0), course.facts().change(StockFacts.YEAR, 0), 1e-6);
        // The list reads its spans by the calendar, as it does for an index.
        assertFalse(Double.isNaN(FundCourse.of(course.facts().size(), at -> course.facts().day(course.facts().size() - 1 - at),
                at -> course.facts().close(course.facts().size() - 1 - at)).change(Span.YEAR)));
    }

    private static BranchCourse course(StockFacts... shares) {
        return BranchCourse.of("Handel", List.of(shares), shares.length, market(shares)).orElseThrow();
    }

    private static MarketFacts market(StockFacts... shares) {
        return new MarketFacts("test", "Testmarkt", shares.length, List.of(shares), List.of(), MONDAY.plusDays(4), null);
    }

    /**
     * @param millions how many shares there are; {@link #NONE} when nobody knows
     * @param closes   from Monday on; {@link #NONE} for a day without a price
     */
    private static StockFacts share(String isin, double millions, double... closes) {
        List<DailyBar> bars = new ArrayList<>();
        for (int day = 0; day < closes.length; day++) {
            if (Double.isNaN(closes[day])) continue;
            BigDecimal close = BigDecimal.valueOf(closes[day]);
            bars.add(new DailyBar(MONDAY.plusDays(day), close, close, close, close, BigDecimal.ONE));
        }
        DailySeries series = new DailySeries(isin, isin, "", "Demo " + isin, "", new Listing(new ListingId(isin), isin, "NYSE", "NYSE", "USD", BigDecimal.ONE), true, MONDAY, bars, AT);
        return new StockFacts(isin, "Demo " + isin, series, null, Double.isNaN(millions) ? null : Shares.figures(isin, millions * 1e6, 0, 0));
    }
}
