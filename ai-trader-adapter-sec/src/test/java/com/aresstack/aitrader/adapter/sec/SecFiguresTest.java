package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.company.QuarterResults;
import com.aresstack.aitrader.domain.FundamentalFigure;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic figures in the layout of the SEC's structured company data; the company and its numbers are invented. */
class SecFiguresTest {
    private static String value(List<FundamentalFigure> figures, String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst()
                .map(FundamentalFigure::rawText).orElse("–");
    }

    private static String origin(List<FundamentalFigure> figures, String label, String period) {
        return figures.stream().filter(figure -> figure.label().equals(label) && figure.period().equals(period)).findFirst().orElseThrow().origin();
    }

    /** A company whose fiscal year ends in January and is named after the year it ends in; four quarters of the year after. */
    private static Facts twoYears() {
        return new Facts()
                .flow("Revenues", "USD", "2024-01-29", "2025-01-26", "40000000000", "10-K", 2025, "FY", "2025-02-26")
                .flow("Revenues", "USD", "2025-01-27", "2026-01-25", "52000000000", "10-K", 2026, "FY", "2026-02-25")
                .flow("Revenues", "USD", "2025-01-27", "2025-04-27", "10000000000", "10-Q", 2026, "Q1", "2025-05-28")
                .flow("Revenues", "USD", "2025-04-28", "2025-07-27", "12000000000", "10-Q", 2026, "Q2", "2025-08-27")
                .flow("Revenues", "USD", "2025-01-27", "2025-07-27", "22000000000", "10-Q", 2026, "Q2", "2025-08-27")
                .flow("Revenues", "USD", "2025-07-28", "2025-10-26", "14000000000", "10-Q", 2026, "Q3", "2025-11-19")
                .flow("Revenues", "USD", "2025-01-27", "2025-10-26", "36000000000", "10-Q", 2026, "Q3", "2025-11-19")
                .flow("Revenues", "USD", "2026-01-26", "2026-04-26", "17000000000", "10-Q", 2027, "Q1", "2026-05-20")
                .flow("NetIncomeLoss", "USD", "2024-01-29", "2025-01-26", "8000000000", "10-K", 2025, "FY", "2025-02-26")
                .flow("NetIncomeLoss", "USD", "2025-01-27", "2026-01-25", "13000000000", "10-K", 2026, "FY", "2026-02-25");
    }

    @Test void readsFiscalYearsQuartersAndTheLastTwelveMonths() {
        List<FundamentalFigure> figures = twoYears()
                .flow("NetCashProvidedByUsedInOperatingActivities", "USD", "2025-01-27", "2026-01-25", "15000000000", "10-K", 2026, "FY", "2026-02-25")
                .flow("PaymentsToAcquirePropertyPlantAndEquipment", "USD", "2025-01-27", "2026-01-25", "1500000000", "10-K", 2026, "FY", "2026-02-25")
                .at("StockholdersEquity", "USD", "2026-01-25", "30000000000", "10-K", 2026, "FY", "2026-02-25")
                .at("Assets", "USD", "2026-01-25", "60000000000", "10-K", 2026, "FY", "2026-02-25").figures();
        assertEquals("40,00 Mrd.", value(figures, "Umsatz", "2025"), "the year is counted as the company counts it");
        assertEquals("52,00 Mrd.", value(figures, "Umsatz", "2026"));
        assertEquals("10,00 Mrd.", value(figures, "Umsatz", "Q1 2026"));
        assertEquals("16,00 Mrd.", value(figures, "Umsatz", "Q4 2026"), "no company reports its fourth quarter on its own");
        assertTrue(origin(figures, "Umsatz", "Q4 2026").startsWith("berechnet"), origin(figures, "Umsatz", "Q4 2026"));
        assertEquals("17,00 Mrd.", value(figures, "Umsatz", "Q1 2027"), "the running year continues the count");
        assertEquals("59,00 Mrd.", value(figures, "Umsatz", "letzte 12 Monate"));
        assertEquals("SEC EDGAR, 10-Q vom 20.05.2026, Quartal bis 26.04.2026", origin(figures, "Umsatz", "Q1 2027"));
        assertEquals("25,0", value(figures, "Nettomarge", "2026"));
        assertEquals("13,50 Mrd.", value(figures, "Freier Cashflow", "2026"));
        assertEquals("50,0", value(figures, "Eigenkapitalquote", "2026"));
        FundamentalFigure revenue = figures.get(0);
        assertEquals("2026", revenue.period(), "the newest year stands first");
        assertEquals("Mrd. USD", revenue.unit());
        assertEquals(0, new java.math.BigDecimal("52000000000").compareTo(revenue.baseValue()));
    }

