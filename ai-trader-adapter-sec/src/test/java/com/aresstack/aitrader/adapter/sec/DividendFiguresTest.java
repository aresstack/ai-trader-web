package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.FundamentalFigure;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What a share pays, as companies file it in many ways; the company and its numbers are invented. */
class DividendFiguresTest {
    private static final long MILLION = 1_000_000L;
    private static final String DECLARED = "CommonStockDividendsPerShareDeclared";
    private static final String PAID = "CommonStockDividendsPerShareCashPaid";
    /** Start and end of the seven quarters up to the third of 2026, with the day their report is filed. */
    private static final String[][] QUARTERS = {{"2025-01-01", "2025-03-31", "2025-05-05"}, {"2025-04-01", "2025-06-30", "2025-08-05"},
            {"2025-07-01", "2025-09-30", "2025-11-05"}, {"2025-10-01", "2025-12-31", "2026-02-20"}, {"2026-01-01", "2026-03-31", "2026-05-05"},
            {"2026-04-01", "2026-06-30", "2026-08-05"}, {"2026-07-01", "2026-09-30", "2026-11-05"}};

    private static String value(List<FundamentalFigure> figures, String period) {
        return figures.stream().filter(figure -> figure.label().equals("Dividende je Aktie") && figure.period().equals(period)).findFirst()
                .map(FundamentalFigure::rawText).orElse("–");
    }

    private static String origin(List<FundamentalFigure> figures, String period) {
        return figures.stream().filter(figure -> figure.label().equals("Dividende je Aktie") && figure.period().equals(period)).findFirst().orElseThrow().origin();
    }

    private static Facts in(Facts facts, int quarter) {
        return facts.report("10-Q", quarter < 4 ? 2025 : 2026, "Q" + (quarter % 4 + 1), QUARTERS[quarter][2]);
    }

    /** A company with two hundred million shares, its profits of 2025 and of three quarters of 2026. */
    private static Facts company() {
        Facts facts = new Facts();
        for (int quarter = 0; quarter < 7; quarter++) {
            if (quarter != 3) in(facts, quarter).sum("NetIncomeLoss", QUARTERS[quarter][0], QUARTERS[quarter][1], 200 * MILLION)
                    .shares(QUARTERS[quarter][0], QUARTERS[quarter][1], 200 * MILLION);
        }
        in(facts, 2).sum("NetIncomeLoss", "2025-01-01", "2025-09-30", 600 * MILLION);
        return facts.report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", "2025-01-01", "2025-12-31", 800 * MILLION)
                .shares("2025-01-01", "2025-12-31", 200 * MILLION);
    }

    @Test void theSumOfAYearNamedAsThatOfAQuarterIsLeftOut() {
        Facts facts = company();
        for (int quarter = 0; quarter < 7; quarter++) in(facts, quarter).each(PAID, QUARTERS[quarter][0], QUARTERS[quarter][1], quarter < 5 ? "0.70" : "0.72");
        in(facts, 4).each(DECLARED, "2026-01-01", "2026-03-31", "0.70");
        // Declared once a year for the next four quarters.
        in(facts, 5).each(DECLARED, "2026-04-01", "2026-06-30", "2.88").each(DECLARED, "2026-01-01", "2026-06-30", "2.88");
        List<FundamentalFigure> figures = facts.report("10-K", 2025, "FY", "2026-02-20").each(DECLARED, "2025-01-01", "2025-12-31", "2.80").figures();
        assertEquals("0,72", value(figures, "Q2 2026"));
        assertEquals("2,80", value(figures, "2025"), "the year itself is right");
        assertEquals("2,84", value(figures, "letzte 12 Monate"));
    }

    @Test void aRaiseIsNoMistake() {
        Facts facts = company();
        for (int quarter = 0; quarter < 7; quarter++) in(facts, quarter).each(DECLARED, QUARTERS[quarter][0], QUARTERS[quarter][1], quarter < 5 ? "0.10" : "0.40");
        List<FundamentalFigure> figures = facts.report("10-K", 2025, "FY", "2026-02-20").each(DECLARED, "2025-01-01", "2025-12-31", "0.40").figures();
        assertEquals("0,40", value(figures, "Q2 2026"));
        assertEquals("0,40", value(figures, "Q3 2026"));
        assertEquals("1,00", value(figures, "letzte 12 Monate"));
    }

