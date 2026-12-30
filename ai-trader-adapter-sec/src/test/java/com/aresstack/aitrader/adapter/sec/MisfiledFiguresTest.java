package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.FundamentalFigure;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Oddities that the reports of real companies contain, retold with an invented one. */
class MisfiledFiguresTest {
    private static final long BILLION = 1_000_000_000L;

    private static String value(List<FundamentalFigure> figures, String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst()
                .map(FundamentalFigure::rawText).orElse("–");
    }

    private static String origin(List<FundamentalFigure> figures, String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst().orElseThrow().origin();
    }

    /** Profits of 2024, of every quarter of 2025 and of the first quarter of 2026, so that the periods are known. */
    private static Facts profits() {
        return new Facts().report("10-K", 2024, "FY", "2025-02-20").sum("NetIncomeLoss", "2024-01-01", "2024-12-31", 4 * BILLION)
                .report("10-Q", 2025, "Q1", "2025-05-05").sum("NetIncomeLoss", "2025-01-01", "2025-03-31", BILLION)
                .report("10-Q", 2025, "Q2", "2025-08-05").sum("NetIncomeLoss", "2025-04-01", "2025-06-30", BILLION).sum("NetIncomeLoss", "2025-01-01", "2025-06-30", 2 * BILLION)
                .report("10-Q", 2025, "Q3", "2025-11-05").sum("NetIncomeLoss", "2025-07-01", "2025-09-30", BILLION).sum("NetIncomeLoss", "2025-01-01", "2025-09-30", 3 * BILLION)
                .report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", "2025-01-01", "2025-12-31", 4 * BILLION)
                .report("10-Q", 2026, "Q1", "2026-05-05").sum("NetIncomeLoss", "2026-01-01", "2026-03-31", BILLION);
    }

    /** The sales of the first three quarters of 2025, each stated for itself and since the start of the year. */
    private static Facts threeQuarters(Facts facts, String tag, long each) {
        return facts.report("10-Q", 2025, "Q1", "2025-05-05").sum(tag, "2025-01-01", "2025-03-31", each)
                .report("10-Q", 2025, "Q2", "2025-08-05").sum(tag, "2025-04-01", "2025-06-30", each).sum(tag, "2025-01-01", "2025-06-30", 2 * each)
                .report("10-Q", 2025, "Q3", "2025-11-05").sum(tag, "2025-07-01", "2025-09-30", each).sum(tag, "2025-01-01", "2025-09-30", 3 * each);
    }