    @Test void theLastQuartersNameTheirRealEndAndTheCompanysOwnCounting() {
        Facts facts = twoYears()
                .flow("EarningsPerShareDiluted", "USD/shares", "2025-01-27", "2026-01-25", "1.30", "10-K", 2026, "FY", "2026-02-25")
                .flow("EarningsPerShareDiluted", "USD/shares", "2025-01-27", "2025-10-26", "0.90", "10-Q", 2026, "Q3", "2025-11-19")
                .flow("EarningsPerShareDiluted", "USD/shares", "2026-01-26", "2026-04-26", "0.45", "10-Q", 2027, "Q1", "2026-05-20");
        List<QuarterResults.Reported> quarters = new SecFigures().add(facts.body()).results(4);
        assertEquals(4, quarters.size());
        QuarterResults.Reported newest = quarters.getFirst();
        assertEquals(List.of(2027, 1, LocalDate.of(2026, 4, 26), "USD"), List.of(newest.year(), newest.quarter(), newest.end(), newest.currency()));
        assertEquals(0, new java.math.BigDecimal("0.45").compareTo(newest.earningsPerShare()));
        assertEquals(0, new java.math.BigDecimal("17000000000").compareTo(newest.revenue()));
        QuarterResults.Reported fourth = quarters.get(1);
        assertEquals(List.of(2026, 4, LocalDate.of(2026, 1, 25)), List.of(fourth.year(), fourth.quarter(), fourth.end()));
        assertEquals(0, new java.math.BigDecimal("0.40").compareTo(fourth.earningsPerShare()), "the year less its first nine months");
        assertNull(quarters.get(3).earningsPerShare(), "nothing is made up where the company states nothing");
        assertEquals(List.of(), new SecFigures().add("{\"entityName\":\"Demo\",\"facts\":{}}").results(4));
    }