    @Test void whatAllSharesWerePaidStandsInForADividendNobodyStatesPerShare() {
        Facts facts = company();
        for (int quarter = 0; quarter < 7; quarter++) {
            if (quarter != 3) in(facts, quarter).sum("DividendsCommonStockCash", QUARTERS[quarter][0], QUARTERS[quarter][1], (quarter < 4 ? 50 : 60) * MILLION);
        }
        in(facts, 2).sum("DividendsCommonStockCash", "2025-01-01", "2025-09-30", 150 * MILLION);
        List<FundamentalFigure> figures = facts.report("10-K", 2025, "FY", "2026-02-20").sum("DividendsCommonStockCash", "2025-01-01", "2025-12-31", 200 * MILLION).figures();
        assertEquals("1,00", value(figures, "2025"));
        assertEquals("0,30", value(figures, "Q3 2026"));
        assertEquals("1,15", value(figures, "letzte 12 Monate"));
        assertTrue(origin(figures, "2025").startsWith("geschätzt: alle Dividenden durch die Zahl der Aktien; SEC EDGAR, 10-K vom 20.02.2026"), origin(figures, "2025"));
    }

    @Test void whatWasDeclaredAndWhatWasPaidAreNotAddedUp() {
        Facts facts = company();
        // Two dividends declared in the second quarter and none in the first, but one paid in each.
        in(facts, 1).each(DECLARED, "2025-04-01", "2025-06-30", "1.00");
        in(facts, 2).each(DECLARED, "2025-07-01", "2025-09-30", "0.50").each(DECLARED, "2025-01-01", "2025-09-30", "1.50")
                .sum("PaymentsOfDividendsCommonStock", "2025-01-01", "2025-09-30", 300 * MILLION);
        in(facts, 4).sum("PaymentsOfDividendsCommonStock", "2026-01-01", "2026-03-31", 100 * MILLION);
        in(facts, 5).each(DECLARED, "2026-04-01", "2026-06-30", "1.10");
        in(facts, 6).each(DECLARED, "2026-07-01", "2026-09-30", "0.55").each(DECLARED, "2026-01-01", "2026-09-30", "1.65")
                .sum("PaymentsOfDividendsCommonStock", "2026-01-01", "2026-09-30", 320 * MILLION);
        List<FundamentalFigure> figures = facts.report("10-K", 2025, "FY", "2026-02-20").each(DECLARED, "2025-01-01", "2025-12-31", "2.00")
                .sum("PaymentsOfDividendsCommonStock", "2025-01-01", "2025-12-31", 400 * MILLION).figures();
        assertEquals("–", value(figures, "Q1 2026"));
        assertEquals("2,15", value(figures, "letzte 12 Monate"), "two dollars last year, 1.65 since and 1.50 until then");
    }

    /** A company whose every report names the dividend of its last quarter for the year to date as well, the annual report included. */
    private static Facts namesOneQuarterForAll(String inTheAnnualReport) {
        Facts facts = company();
        for (int quarter = 0; quarter < 7; quarter++) {
            if (quarter == 3) continue;
            String each = quarter < 4 ? "0.50" : "0.60";
            in(facts, quarter).each(DECLARED, QUARTERS[quarter][0], QUARTERS[quarter][1], each);
            if (quarter % 4 != 0) facts.each(DECLARED, quarter < 4 ? "2025-01-01" : "2026-01-01", QUARTERS[quarter][1], each);
        }
        return facts.report("10-K", 2025, "FY", "2026-02-20").each(DECLARED, "2025-01-01", "2025-12-31", inTheAnnualReport);
    }

    @Test void anAnnualReportThatOnlyNamesTheLastDividendMakesTheYearTheSumOfItsQuarters() {
        List<FundamentalFigure> figures = namesOneQuarterForAll("0.50").figures();
        assertEquals("0,50", value(figures, "Q4 2025"));
        assertEquals("2,00", value(figures, "2025"));
        assertEquals("2,30", value(figures, "letzte 12 Monate"));
        assertEquals("SEC EDGAR, Summe der vier Quartale bis 31.12.2025", origin(figures, "2025"));
    }

    @Test void anAmountThatNoQuarterBesideItKnowsIsNotTakenForTheLastDividend() {
        List<FundamentalFigure> figures = namesOneQuarterForAll("0.35").figures();
        assertEquals("–", value(figures, "Q4 2025"));
        assertEquals("–", value(figures, "2025"));
        assertEquals("0,60", value(figures, "Q3 2026"), "the quarters themselves are right");
    }

