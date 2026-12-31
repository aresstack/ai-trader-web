package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.BusinessTrend.Kind;
import org.junit.jupiter.api.Test;

import static com.aresstack.aitrader.application.briefing.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

class BusinessTrendTest {
    @Test void aGrowingCompanyIsDescribedInFourRows() {
        BusinessTrend trend = BusinessTrend.of(figures(join(years("Umsatz", "Mrd. USD", 10, 12, 14, 17, 20),
                years("Jahresüberschuss", "Mrd. USD", 1, 1.4, 2, 2.6, 4), years("Finanzschulden", "Mrd. USD", 6, 5, 5, 4, 3))));
        assertEquals("Ja, Umsatz und Gewinn wachsen", trend.answer());
        assertEquals("Umsatz und Gewinn wachsen", trend.finding(), "where nobody asked");
        assertEquals(java.util.List.of(Kind.REVENUE, Kind.PROFIT, Kind.MARGIN, Kind.DEBT), trend.rows().stream().map(BusinessTrend.Row::kind).toList());
        BusinessTrend.Row revenue = trend.row(Kind.REVENUE).orElseThrow();
        assertEquals("wächst kräftig", revenue.word());
        assertEquals("20 Mrd. $", revenue.value());
        assertEquals("+17,6 % zum Vorjahr", revenue.change());
        BusinessTrend.Row margin = trend.row(Kind.MARGIN).orElseThrow();
        assertEquals("20 %", margin.value());
        assertEquals("sehr gut", margin.word());
        assertEquals("", margin.change());
        assertEquals("gering", trend.row(Kind.DEBT).orElseThrow().word(), "less than a year's profit");
    }

    @Test void onlyTheLastFiveReportedYearsAreShownAndEstimatesNever() {
        BusinessTrend trend = BusinessTrend.of(figures(join(years("Umsatz", "Mio. EUR", 90, 95, 100, 100, 101, 99, 100),
                new com.aresstack.aitrader.domain.FundamentalFigure[]{figure("Umsatz", "2026e", "300", "Mio. EUR")})));
        BusinessTrend.Row revenue = trend.row(Kind.REVENUE).orElseThrow();
        assertEquals(5, revenue.bars().size());
        assertEquals("2025", revenue.last().time());
        assertEquals("2025", revenue.last().when());
        assertFalse(trend.quarters());
        assertEquals("steht", revenue.word());
        assertEquals("Der Umsatz steht", trend.answer());
    }

    @Test void lossesAreCounted() {
        BusinessTrend trend = BusinessTrend.of(figures(join(years("Umsatz", "Mio. USD", 100, 130, 170), years("Jahresüberschuss", "Mio. USD", 5, -10, -20))));
        assertEquals("Wächst, macht aber Verlust", trend.answer());
        assertEquals(trend.answer(), trend.finding());
        assertEquals("seit 2 Jahren Verlust", trend.row(Kind.PROFIT).orElseThrow().word());
        assertEquals("nichts bleibt übrig", trend.row(Kind.MARGIN).orElseThrow().word());
        assertEquals("wieder im Plus", BusinessTrend.of(figures(years("Jahresüberschuss", "Mio. USD", -5, -10, 3))).row(Kind.PROFIT).orElseThrow().word());
    }

    @Test void withoutADebtRowTheBalanceSheetAnswers() {
        BusinessTrend trend = BusinessTrend.of(figures(join(years("Eigenkapital", "Mio. EUR", 40, 40), years("Bilanzsumme", "Mio. EUR", 100, 100))));
        BusinessTrend.Row debt = trend.row(Kind.DEBT).orElseThrow();
        assertEquals("60 Mio. €", debt.value());
        assertEquals("tragbar", debt.word(), "forty percent of the balance sheet belong to the company");
        assertTrue(BusinessTrend.of(figures()).isEmpty());
    }

    @Test void aCompanyWithoutAWholeYearShowsItsLastQuarterBesideTheSameOneAYearBefore() {
        BusinessTrend trend = BusinessTrend.of(figures(figure("Umsatz", "Q3 2026", "150", "Mio. USD"), figure("Umsatz", "Q2 2026", "90", "Mio. USD"), figure("Umsatz", "Q3 2025", "100", "Mio. USD"),
                figure("Jahresüberschuss", "Q3 2026", "30", "Mio. USD"), figure("Jahresüberschuss", "Q2 2026", "-5", "Mio. USD"), figure("Jahresüberschuss", "Q3 2025", "-10", "Mio. USD"),
                figure("Finanzschulden", "2025", "1", "Mio. USD"), figure("Finanzschulden", "Q3 2026", "300", "Mio. USD")));
        assertTrue(trend.quarters());
        assertEquals("Letztes Quartal: Umsatz und Gewinn wachsen", trend.answer());
        assertEquals(trend.answer(), trend.finding());
        BusinessTrend.Row revenue = trend.row(Kind.REVENUE).orElseThrow();
        assertEquals(java.util.List.of("Q3 2025", "Q3 2026"), revenue.bars().stream().map(BusinessTrend.Bar::time).toList());
        assertEquals("im 3. Quartal 2026", revenue.last().when());
        assertEquals("+50 % zum Vorjahr", revenue.change(), "never against the quarter before");
        assertEquals("wieder im Plus", trend.row(Kind.PROFIT).orElseThrow().word());
        assertEquals("20 %", trend.row(Kind.MARGIN).orElseThrow().value());
        BusinessTrend.Row debt = trend.row(Kind.DEBT).orElseThrow();
        assertEquals("300 Mio. $", debt.value(), "what it owes now, not at the end of last year");
        assertEquals(1, debt.bars().size());
        assertEquals("tragbar", debt.word(), "two and a half years at the profit of this quarter");
    }

