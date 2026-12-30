package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.ToDoubleFunction;

import static org.junit.jupiter.api.Assertions.*;

/** Courses of funds: spans, the gap to the index, common lines and shared positions. */
class FundCourseTest {
    private static final LocalDate LAST = LocalDate.of(2026, 12, 29);

    /** Working days up to {@link #LAST}. */
    private static FundCourse course(LocalDate from, ToDoubleFunction<LocalDate> price) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(LAST); day = day.plusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(day);
        }
        return FundCourse.of(days.size(), days::get, at -> price.applyAsDouble(days.get(at)));
    }

    /** What 100 euros have become at a yearly rate in percent. */
    private static double grown(LocalDate day, double percent) {
        return 100 * Math.pow(1 + percent / 100, (day.toEpochDay() - LocalDate.of(2015, 1, 1).toEpochDay()) / 365.0);
    }

    @Test void aSpanReachesBackFromTheNewestDay() {
        FundCourse fund = course(LocalDate.of(2020, 6, 1), day -> grown(day, 8));
        assertEquals(8, fund.change(Span.YEAR), 0.05);
        assertEquals((Math.pow(1.08, 5) - 1) * 100, fund.change(Span.FIVE_YEARS), 0.2);
        // The fund is six and a half years old: ten years would be a number about another time.
        assertTrue(Double.isNaN(fund.change(Span.TEN_YEARS)));
        // A year before a Tuesday was a Monday, a month before it a Sunday: then the Friday counts.
        assertEquals(LocalDate.of(2025, 12, 29), fund.day(fund.start(Span.YEAR)));
        assertEquals(LocalDate.of(2026, 11, 27), fund.day(fund.start(Span.MONTH)));
    }

    @Test void aFundThatBeganAFewDaysLaterStillHasTheSpan() {
        assertFalse(Double.isNaN(course(LocalDate.of(2026, 1, 2), day -> 50).change(Span.YEAR)));
        assertTrue(Double.isNaN(course(LocalDate.of(2026, 1, 12), day -> 50).change(Span.YEAR)));
    }

    @Test void theDeepestFallIsMeasuredFromTheHighBeforeIt() {
        FundCourse fund = course(LocalDate.of(2025, 1, 1), day -> day.isBefore(LocalDate.of(2026, 3, 2)) ? 100 : day.isBefore(LocalDate.of(2026, 6, 1)) ? 80 : 120);
        assertEquals(-20, fund.deepestFall(Span.YEAR), 1e-9);
        assertEquals(0, fund.deepestFall(Span.HALF_YEAR), 1e-9);
    }

    @Test void aNewerReadingTakesThePlaceOfTheLastDays() {
        FundCourse deep = course(LocalDate.of(2016, 1, 4), day -> 100);
        LocalDate next = LAST.plusDays(1);
        FundCourse newer = FundCourse.of(3, at -> next.minusDays(2 - at), at -> 110 + at);
        FundCourse whole = deep.continued(newer);
        assertEquals(deep.size() + 1, whole.size());
        assertEquals(deep.first(), whole.first());
        assertEquals(next, whole.last());
        assertEquals(12, whole.change(Span.TEN_YEARS), 1e-9);
        assertEquals(110, whole.close(whole.on(LAST.minusDays(1))), 1e-9, "the price of that day has been read again");
        assertEquals(100, whole.close(whole.on(LAST.minusDays(4))), 1e-9);

        FundCourse none = FundCourse.of(List.of());
        assertSame(deep, deep.continued(none));
        assertEquals(3, none.continued(newer).size());
        assertEquals(3, newer.continued(newer).size());
    }

    @Test void daysWithoutAPriceAreLeftOut() {
        FundCourse fund = FundCourse.of(3, at -> LAST.minusDays(2 - at), at -> at == 1 ? 0 : 10 + at);
        assertEquals(2, fund.size());
        assertEquals(LAST, fund.last());
        assertTrue(FundCourse.of(List.of()).isEmpty());
        assertTrue(Double.isNaN(FundCourse.of(List.of()).change(Span.YEAR)));
    }

    // ---- against the index

    @Test void aFundStaysBehindItsIndexByWhatItCosts() {
        LocalDate from = LocalDate.of(2025, 6, 2);
        FundCourse index = course(from, day -> grown(day, 10));
        IndexGap gap = IndexGap.measured(course(from, day -> grown(day, 9.8)), index).orElseThrow();
        assertEquals(-0.2, gap.points(), 0.01);
        assertFalse(gap.estimated());
        assertTrue(IndexGap.measured(course(LocalDate.of(2026, 6, 1), day -> grown(day, 9.8)), index).isEmpty(), "half a year is no year");
    }

    @Test void withoutTheIndexItIsEstimatedFromTheFundsThatFollowIt() {
        LocalDate from = LocalDate.of(2025, 6, 2);
        Random chance = new Random(4);
        List<IndexGap.Peer> peers = new ArrayList<>();
        // Five funds on an index that earned 10 %, each with its charges and the unrest of its last trade of the day.
        for (double charges : new double[] {0.05, 0.12, 0.12, 0.20, 0.30}) {
            peers.add(new IndexGap.Peer(course(from, day -> grown(day, 10 - charges) * (1 + 0.0004 * chance.nextGaussian())), charges));
        }
        IndexGap cheap = IndexGap.estimated(peers.getFirst().course(), peers).orElseThrow();
        IndexGap dear = IndexGap.estimated(peers.getLast().course(), peers).orElseThrow();
        assertTrue(cheap.estimated());
        assertEquals(5, cheap.funds());
        assertEquals(-0.05, cheap.points(), 0.06);
        assertEquals(-0.30, dear.points(), 0.06);
        assertTrue(IndexGap.estimated(peers.getFirst().course(), peers.subList(0, 2)).isEmpty(), "two funds say nothing about an index");
    }

    // ---- side by side

    @Test void linesBeginTogetherWithTheYoungestFund() {
        FundCourse old = course(LocalDate.of(2020, 1, 1), day -> grown(day, 8));
        FundCourse young = course(LocalDate.of(2026, 9, 1), day -> grown(day, 4));
        FundLines year = FundLines.of(List.of(old, young), Span.YEAR);
        assertEquals(1, year.youngest());
        assertEquals(LocalDate.of(2026, 9, 1), year.days()[0]);
        assertEquals(0, year.percent()[0][0], 1e-9);
        assertEquals(0, year.percent()[1][0], 1e-9);
        FundLines quarter = FundLines.of(List.of(old, young), Span.MONTH);
        assertEquals(-1, quarter.youngest());
        // The start is a Sunday; both are measured from the Friday before.
        assertEquals(LocalDate.of(2026, 11, 29), quarter.days()[0]);
        assertEquals(LAST, quarter.days()[quarter.days().length - 1]);
        assertEquals(old.change(Span.MONTH), quarter.percent()[0][quarter.days().length - 1], 1e-9);
        assertEquals(old.change(Span.YEAR), FundLines.of(List.of(old), Span.YEAR).percent()[0][FundLines.of(List.of(old), Span.YEAR).days().length - 1], 1e-9);
    }

    @Test void aFundWithoutPricesHasNoLineAndDisturbsNobody() {
        FundLines lines = FundLines.of(List.of(FundCourse.of(List.of()), course(LocalDate.of(2020, 1, 1), day -> 100)), Span.YEAR);
        assertFalse(lines.isEmpty());
        assertTrue(Double.isNaN(lines.percent()[0][0]));
        assertTrue(FundLines.of(List.of(FundCourse.of(List.of())), Span.YEAR).isEmpty());
        assertTrue(FundLines.of(List.of(), Span.YEAR).isEmpty());
    }

    @Test void positionsShowWhatTwoFundsHaveInCommon() {
        EtfCatalog catalog = new EtfCatalog();
        EtfPositions positions = new EtfPositions();
        SharedPositions both = SharedPositions.of(List.of(positions.of(catalog.search("MSCI World").getFirst()), positions.of(catalog.search("S&P 500").getFirst())));
        assertEquals(2, both.known());
        assertEquals("Nvidia", both.lines().getFirst().name());
        assertEquals(9, both.shared(), "all but Eli Lilly and Micron");
        assertEquals(11, both.lines().size());
        SharedPositions one = SharedPositions.of(List.of(positions.of(catalog.search("DAX").getFirst()), Optional.empty()));
        assertEquals(1, one.known());
        assertEquals(0, one.shared());
        assertEquals("SAP", one.lines().getFirst().name());
        assertTrue(Double.isNaN(one.lines().getFirst().weights()[1]));
    }

    /** TSMC and ASML are held as shares by one fund and as American certificates by another. */
    @Test void theSameCompanyThroughAnotherPaperIsTheSameCompany() {
        EtfCatalog catalog = new EtfCatalog();
        EtfPositions positions = new EtfPositions();
        SharedPositions chips = SharedPositions.of(catalog.search("halbleiter").stream().limit(2).map(positions::of).toList());
        assertEquals(2, chips.lines().stream().filter(line -> line.name().equals("TSMC")).findFirst().orElseThrow().funds());
        assertEquals(chips.lines().size(), chips.lines().stream().map(SharedPositions.Line::name).distinct().count());
    }
}