    @Test void aLaterCorrectionOfTheSamePeriodCounts() {
        List<FundamentalFigure> figures = twoYears()
                .flow("Revenues", "USD", "2024-01-29", "2025-01-26", "39000000000", "10-K", 2026, "FY", "2026-02-25").figures();
        assertEquals("39,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertTrue(origin(figures, "Umsatz", "2025").contains("10-K vom 25.02.2026"));
    }

    @Test void perShareValuesFromBeforeASplitCountTodaysShares() {
        List<FundamentalFigure> figures = twoYears()
                .flow("EarningsPerShareDiluted", "USD/shares", "2024-01-29", "2025-01-26", "8.00", "10-K", 2025, "FY", "2025-02-26")
                .flow("EarningsPerShareDiluted", "USD/shares", "2025-01-27", "2026-01-25", "1.30", "10-K", 2026, "FY", "2026-02-25")
                .flow("WeightedAverageNumberOfDilutedSharesOutstanding", "shares", "2024-01-29", "2025-01-26", "1000000000", "10-K", 2025, "FY", "2025-02-26")
                .flow("WeightedAverageNumberOfDilutedSharesOutstanding", "shares", "2024-01-29", "2025-01-26", "10000000000", "10-K", 2026, "FY", "2026-02-25")
                .flow("WeightedAverageNumberOfDilutedSharesOutstanding", "shares", "2025-01-27", "2026-01-25", "10010000000", "10-K", 2026, "FY", "2026-02-25").figures();
        assertEquals("0,80", value(figures, "Ergebnis je Aktie", "2025"));
        assertEquals("1,30", value(figures, "Ergebnis je Aktie", "2026"));
        assertEquals("10,00 Mrd.", value(figures, "Aktien im Umlauf", "2025"));
        assertTrue(origin(figures, "Aktien im Umlauf", "2025").startsWith("gewichteter Durchschnitt"));
    }

    @Test void aDividendStatedPerQuarterIsNotTakenForTheYear() {
        Facts facts = twoYears();
        for (String[] quarter : new String[][]{{"2025-01-27", "2025-04-27", "Q1", "2025-05-28"}, {"2025-04-28", "2025-07-27", "Q2", "2025-08-27"},
                {"2025-07-28", "2025-10-26", "Q3", "2025-11-19"}}) {
            facts.flow("CommonStockDividendsPerShareDeclared", "USD/shares", quarter[0], quarter[1], "0.50", "10-Q", 2026, quarter[2], quarter[3]);
        }
        List<FundamentalFigure> wrong = facts.flow("CommonStockDividendsPerShareDeclared", "USD/shares", "2025-01-27", "2026-01-25", "0.50",
                "10-K", 2026, "FY", "2026-02-25").figures();
        assertEquals("0,50", value(wrong, "Dividende je Aktie", "Q3 2026"));
        assertEquals("0,50", value(wrong, "Dividende je Aktie", "Q4 2026"), "three quarters already add up to more, so it is that of the last one");
        assertEquals("2,00", value(wrong, "Dividende je Aktie", "2026"));
        List<FundamentalFigure> corrected = facts.flow("CommonStockDividendsPerShareDeclared", "USD/shares", "2025-01-27", "2026-01-25", "2.05",
                "10-K", 2026, "FY", "2026-03-25").figures();
        assertEquals("2,05", value(corrected, "Dividende je Aktie", "2026"));
    }

    @Test void aForeignCompanyKeepsItsCurrencyAndHasNoQuarters() {
        List<FundamentalFigure> figures = new Facts()
                .flow("ifrs-full:Revenue", "EUR", "2024-01-01", "2024-12-31", "30000000000", "20-F", 2024, "FY", "2025-02-27")
                .flow("ifrs-full:Revenue", "EUR", "2025-01-01", "2025-12-31", "33000000000", "20-F", 2025, "FY", "2026-02-26")
                .flow("ifrs-full:Revenue", "USD", "2025-01-01", "2025-12-31", "36000000000", "20-F", 2025, "FY", "2026-02-26")
                .flow("ifrs-full:Revenue", "EUR", "2025-04-01", "2025-06-30", "8000000000", "6-K", 2025, "Q2", "2025-07-26")
                .flow("ifrs-full:ProfitLossAttributableToOwnersOfParent", "EUR", "2025-01-01", "2025-12-31", "4000000000", "20-F", 2025, "FY", "2026-02-26")
                .flow("ifrs-full:DilutedEarningsLossPerShare", "EUR/shares", "2025-01-01", "2025-12-31", "3.40", "20-F", 2025, "FY", "2026-02-26").figures();
        assertEquals("33,00 Mrd.", value(figures, "Umsatz", "2025"));
        assertEquals("Mrd. EUR", figures.get(0).unit());
        assertTrue(figures.stream().noneMatch(figure -> figure.period().startsWith("Q")), "a single quarter is no series");
        assertTrue(origin(figures, "Ergebnis je Aktie", "2025").endsWith("je Stammaktie, nicht je ADR"));
    }

    /** Two fiscal years up to the end of March, and what was filed in between under a form for anything a foreign company tells its shareholders. */
    private static Facts fromAbroad() {
        Facts facts = new Facts();
        for (int year = 2025; year <= 2026; year++) {
            facts.report("20-F", year, "FY", year + "-05-26").sum("Revenues", (year - 1) + "-04-01", year + "-03-31", (year - 2020) * 800_000_000L)
                    .each("EarningsPerShareDiluted", (year - 1) + "-04-01", year + "-03-31", "0.80");
        }
        return facts;
    }

    @Test void aCompanyFromAbroadThatReportsEveryQuarterAsDataHasQuarters() {
        Facts facts = fromAbroad();
        String[][] quarters = {{"2025-04-01", "2025-06-30", "2025-07-30"}, {"2025-07-01", "2025-09-30", "2025-11-05"}, {"2025-10-01", "2025-12-31", "2026-02-04"},
                {"2026-04-01", "2026-06-30", "2026-07-29"}};
        for (String[] quarter : quarters) {
            facts.report("6-K", 2026, "Q1", quarter[2]).sum("Revenues", quarter[0], quarter[1], 1_100_000_000L).each("EarningsPerShareDiluted", quarter[0], quarter[1], "0.21");
        }
        List<FundamentalFigure> figures = facts.sum("Revenues", "2025-04-01", "2025-12-31", 3_300_000_000L).figures();
        assertEquals("4,80 Mrd.", value(figures, "Umsatz", "2026"));
        assertEquals("1,10 Mrd.", value(figures, "Umsatz", "Q1 2027"));
        assertEquals("1,50 Mrd.", value(figures, "Umsatz", "Q4 2026"), "the year less its first nine months");
        assertEquals("4,80 Mrd.", value(figures, "Umsatz", "letzte 12 Monate"));
        assertTrue(origin(figures, "Ergebnis je Aktie", "Q1 2027").startsWith("SEC EDGAR, 6-K vom 29.07.2026, Quartal bis 30.06.2026"));
    }

    @Test void reportsAboutHalfAYearAndQuartersOfYearsAgoMakeNoRow() {
        List<FundamentalFigure> figures = fromAbroad().report("6-K", 2025, "Q3", "2025-02-05").sum("Revenues", "2024-10-01", "2024-12-31", 900_000_000L)
                .report("6-K", 2027, "Q2", "2026-11-04").sum("Revenues", "2026-04-01", "2026-09-30", 2_400_000_000L).figures();
        assertEquals(List.of("2026", "2025"), figures.stream().map(FundamentalFigure::period).distinct().toList());
    }

    @Test void aNewCompanyShowsItsQuartersBeforeItsFirstAnnualReport() {
        Facts facts = new Facts();
        for (int year = 2025; year <= 2026; year++) {
            facts.report("10-Q", 2026, "Q2", "2026-08-05").sum("Revenues", year + "-04-01", year + "-06-30", (year - 2020) * 100_000_000L)
                    .sum("Revenues", year + "-01-01", year + "-06-30", (year - 2020) * 190_000_000L);
            facts.report("10-Q", 2026, "Q3", "2026-10-28").sum("Revenues", year + "-07-01", year + "-09-30", (year - 2020) * 110_000_000L)
                    .sum("Revenues", year + "-01-01", year + "-09-30", (year - 2020) * 300_000_000L);
        }
        List<FundamentalFigure> figures = facts.at("Assets", "USD", "2025-12-31", "5000000000", "10-Q", 2026, "Q2", "2026-08-05").figures();
        assertEquals("660,0 Mio.", value(figures, "Umsatz", "Q3 2026"));
        assertEquals("500,0 Mio.", value(figures, "Umsatz", "Q2 2025"));
        assertEquals("5,00 Mrd.", value(figures, "Bilanzsumme", "2025"), "the balance its first year began with");
        assertEquals("–", value(figures, "Umsatz", "2025"));
        assertEquals("–", value(figures, "Umsatz", "letzte 12 Monate"));
    }

    @Test void aShareCountThatLostADigitIsPassedOver() {
        List<FundamentalFigure> figures = twoYears()
                .flow("WeightedAverageNumberOfDilutedSharesOutstanding", "shares", "2025-01-27", "2026-01-25", "2000000000", "10-K", 2026, "FY", "2026-02-25")
                .at("dei:EntityCommonStockSharesOutstanding", "shares", "2026-02-20", "195000000", "10-K", 2026, "FY", "2026-02-25")
                .at("CommonStockSharesOutstanding", "shares", "2026-01-25", "1950000000", "10-K", 2026, "FY", "2026-02-25").figures();
        assertEquals("1,95 Mrd.", value(figures, "Aktien im Umlauf", "2026"));
    }

    @Test void figuresNoLongerStatedAreLeftOutAndEarlierNumbersOfTheCompanyJoin() {
        Facts before = new Facts();
        for (int year = 2020; year <= 2023; year++) {
            before.flow("Revenues", "USD", year + "-01-01", year + "-12-31", (year - 2000) + "000000000", "10-K", year, "FY", (year + 1) + "-02-20")
                    .at("LongTermDebt", "USD", year + "-12-31", "5000000000", "10-K", year, "FY", (year + 1) + "-02-20");
        }
        Facts after = new Facts();
        for (int year = 2024; year <= 2026; year++) {
            after.flow("Revenues", "USD", year + "-01-01", year + "-12-31", (year - 2000) + "000000000", "10-K", year, "FY", (year + 1) + "-02-20");
        }
        SecFigures reader = new SecFigures().add(after.body()).add(before.body());
        List<FundamentalFigure> figures = reader.figures();
        assertEquals("20,00 Mrd.", value(figures, "Umsatz", "2020"));
        assertEquals("26,00 Mrd.", value(figures, "Umsatz", "2026"));
        assertTrue(figures.stream().noneMatch(figure -> figure.label().equals("Finanzschulden")), "last stated for 2023");
        assertEquals(LocalDate.of(2027, 2, 20), reader.newestReport());
    }

    @Test void saysPlainlyWhenThereIsNothingOrNothingReadable() {
        assertTrue(new SecFigures().add("{\"entityName\":\"Demo\",\"facts\":{}}").figures().isEmpty());
        assertThrows(IllegalStateException.class, () -> new SecFigures().add("<html>"));
    }
}
