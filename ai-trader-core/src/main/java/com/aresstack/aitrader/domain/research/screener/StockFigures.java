package com.aresstack.aitrader.domain.research.screener;

import java.time.LocalDate;
import java.util.Objects;

/**
 * What a company earns, sells and pays out, in numbers that only need a price to become the usual ratios. Everything
 * unknown is {@code NaN} and never zero, except the dividend of a company that is known to pay none.
 *
 * @param currency         currency of all amounts
 * @param asOf             last day of the newest period the figures cover, null when the source names none
 * @param shares           shares outstanding
 * @param marketCap        the provider's own market value; used only when the number of shares is unknown
 * @param netIncome        profit of the last twelve months, or of the last fiscal year where no quarters are known
 * @param revenue          revenue of the same time
 * @param netIncomeGrowth  profit of the newest quarter (or year) against the one a year earlier, in percent
 * @param revenueGrowth    the same for the revenue
 * @param dividend         dividends per share of the last twelve months
 * @param equity           equity at {@code asOf}
 * @param source           where the numbers come from, as the user reads it
 */
public record StockFigures(String isin, String currency, LocalDate asOf, double shares, double marketCap, double netIncome,
                           double revenue, double netIncomeGrowth, double revenueGrowth, double dividend, double equity,
                           String source) {
    public StockFigures {
        Objects.requireNonNull(isin, "isin");
        currency = currency == null ? "" : currency.strip();
        source = source == null ? "" : source;
    }

    /**
     * The same company with its amounts in another currency, so that they fit to the price of its share. Shares and growth
     * stay as they are.
     *
     * @param rate value of one unit of {@link #currency} in the other one; NaN when unknown, the amounts are unknown then too
     */
    public StockFigures in(String other, double rate) {
        if (currency.isEmpty() || currency.equalsIgnoreCase(other)) return this;
        return new StockFigures(isin, other, asOf, shares, marketCap * rate, netIncome * rate, revenue * rate, netIncomeGrowth, revenueGrowth,
                dividend * rate, equity * rate, source);
    }

    /** Market value at this price. */
    public double marketCap(double price) {
        return Double.isNaN(shares) ? marketCap : shares * price;
    }

    /** Price-earnings ratio; unknown for a company that makes a loss. */
    public double priceEarnings(double price) {
        return positive(marketCap(price), netIncome);
    }

    public double priceSales(double price) {
        return positive(marketCap(price), revenue);
    }

    public double priceBook(double price) {
        return positive(marketCap(price), equity);
    }

    /** Dividends of the last twelve months in percent of the price. */
    public double dividendYield(double price) {
        return price > 0 ? dividend / price * 100 : Double.NaN;
    }

    /** What remains of the revenue as profit, in percent. */
    public double netMargin() {
        return revenue > 0 ? netIncome / revenue * 100 : Double.NaN;
    }

    private static double positive(double value, double base) {
        return base > 0 ? value / base : Double.NaN;
    }
}