    /** Company whose reports name one amount for the first quarter, for half a year and for nine months; what all shares were paid in millions, by quarter. */
    private static Facts oneAmount(String lastYear, String thisYear, long... paid) {
        Facts facts = company();
        long sum = 0;
        for (int quarter = 0; quarter < 7; quarter++) {
            String start = quarter < 4 ? "2025-01-01" : "2026-01-01", end = QUARTERS[quarter][1];
            sum = (quarter == 4 ? 0 : sum) + paid[quarter] * MILLION;
            (quarter == 3 ? facts.report("10-K", 2025, "FY", "2026-02-20") : in(facts, quarter)).each(DECLARED, start, end, quarter < 4 ? lastYear : thisYear)
                    .sum("PaymentsOfDividends", start, end, sum).shares(start, end, 200 * MILLION);
        }
        return facts;
    }

    @Test void anAmountPaidEveryQuarterIsNotTheSumOfALongerTime() {
        List<FundamentalFigure> figures = oneAmount("0.38", "0.42", 76, 75, 77, 76, 84, 83, 85).figures();
        assertEquals("0,42", value(figures, "Q2 2026"), "all shares were paid twice that much in half a year");
        assertEquals("0,42", value(figures, "Q3 2026"));
        assertEquals("0,38", value(figures, "Q4 2025"));
        assertEquals("1,52", value(figures, "2025"));
        assertEquals("1,64", value(figures, "letzte 12 Monate"));
    }

    @Test void anAmountPaidOnceAYearStaysTheSumOfTheYear() {
        List<FundamentalFigure> figures = oneAmount("1.50", "1.60", 300, 0, 0, 0, 320, 0, 0).figures();
        assertEquals("0,00", value(figures, "Q2 2026"));
        assertEquals("1,50", value(figures, "2025"));
        assertEquals("1,60", value(figures, "letzte 12 Monate"));
    }

    @Test void aDividendDeclaredTheYearBeforeDoesNotHideTheNextOne() {
        Facts facts = company();
        // Paid in all three quarters, but that of the first was declared in December.
        in(facts, 5).each(DECLARED, "2026-04-01", "2026-06-30", "0.20").each(DECLARED, "2026-01-01", "2026-06-30", "0.20")
                .sum("PaymentsOfDividends", "2026-01-01", "2026-06-30", 80 * MILLION).shares("2026-01-01", "2026-06-30", 200 * MILLION);
        in(facts, 6).each(DECLARED, "2026-01-01", "2026-09-30", "0.40").sum("PaymentsOfDividends", "2026-01-01", "2026-09-30", 120 * MILLION)
                .shares("2026-01-01", "2026-09-30", 200 * MILLION);
        assertEquals("0,20", value(facts.figures(), "Q3 2026"));
    }

    @Test void aCompanyWhoseReportsNameNoDividendPaysNone() {
        List<FundamentalFigure> figures = company().figures();
        assertEquals("0,00", value(figures, "letzte 12 Monate"));
        assertEquals("SEC EDGAR, keine Dividende in den Berichten bis 30.09.2026", origin(figures, "letzte 12 Monate"));
        assertEquals("–", value(figures, "2025"), "nobody looks further back");
        Facts paidOnce = company();
        in(paidOnce, 4).sum("PaymentsOfDividends", "2026-01-01", "2026-03-31", 50 * MILLION);
        assertEquals("–", value(paidOnce.figures(), "letzte 12 Monate"), "something was paid, only not said how much in twelve months");
        Facts stopped = company();
        in(stopped, 1).each(DECLARED, "2025-04-01", "2025-06-30", "0.50");
        assertEquals("0,00", value(stopped.figures(), "letzte 12 Monate"), "the last one is longer ago");
    }

    @Test void aPaymentNamedOnlyByItsDayCountsForItsQuarter() {
        Facts facts = company();
        String[] days = {"2025-01-30", "2025-04-30", "2025-07-31", "2025-10-31", "2026-01-29", "2026-04-30", "2026-07-31"};
        for (int quarter = 0; quarter < 7; quarter++) {
            (quarter == 3 ? facts.report("10-K", 2025, "FY", "2026-02-20") : in(facts, quarter)).each(PAID, days[quarter], quarter < 3 ? "0.90" : "0.70");
        }
        // The same payment again in a later report.
        List<FundamentalFigure> figures = in(facts, 5).each(PAID, days[1], "0.90").figures();
        assertEquals("0,90", value(figures, "Q2 2025"));
        assertEquals("3,40", value(figures, "2025"));
        assertEquals("2,80", value(figures, "letzte 12 Monate"));
        assertEquals("–", value(company().each(PAID, days[4], "0.70").figures(), "letzte 12 Monate"), "one payment does not make a year");
    }