    /** Four years, then one quarter and the same one a year before; in millions. */
    private static BusinessTrend lately(double[] sold, double[] earned, String soldNow, String soldBefore, String earnedNow, String earnedBefore) {
        return BusinessTrend.of(figures(join(years("Umsatz", "Mio. USD", sold), years("Jahresüberschuss", "Mio. USD", earned), new com.aresstack.aitrader.domain.FundamentalFigure[]{
                figure("Umsatz", "Q1 2026", soldNow, "Mio. USD"), figure("Umsatz", "Q1 2025", soldBefore, "Mio. USD"),
                figure("Jahresüberschuss", "Q1 2026", earnedNow, "Mio. USD"), figure("Jahresüberschuss", "Q1 2025", earnedBefore, "Mio. USD")})));
    }

    private static final double[] GROWING = {100, 120, 140, 160}, EARNING = {10, 13, 16, 20}, SHRINKING = {160, 140, 120, 100}, FALLING = {20, 16, 13, 10}, LOSING = {-5, -6, -7, -8};

    @Test void theNewestQuarterStandsBesideTheSameOneAYearBefore() {
        BusinessTrend trend = lately(GROWING, EARNING, "43.2", "40", "5.6", "5.2");
        assertEquals("Letztes Quartal: Umsatz +8 %, Gewinn +7,7 % zum Vorjahr", trend.lately().text());
        assertEquals("1. Quartal des Geschäftsjahres 2026\nUmsatz 43,2 Mio. $, ein Jahr davor 40 Mio. $\nGewinn 5,6 Mio. $, ein Jahr davor 5,2 Mio. $", trend.lately().numbers());
        assertEquals("Ja, Umsatz und Gewinn wachsen", trend.answer(), "it goes on as before");
        assertEquals("", trend.lately().turn());
        assertFalse(trend.quarters(), "the rows show whole years");

        assertEquals("Letztes Quartal: Umsatz +8 % zum Vorjahr, Verlust statt Gewinn", lately(GROWING, EARNING, "43.2", "40", "-1", "5").lately().text());
        assertEquals("Letztes Quartal: Umsatz +8 % zum Vorjahr, Gewinn statt Verlust", lately(GROWING, EARNING, "43.2", "40", "1", "-5").lately().text());
        assertEquals("Letztes Quartal: Umsatz +8 % zum Vorjahr, weniger Verlust", lately(GROWING, LOSING, "43.2", "40", "-1", "-5").lately().text());
        assertEquals("Letztes Quartal: Umsatz +8 % zum Vorjahr, Gewinn vervielfacht", lately(GROWING, EARNING, "43.2", "40", "5", "1").lately().text());
        assertTrue(BusinessTrend.of(figures(years("Umsatz", "Mio. EUR", 90, 95, 100))).lately().isEmpty(), "a company that reports once a year");
        assertTrue(BusinessTrend.of(figures(join(years("Umsatz", "Mio. EUR", 90, 95, 100), new com.aresstack.aitrader.domain.FundamentalFigure[]{figure("Umsatz", "Q2 2025", "9", "Mio. EUR"),
                figure("Umsatz", "Q2 2024", "8", "Mio. EUR")}))).lately().isEmpty(), "the whole year has been reported since");
    }

    @Test void theAnswerSaysWhatHasTurnedRoundOnlyLately() {
        assertEquals("Umsatz und Gewinn wachsen, zuletzt aber weniger Umsatz und Gewinn", lately(GROWING, EARNING, "36", "40", "3", "5").answer());
        assertEquals("Umsatz und Gewinn wachsen, zuletzt aber weniger Gewinn", lately(GROWING, EARNING, "41", "40", "4", "5").answer());
        assertEquals("Umsatz und Gewinn wachsen, zuletzt aber Verlust", lately(GROWING, EARNING, "41", "40", "-4", "5").answer());
        assertEquals("Ja, Umsatz und Gewinn wachsen", lately(GROWING, EARNING, "39.5", "40", "4.8", "5").answer(), "a little less is chance");
        assertEquals("Umsatz und Gewinn sinken, zuletzt aber mehr Umsatz und Gewinn", lately(SHRINKING, FALLING, "44", "40", "6", "5").answer());
        assertTrue(lately(SHRINKING, FALLING, "44", "40", "6", "5").lately().better());
        assertEquals("Nein, Umsatz und Gewinn sinken", lately(SHRINKING, FALLING, "36", "40", "4", "5").answer());
        assertEquals("Wächst, macht aber Verlust, zuletzt Gewinn", lately(GROWING, LOSING, "44", "40", "1", "-2").answer());
        assertEquals("Umsatz wächst, aber der Gewinn sinkt", lately(GROWING, FALLING, "36", "40", "6", "5").answer(), "one thing better, another worse: the line below says it");
    }

    @Test void twoQuartersWithALossAreNotTwoYears() {
        BusinessTrend trend = BusinessTrend.of(figures(figure("Umsatz", "Q3 2026", "100", "Mio. USD"), figure("Umsatz", "Q3 2025", "100", "Mio. USD"),
                figure("Jahresüberschuss", "Q3 2026", "-20", "Mio. USD"), figure("Jahresüberschuss", "Q3 2025", "-10", "Mio. USD")));
        assertEquals("Letztes Quartal: Umsatz steht, dazu Verlust", trend.answer());
        assertEquals("zuletzt Verlust", trend.row(Kind.PROFIT).orElseThrow().word());
    }

    @Test void marginsNeedBothFiguresInOneCurrency() {
        BusinessTrend trend = BusinessTrend.of(figures(join(years("Umsatz", "Mio. EUR", 100, 100), years("Jahresüberschuss", "Mio. USD", 10, 10))));
        assertTrue(trend.row(Kind.MARGIN).isEmpty());
    }
}
