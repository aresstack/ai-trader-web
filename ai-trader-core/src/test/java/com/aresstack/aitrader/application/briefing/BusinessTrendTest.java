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