    /** A company that paid nothing in the first nine months of 2025 and 15 cents in every quarter of 2026; its annual report names no dividend. */
    private static Facts startsToPay() {
        Facts facts = company();
        for (int quarter = 4; quarter < 7; quarter++) {
            in(facts, quarter).each(DECLARED, QUARTERS[quarter][0], QUARTERS[quarter][1], "0.15").sum("PaymentsOfDividends", "2025-01-01", QUARTERS[quarter - 4][1], 0);
        }
        return facts;
    }

    @Test void aQuarterOfWhichNobodyNamesADividendHadNoneAfterOneWithoutAny() {
        List<FundamentalFigure> figures = startsToPay().figures();
        assertEquals("0,00", value(figures, "Q4 2025"));
        assertEquals("SEC EDGAR, keine Dividende in den Berichten bis 31.12.2025", origin(figures, "Q4 2025"));
        assertEquals("0,00", value(figures, "2025"));
        assertEquals("0,45", value(figures, "letzte 12 Monate"));
        Facts always = company();
        for (int quarter : new int[]{0, 1, 2, 4, 5, 6}) in(always, quarter).each(DECLARED, QUARTERS[quarter][0], QUARTERS[quarter][1], "0.15");
        assertEquals("–", value(always.figures(), "Q4 2025"), "after three dividends the fourth is only not named");
        assertEquals("–", value(always.figures(), "letzte 12 Monate"));
    }

    /** What the company of {@link #company()} earned in 2023 and 2024. */
    private static Facts before(Facts facts) {
        for (int year = 2023; year < 2025; year++) {
            facts.report("10-K", year, "FY", year + 1 + "-02-20").sum("NetIncomeLoss", year + "-01-01", year + "-12-31", 700 * MILLION)
                    .shares(year + "-01-01", year + "-12-31", 200 * MILLION);
        }
        return facts;
    }

    /** With what the annual reports state for each share, null for nothing, and what all were paid in millions, for 2023, 2024 and 2025. */
    private static Facts years(String[] each, long... paid) {
        Facts facts = before(company());
        for (int year = 2023; year < 2026; year++) {
            facts.report("10-K", year, "FY", year + 1 + "-02-20").sum("PaymentsOfDividendsCommonStock", year + "-01-01", year + "-12-31", paid[year - 2023] * MILLION);
            if (each[year - 2023] != null) facts.each(DECLARED, year + "-01-01", year + "-12-31", each[year - 2023]);
        }
        return facts;
    }

    @Test void anEstimateThatNeverFitWhatTheCompanyStatesIsNone() {
        List<FundamentalFigure> figures = years(new String[]{"0.20", "0.20", null}, 60, 62, 64).figures();
        assertEquals("0,20", value(figures, "2024"));
        assertEquals("–", value(figures, "2025"), "partners in parts of the company were paid too");
        assertEquals("0,32", value(years(new String[]{"0.20", "0.31", null}, 60, 62, 64).figures(), "2025"), "missed once and met once");
    }

    @Test void whatWasPaidInAYearWithoutADividendIsNone() {
        List<FundamentalFigure> figures = years(new String[]{"30", "0", null}, 6000, 200, 160).figures();
        assertEquals("0,00", value(figures, "2025"), "a year before holders of options got even more");
        assertEquals("25,00", value(years(new String[]{"30", "0", null}, 6000, 200, 5000).figures(), "2025"));
    }

    @Test void whatANewCompanyPaidBeforeItsFirstReportWentToItsFormerOwner() {
        Facts facts = new Facts().report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", "2025-01-01", "2025-12-31", 800 * MILLION)
                .shares("2025-01-01", "2025-12-31", 200 * MILLION).sum("PaymentsOfDividends", "2025-01-01", "2025-12-31", 100 * MILLION);
        assertEquals("–", value(facts.figures(), "2025"));
        assertEquals("0,50", value(facts.report("10-Q", 2025, "Q3", "2025-11-05").sum("NetIncomeLoss", "2025-07-01", "2025-09-30", 200 * MILLION).figures(), "2025"));
    }

