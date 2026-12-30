package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An invented company page read as the numbers a screener sorts by. */
class CompanyPageFiguresTest {
    /** One euro is 1.25 dollars, 0.80 pounds or 160 yen. */
    private static final CurrencyRates RATES = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
            List.of(LocalDate.of(2031, 3, 3)), Map.of("USD", new double[]{1.25}, "GBP", new double[]{0.8}, "JPY", new double[]{160}))),
            Clock.fixed(Instant.parse("2031-03-03T17:00:00Z"), ZoneId.of("Europe/Berlin")), Runnable::run);

    /** How often an amount stayed unknown for want of a rate. */
    private int late;

    private static FundamentalFigure row(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, value == null ? null : new BigDecimal(value), unit, period.endsWith("e") ? Kind.ESTIMATE
                : period.isEmpty() ? Kind.CURRENT : Kind.HISTORICAL, null);
    }

    private static SecurityFundamentals page(Map<String, String> attributes, FundamentalFigure... rows) {
        return page("XX0000000001", attributes, rows);
    }

    private static SecurityFundamentals page(String isin, Map<String, String> attributes, FundamentalFigure... rows) {
        return new SecurityFundamentals(isin, "", "Demo AG", Instant.EPOCH, "Testquelle", "", DataAvailability.AVAILABLE, true,
                new CompanyProfile("Demo AG", "", "", "", "", attributes), List.of(rows), List.of(), null);
    }

    private Optional<StockFigures> read(SecurityFundamentals page) {
        return read(page, RATES);
    }

    private Optional<StockFigures> read(SecurityFundamentals page, CurrencyRates rates) {
        return CompanyPageFigures.of(page, rates, () -> late++);
    }

    @Test void aWholePageBecomesRatiosThatMoveWithThePrice() {
        StockFigures figures = read(page(Map.of(), row("Marktkapital.", "", "5", "Mrd. EUR"), row("Umsatz", "2029", "1000", "Mio. EUR"),
                row("Umsatz", "2030", "1100", "Mio. EUR"), row("Umsatz", "2031e", "1300", "Mio. EUR"), row("Jahresüberschuss", "2029", "200", "Mio. EUR"),
                row("Jahresüberschuss", "2030", "250", "Mio. EUR"), row("Ergebnis je Aktie", "2030", "2.50", "EUR"),
                row("Dividende je Aktie", "2030", "1.20", "EUR"), row("Eigenkapital", "2030", "1", "Mrd. EUR"))).orElseThrow();
        assertEquals(100e6, figures.shares(), 1);
        assertEquals("EUR", figures.currency());
        assertEquals(LocalDate.of(2030, 12, 31), figures.asOf());
        assertEquals(20, figures.priceEarnings(50), 1e-9);
        assertEquals(6e9, figures.marketCap(60), 1);
        assertEquals(25, figures.netIncomeGrowth(), 1e-9);
        assertEquals(10, figures.revenueGrowth(), 1e-9);
        assertEquals(2.4, figures.dividendYield(50), 1e-9);
        assertEquals("Testquelle", figures.source());
    }

    /** Year, last quarter and the one a year before, and the last twelve months, as the reports of an American company give them. */
    private static List<FundamentalFigure> reported(String label, String unit, String year, String quarter, String yearAgo, String twelveMonths) {
        return Stream.of(new String[]{"2029", year, "Geschäftsjahr bis 31.12.2029"}, new String[]{"Q3 2030", quarter, "Quartal bis 28.09.2030"},
                        new String[]{"Q3 2029", yearAgo, "Quartal bis 29.09.2029"}, new String[]{"letzte 12 Monate", twelveMonths, "Summe der vier Quartale bis 28.09.2030"})
                .filter(row -> row[1] != null).map(row -> new FundamentalFigure(label, row[0], new BigDecimal(row[1]), unit, Kind.HISTORICAL, null, "Testquelle, " + row[2])).toList();
    }

    private static SecurityFundamentals american(List<List<FundamentalFigure>> rows) {
        return page("US0000000002", Map.of(), rows.stream().flatMap(List::stream).toArray(FundamentalFigure[]::new));
    }

    @Test void whoReportsQuartersIsMeasuredByTheLastTwelveMonths() {
        StockFigures figures = read(american(List.of(reported("Umsatz", "Mio. USD", "1000", "330", "300", "1200"), reported("Jahresüberschuss", "Mio. USD", "100", "40", "25", "130"),
                reported("Aktien im Umlauf", "Mio. Stück", "50", "48", "51", null), reported("Dividende je Aktie", "USD", "1", "0.3", "0.25", "1.10"),
                reported("Eigenkapital", "Mio. USD", "500", "620", "480", null)))).orElseThrow();
        assertEquals(LocalDate.of(2030, 9, 28), figures.asOf(), "the last day of the newest quarter");
        assertEquals(130e6, figures.netIncome(), 1);
        assertEquals(1_200e6, figures.revenue(), 1);
        assertEquals(60, figures.netIncomeGrowth(), 1e-9, "the quarter against the same one a year before");
        assertEquals(10, figures.revenueGrowth(), 1e-9);
        assertEquals(48e6, figures.shares(), 1);
        assertEquals(1.10, figures.dividend(), 1e-9);
        assertEquals(620e6, figures.equity(), 1);
        assertEquals("USD", figures.currency());
    }

    @Test void profitAndRevenueAreAlwaysOfTheSameTime() {
        StockFigures figures = read(american(List.of(reported("Umsatz", "Mio. USD", "1000", "330", "300", "1200"),
                reported("Jahresüberschuss", "Mio. USD", "100", "40", "25", null)))).orElseThrow();
        assertEquals(10, figures.netMargin(), 1e-9, "the profit of a year by the revenue of that year");
        assertEquals(60, figures.netIncomeGrowth(), 1e-9);
    }

    @Test void withoutTheQuarterAYearBeforeTheYearsTellTheGrowth() {
        StockFigures figures = read(american(List.of(reported("Umsatz", "Mio. USD", "1000", "330", null, "1200"), List.of(row("Umsatz", "2028", "800", "Mio. USD")),
                reported("Jahresüberschuss", "Mio. USD", "100", "40", "-25", "130")))).orElseThrow();
        assertEquals(25, figures.revenueGrowth(), 1e-9);
        assertTrue(Double.isNaN(figures.netIncomeGrowth()), "nothing grows from a loss by so many percent");
    }

    @Test void aNewCompanyIsKnownByItsSizeBeforeItsFirstYearIsOver() {
        StockFigures figures = read(american(List.of(reported("Jahresüberschuss", "Mio. USD", null, "40", "25", null), reported("Umsatz", "Mio. USD", null, "330", "300", null),
                reported("Aktien im Umlauf", "Mio. Stück", null, "48", null, null), reported("Eigenkapital", "Mio. USD", null, "620", null, null)))).orElseThrow();
        assertEquals(48e6, figures.shares(), 1);
        assertEquals(620e6, figures.equity(), 1);
        assertEquals("USD", figures.currency());
        assertTrue(Double.isNaN(figures.netIncome()) && Double.isNaN(figures.revenue()), "a quarter is no year");
        assertEquals(60, figures.netIncomeGrowth(), 1e-9);
    }

    @Test void theStatedNumberOfSharesCountsFirst() {
        StockFigures figures = read(page(Map.of("Aktien im Umlauf", "1.250,5 Mio."), row("Ergebnis je Aktie", "2030", "2", "EUR"))).orElseThrow();
        assertEquals(1_250.5e6, figures.shares(), 1);
        assertEquals(2_501e6, figures.netIncome(), 1);
    }

    @Test void whatThePageDoesNotSayStaysUnknown() {
        StockFigures figures = read(page(Map.of(), row("Marktkapital.", "", "5", "Mrd. EUR"))).orElseThrow();
        assertEquals(5e9, figures.marketCap(123), 1, "the page's own value while the number of shares is unknown");
        assertTrue(Double.isNaN(figures.priceEarnings(10)) && Double.isNaN(figures.dividendYield(10)) && Double.isNaN(figures.netIncomeGrowth()));
        assertTrue(read(page(Map.of(), row("KGV", "2030", "12", ""))).isEmpty());
        assertTrue(read(null).isEmpty());
        assertEquals(0, late, "nothing here needs a rate");
    }

    /** Worth 8 billion euros, 200 million shares, profit 500 million dollars, which is 400 million euros. */
    private static SecurityFundamentals reportsInDollars() {
        return page(Map.of(), row("Marktkapital.", "", "8", "Mrd. EUR"), row("Umsatz", "2029", "1600", "Mio. USD"), row("Umsatz", "2030", "2000", "Mio. USD"),
                row("Jahresüberschuss", "2029", "400", "Mio. USD"), row("Jahresüberschuss", "2030", "500", "Mio. USD"), row("Ergebnis je Aktie", "2030", "2.50", "USD"),
                row("Dividende je Aktie", "2030", "0.50", "USD"), row("Eigenkapital", "2030", "4", "Mrd. USD"));
    }

    @Test void whatACompanyReportsInDollarsIsSetAgainstItsValueInEuros() {
        StockFigures figures = read(reportsInDollars()).orElseThrow();
        assertEquals("EUR", figures.currency());
        assertEquals(200e6, figures.shares(), 1);
        assertEquals(400e6, figures.netIncome(), 1);
        assertEquals(20, figures.priceEarnings(40), 1e-9, "8 billion by 400 million; dividing euros by dollars would say 16");
        assertEquals(5, figures.priceSales(40), 1e-9);
        assertEquals(2.5, figures.priceBook(40), 1e-9);
        assertEquals(1, figures.dividendYield(40), 1e-9);
        assertEquals(25, figures.netIncomeGrowth(), 1e-9, "growth is the company's own, whatever the dollar did");
        assertEquals(25, figures.netMargin(), 1e-9);
        assertEquals(0, late);
    }

    @Test void aCompanyThatReportsInYenIsNotACheapOne() {
        StockFigures figures = read(page(Map.of(), row("Marktkapital.", "", "16", "Mrd. EUR"), row("Jahresüberschuss", "2030", "160", "Mrd. JPY"),
                row("Ergebnis je Aktie", "2030", "200", "JPY"))).orElseThrow();
        assertEquals(800e6, figures.shares(), 1);
        assertEquals(16, figures.priceEarnings(20), 1e-9, "not 0.1");
    }

    @Test void profitInPoundsAndProfitPerShareInPenceGiveTheNumberOfShares() {
        StockFigures figures = read(page(Map.of(), row("Marktkapital.", "", "10", "Mrd. EUR"), row("Jahresüberschuss", "2030", "400", "Mio. GBP"),
                row("Ergebnis je Aktie", "2030", "40", "Pence"))).orElseThrow();
        assertEquals(1e9, figures.shares(), 1);
        assertEquals(500e6, figures.netIncome(), 1);
    }

    @Test void withoutARateNoRatioIsBetterThanAWrongOne() {
        StockFigures figures = read(reportsInDollars(), CurrencyRates.none()).orElseThrow();
        assertEquals("EUR", figures.currency());
        assertEquals(8e9, figures.marketCap(40), 1);
        assertTrue(Double.isNaN(figures.priceEarnings(40)) && Double.isNaN(figures.priceSales(40)) && Double.isNaN(figures.priceBook(40))
                && Double.isNaN(figures.dividendYield(40)));
        assertEquals(25, figures.revenueGrowth(), 1e-9);
        assertTrue(late > 0, "the caller asks again when the rate is there");
    }

    @Test void withoutAMarketValueTheFiguresStayInTheirOwnCurrency() {
        StockFigures figures = read(page(Map.of(), row("Jahresüberschuss", "2030", "500", "Mio. USD"), row("Ergebnis je Aktie", "2030", "2.50", "USD")),
                CurrencyRates.none()).orElseThrow();
        assertEquals("USD", figures.currency());
        assertEquals(500e6, figures.netIncome(), 1);
        assertEquals(20, figures.priceEarnings(50), 1e-9);
        assertEquals(0, late);
    }

    /** One receipt stands for several shares here; its price has nothing to do with the profit of one share. */
    @Test void ofADepositaryReceiptOnlyTheWholeCompanyCompares() {
        FundamentalFigure[] rows = {row("Marktkapital.", "", "16", "Mrd. EUR"), row("Jahresüberschuss", "2030", "160", "Mrd. JPY"),
                row("Ergebnis je Aktie", "2030", "200", "JPY"), row("Dividende je Aktie", "2030", "40", "JPY")};
        StockFigures receipt = read(page("US0000000001", Map.of("Aktien im Umlauf", "800 Mio."), rows)).orElseThrow();
        assertEquals(16, receipt.priceEarnings(200), 1e-9);
        assertEquals(16e9, receipt.marketCap(200), 1, "not 800 million receipts");
        assertTrue(Double.isNaN(receipt.shares()) && Double.isNaN(receipt.dividendYield(200)));
        StockFigures american = read(page("US0000000002", Map.of(), row("Jahresüberschuss", "2030", "500", "Mio. USD"),
                row("Ergebnis je Aktie", "2030", "2.50", "USD"), row("Dividende je Aktie", "2030", "1", "USD"))).orElseThrow();
        assertEquals(200e6, american.shares(), 1, "a company at home in the USA is a share");
        assertEquals(2, american.dividendYield(50), 1e-9);
    }
}
