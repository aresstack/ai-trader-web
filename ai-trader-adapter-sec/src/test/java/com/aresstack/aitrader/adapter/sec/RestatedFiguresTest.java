package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.FundamentalFigure;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An invented company that states earlier periods anew, for example without a business it has parted with. */
class RestatedFiguresTest {
    private static final long BILLION = 1_000_000_000L;
    private static final String[] ENDS = {"-03-31", "-06-30", "-09-30"};
    private static final String[] STARTS = {"-01-01", "-04-01", "-07-01"};
    private static final String[] FILED = {"-05-05", "-08-05", "-11-05"};

    private static String value(List<FundamentalFigure> figures, String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst()
                .map(FundamentalFigure::rawText).orElse("–");
    }

    /** A quarterly report with the sales and a profit of a billion a quarter, each for the quarter and since the start of the year. */
    private static Facts quarter(Facts facts, int year, int quarter, long sales, long sinceStart) {
        facts.report("10-Q", year, "Q" + quarter, year + FILED[quarter - 1])
                .sum("NetIncomeLoss", year + STARTS[quarter - 1], year + ENDS[quarter - 1], BILLION).sum("Revenues", year + STARTS[quarter - 1], year + ENDS[quarter - 1], sales);
        return quarter == 1 ? facts : facts.sum("NetIncomeLoss", year + "-01-01", year + ENDS[quarter - 1], quarter * BILLION)
                .sum("Revenues", year + "-01-01", year + ENDS[quarter - 1], sinceStart);
    }

    /** Three quarters of 2025 with sales of 25 billion each, and the year. */
    private static Facts year(long sales) {
        Facts facts = new Facts();
        for (int quarter = 1; quarter <= 3; quarter++) quarter(facts, 2025, quarter, 25 * BILLION, quarter * 25 * BILLION);
        return facts.report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", sales).sum("NetIncomeLoss", "2025-01-01", "2025-12-31", 4 * BILLION);
    }

    @Test void noSumOfTwelveMonthsWhileOlderReportsStillCountTheBusinessParted() {
        Facts facts = year(100 * BILLION);
        quarter(facts, 2026, 1, 25 * BILLION, 0);
        quarter(facts, 2026, 2, 25 * BILLION, 50 * BILLION);
        assertEquals("100,00 Mrd.", value(facts.figures(), "Umsatz", "letzte 12 Monate"));
        // The third report states both years without the business; the first two quarters and the last of 2025 stand with it.
        quarter(facts, 2026, 3, 15 * BILLION, 45 * BILLION).sum("Revenues", "2025-07-01", "2025-09-30", 15 * BILLION).sum("Revenues", "2025-01-01", "2025-09-30", 45 * BILLION);
        List<FundamentalFigure> figures = facts.figures();
        assertEquals("–", value(figures, "Umsatz", "letzte 12 Monate"));
        assertEquals("15,00 Mrd.", value(figures, "Umsatz", "Q3 2026"));
        assertEquals("4,00 Mrd.", value(figures, "Jahresüberschuss", "letzte 12 Monate"), "the profit has not been restated");
    }

    @Test void theSumStandsWhenTheYearWasStatedWithoutTheBusinessToo() {
        Facts facts = year(60 * BILLION);
        for (int quarter = 1; quarter <= 3; quarter++) quarter(facts, 2026, quarter, 16 * BILLION, quarter * 16 * BILLION);
        facts.sum("Revenues", "2025-01-01", "2025-09-30", 45 * BILLION);
        List<FundamentalFigure> figures = facts.figures();
        assertEquals("15,00 Mrd.", value(figures, "Umsatz", "Q4 2025"));
        assertEquals("63,00 Mrd.", value(figures, "Umsatz", "letzte 12 Monate"));
    }

    @Test void theFirstNineMonthsCountAsTheyWereKnownWithTheYear() {
        Facts facts = year(100 * BILLION);
        for (int quarter = 1; quarter <= 3; quarter++) quarter(facts, 2026, quarter, 25 * BILLION, quarter * 25 * BILLION);
        // The way to count has changed since, the year itself has not been stated anew yet.
        facts.sum("NetIncomeLoss", "2025-01-01", "2025-09-30", 3_100_000_000L);
        assertEquals("1,00 Mrd.", value(facts.figures(), "Jahresüberschuss", "Q4 2025"));
    }

    @Test void whatOnlyTheNextYearStatesOfTheNineMonthsCountsToo() {
        Facts facts = year(100 * BILLION).sum("PaymentsForRepurchaseOfCommonStock", "2025-01-01", "2025-12-31", 5 * BILLION);
        for (int quarter = 1; quarter <= 3; quarter++) quarter(facts, 2026, quarter, 25 * BILLION, quarter * 25 * BILLION);
        facts.sum("PaymentsForRepurchaseOfCommonStock", "2025-01-01", "2025-09-30", 3 * BILLION);
        assertEquals("2,00 Mrd.", value(facts.figures(), "Aktienrückkäufe", "Q4 2025"));
    }
}