    @Test void aYearThatOnlyAQuarterlyReportNamesHasToFitWhatWasPaid() {
        for (String named : List.of("1.34", "3.45")) {
            Facts facts = company();
            in(facts, 4).each(PAID, "2025-01-01", "2025-12-31", named);
            facts.report("10-K", 2025, "FY", "2026-02-20").sum("PaymentsOfDividends", "2025-01-01", "2025-12-31", 700 * MILLION);
            assertEquals(named.equals("1.34") ? "3,50" : "3,45", value(facts.figures(), "2025"));
        }
    }

    @Test void whatAllSharesWerePaidIsARowOfItsOwnForWholeYears() {
        Facts facts = company();
        in(facts, 6).sum("PaymentsOfDividendsCommonStock", "2026-01-01", "2026-09-30", 150 * MILLION);
        List<FundamentalFigure> sums = facts.report("10-K", 2025, "FY", "2026-02-20").sum("PaymentsOfDividendsCommonStock", "2025-01-01", "2025-12-31", 190 * MILLION).figures()
                .stream().filter(figure -> figure.label().equals("Ausschüttungssumme")).toList();
        assertEquals(List.of("2025: 190,0 Mio."), sums.stream().map(figure -> figure.period() + ": " + figure.rawText()).toList());
        assertEquals("Mio. USD", sums.getFirst().unit());
    }

    @Test void whatAForeignCompanyPaidItsOwnersIsFoundUnderEachOfItsNames() {
        for (String name : List.of("DividendsRecognisedAsDistributionsToOwnersOfParent", "DividendsPaidOrdinaryShares", "DividendsPaidToEquityHoldersOfParentClassifiedAsFinancingActivities")) {
            Facts facts = new Facts().report("40-F", 2025, "FY", "2026-03-05").sum("ifrs-full:ProfitLossAttributableToOwnersOfParent", "2025-01-01", "2025-12-31", 900 * MILLION)
                    .sum("ifrs-full:" + name, "2025-01-01", "2025-12-31", 500 * MILLION)
                    .flow("ifrs-full:WeightedAverageShares", "shares", "2025-01-01", "2025-12-31", "250000000", "40-F", 2025, "FY", "2026-03-05");
            assertEquals("2,00", value(facts.figures(), "2025"), name);
        }
    }

    @Test void dividendsTellTheNumberOfSharesWhereEveryClassIsCountedForItself() {
        Facts facts = new Facts().report("10-K", 2025, "FY", "2026-02-20").sum("NetIncomeLoss", "2025-01-01", "2025-12-31", 800 * MILLION)
                .each(DECLARED, "2025-01-01", "2025-12-31", "2.00").sum("PaymentsOfDividendsCommonStock", "2025-01-01", "2025-12-31", 500 * MILLION);
        FundamentalFigure count = shares(facts.figures());
        assertEquals(250 * MILLION, count.baseValue().longValue());
        assertTrue(count.origin().startsWith("geschätzt: alle Dividenden durch die Dividende je Aktie; SEC EDGAR, 10-K vom 20.02.2026"), count.origin());
        facts.shares("2025-01-01", "2025-12-31", 200 * MILLION);
        assertEquals(200 * MILLION, shares(facts.figures()).baseValue().longValue(), "a stated number needs no estimate");
    }

    private static FundamentalFigure shares(List<FundamentalFigure> figures) {
        return figures.stream().filter(figure -> figure.label().equals("Aktien im Umlauf") && figure.period().equals("2025")).findFirst().orElseThrow();
    }

    @Test void preferredSharesAreNotOrdinaryOnesAndPartnersInTheProfitMakeTheSumUseless() {
        Facts facts = company().sum("PaymentsOfDividends", "2025-01-01", "2025-12-31", 260 * MILLION)
                .sum("PreferredStockDividendsIncomeStatementImpact", "2025-01-01", "2025-12-31", 60 * MILLION);
        assertEquals("1,00", value(facts.figures(), "2025"));
        facts.sum("ProfitLoss", "2025-01-01", "2025-12-31", 950 * MILLION);
        assertEquals("–", value(facts.figures(), "2025"));
    }

    @Test void preferredSharesPaidInSharesAreNotOrdinaryOnesEither() {
        Facts facts = company().sum("PaymentsOfDividends", "2025-01-01", "2025-12-31", 55 * MILLION).sum("DividendsPreferredStockStock", "2025-01-01", "2025-12-31", 55 * MILLION);
        assertEquals("0,00", value(facts.figures(), "2025"));
    }
}