    @Test void theYearNamedAsItsLastQuarterTooIsNoQuarter() {
        List<FundamentalFigure> figures = threeQuarters(profits(), "Revenues", 10 * BILLION).report("10-K", 2025, "FY", "2026-02-20")
                .sum("Revenues", "2025-01-01", "2025-12-31", 42 * BILLION).sum("Revenues", "2025-10-01", "2025-12-31", 42 * BILLION).figures();
        assertEquals("42,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertEquals("12,00 Mrd.", value(figures, "Umsatz", "Q4 2025"));
    }

    @Test void theSalesOfTheYearNamedOnlyAsThoseOfItsLastQuarterAreTheYears() {
        List<FundamentalFigure> figures = threeQuarters(profits(), "Revenues", 10 * BILLION).report("10-K", 2025, "FY", "2026-02-20")
                .sum("Revenues", "2025-10-01", "2025-12-31", 42 * BILLION).figures();
        assertEquals("42,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertEquals("12,00 Mrd.", value(figures, "Umsatz", "Q4 2025"));
    }

    @Test void costsAndIncomeTellWhichOfTwoNamesIsTheWholeRevenue() {
        Facts facts = profits().report("10-K", 2025, "FY", "2026-02-20")
                .sum("Revenues", "2025-01-01", "2025-12-31", 40 * BILLION)
                .sum("RevenueFromContractWithCustomerExcludingAssessedTax", "2025-01-01", "2025-12-31", 50 * BILLION);
        assertEquals("40,00 Mrd.", value(facts.figures(), "Umsatz", "2025"), "with most companies the whole is called so");
        facts.sum("CostsAndExpenses", "2025-01-01", "2025-12-31", 43 * BILLION).sum("OperatingIncomeLoss", "2025-01-01", "2025-12-31", 7 * BILLION);
        assertEquals("50,00 Mrd.", value(facts.figures(), "Umsatz", "2025"));
    }

    @Test void aFarSmallerAmountIsOnlyAPartOfTheRevenue() {
        assertEquals("50,00 Mrd.", value(profits().report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", 5 * BILLION)
                .sum("RevenueFromContractWithCustomerExcludingAssessedTax", "2025-01-01", "2025-12-31", 50 * BILLION).figures(), "Umsatz", "2025"));
    }

    @Test void aBankEarnsInterestAndFees() {
        List<FundamentalFigure> figures = profits().report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", 5 * BILLION)
                .sum("InterestIncomeExpenseNet", "2025-01-01", "2025-12-31", 9 * BILLION).sum("NoninterestIncome", "2025-01-01", "2025-12-31", 6 * BILLION).figures();
        assertEquals("15,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertTrue(origin(figures, "Umsatz", "2025").startsWith("Zinsüberschuss und übrige Erträge"));
    }

    @Test void lessRevenueThanProfitIsNoRevenue() {
        assertEquals("–", value(profits().report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", BILLION).figures(), "Umsatz", "2025"));
    }

    @Test void costsPlusIncomeStandInForARevenueNobodyNames() {
        List<FundamentalFigure> figures = profits().report("10-K", 2025, "FY", "2026-02-20").sum("OperatingExpenses", "2025-01-01", "2025-12-31", 13 * BILLION)
                .sum("OperatingIncomeLoss", "2025-01-01", "2025-12-31", 6 * BILLION).figures();
        assertEquals("19,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertTrue(origin(figures, "Umsatz", "2025").startsWith("berechnet"));
    }

    @Test void theFourthQuarterStandsOnOneBasisAfterABusinessWasSold() {
        Facts facts = threeQuarters(profits(), "Revenues", 25 * BILLION)
                .report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", 101 * BILLION)
                .report("10-Q", 2026, "Q1", "2026-05-05").sum("Revenues", "2026-01-01", "2026-03-31", 24 * BILLION)
                // A year later the year is restated without the business sold, its first nine months are not.
                .report("10-K", 2026, "FY", "2027-02-20").sum("Revenues", "2025-01-01", "2025-12-31", 80 * BILLION).sum("NetIncomeLoss", "2026-01-01", "2026-12-31", 4 * BILLION);
        List<FundamentalFigure> figures = facts.figures();
        assertEquals("80,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertEquals("26,00 Mrd.", value(figures, "Umsatz", "Q4 2025"), "not the five that would remain of the restated year");
    }

    @Test void theLastTwelveMonthsBridgeAReportThatIsMissing() {
        List<FundamentalFigure> figures = threeQuarters(profits(), "Revenues", 10 * BILLION)
                .report("10-K", 2025, "FY", "2026-02-20").sum("Revenues", "2025-01-01", "2025-12-31", 40 * BILLION)
                .report("10-Q", 2026, "Q3", "2026-11-05").sum("NetIncomeLoss", "2026-07-01", "2026-09-30", BILLION)
                .sum("Revenues", "2026-07-01", "2026-09-30", 13 * BILLION).sum("Revenues", "2026-01-01", "2026-09-30", 36 * BILLION).figures();
        assertEquals("–", value(figures, "Umsatz", "Q2 2026"));
        assertEquals("46,00 Mrd.", value(figures, "Umsatz", "letzte 12 Monate"));
        assertEquals("SEC EDGAR, letztes Geschäftsjahr und seither, bis 30.09.2026", origin(figures, "Umsatz", "letzte 12 Monate"));
    }

    @Test void aProfitPerShareInThousandsIsBroughtBackAndSharesInMillionsToo() {
        Facts thousands = profits().report("10-K", 2025, "FY", "2026-02-20").shares("2025-01-01", "2025-12-31", 2 * BILLION)
                .each("EarningsPerShareDiluted", "2025-01-01", "2025-12-31", "2000");
        assertEquals("2,00", value(thousands.figures(), "Ergebnis je Aktie", "2025"));
        Facts millions = profits().report("10-K", 2025, "FY", "2026-02-20").shares("2025-01-01", "2025-12-31", 2000)
                .each("EarningsPerShareDiluted", "2025-01-01", "2025-12-31", "2.00");
        assertEquals("2,00", value(millions.figures(), "Ergebnis je Aktie", "2025"));
        assertEquals("2,00 Mrd.", value(millions.figures(), "Aktien im Umlauf", "2025"));
    }

    @Test void theYearOfATakeoverInTwoPartsDoesNotRenameTheYearBefore() {
        List<FundamentalFigure> figures = new Facts()
                .report("10-K", 2024, "FY", "2025-02-20").sum("NetIncomeLoss", "2023-01-01", "2023-12-31", BILLION).sum("NetIncomeLoss", "2024-01-01", "2024-12-31", 2 * BILLION)
                .report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", "2024-01-01", "2024-12-31", 2 * BILLION)
                .sum("NetIncomeLoss", "2025-01-01", "2025-08-06", BILLION).sum("NetIncomeLoss", "2025-08-07", "2025-12-31", -BILLION).figures();
        assertEquals("2,00 Mrd.", value(figures, "Jahresüberschuss", "2024"));
        assertEquals("1,00 Mrd.", value(figures, "Jahresüberschuss", "2023"));
        assertEquals("–", value(figures, "Jahresüberschuss", "2025"));
    }

    @Test void theNewestReportsTellTheCurrency() {
        Facts facts = new Facts();
        for (int year = 2016; year <= 2024; year++) {
            facts.flow("ifrs-full:Revenue", "EUR", year + "-01-01", year + "-12-31", "9000000000", "20-F", year, "FY", (year + 1) + "-03-01");
        }
        List<FundamentalFigure> figures = facts.flow("Revenues", "USD", "2025-01-01", "2025-12-31", "11000000000", "10-K", 2025, "FY", "2026-02-20").figures();
        assertEquals("11,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertEquals("Mrd. USD", figures.getFirst().unit());
    }

    @Test void theNumbersOfTheReportsReadAreKnown() {
        SecFigures reader = new SecFigures().add(profits().body());
        assertTrue(reader.reports().contains(Facts.filing("10-Q", "2026-05-05")));
        assertEquals(6, reader.reports().size());
        assertEquals(LocalDate.of(2026, 5, 5), reader.newestReport());
    }
}
