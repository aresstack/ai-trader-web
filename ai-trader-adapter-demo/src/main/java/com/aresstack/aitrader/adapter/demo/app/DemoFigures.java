package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;

import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * The invented business of a demo company, year by year. Sales, profit and dividend come from the company itself; the
 * balance sheet and the cash follow from what is usual in its line of business. Some companies grow, others shrink, some
 * pay their debts back while others borrow more, so that the demo shows good and bad businesses side by side.
 */
final class DemoFigures {
    /**
     * What is usual in a line of business, as shares of the sales or of the balance sheet.
     *
     * @param gross       gross profit of the sales
     * @param turnover    balance sheet total per unit of sales
     * @param equity      own capital of the balance sheet total
     * @param debt        interest-bearing debt of the balance sheet total; 0 for banks and insurers, whose debt means something else
     * @param investments spending on plants and equipment of the sales
     */
    private record Trade(double gross, double turnover, double equity, double debt, double investments) {
    }

    private static final Trade USUAL = new Trade(0.36, 1.0, 0.38, 0.22, 0.05), BANK = new Trade(0, 11, 0.09, 0, 0), INSURER = new Trade(0, 3.4, 0.16, 0, 0);
    private static final Map<String, Trade> TRADES = Map.ofEntries(
            Map.entry("Software", new Trade(0.71, 1.3, 0.55, 0.10, 0.05)), Map.entry("Halbleiter", new Trade(0.56, 1.4, 0.60, 0.13, 0.11)),
            Map.entry("Computer und Geräte", new Trade(0.33, 1.1, 0.40, 0.21, 0.04)), Map.entry("Netzwerk- und Funktechnik", new Trade(0.62, 1.6, 0.45, 0.18, 0.02)),
            Map.entry("Medien und Unterhaltung", new Trade(0.42, 2.0, 0.46, 0.26, 0.06)), Map.entry("Telekommunikation", new Trade(0.52, 2.5, 0.29, 0.44, 0.15)),
            Map.entry("Internet", new Trade(0.78, 1.5, 0.68, 0.08, 0.17)), Map.entry("Online-Handel", new Trade(0.44, 0.9, 0.42, 0.17, 0.09)),
            Map.entry("Autohersteller", new Trade(0.17, 1.4, 0.26, 0.34, 0.07)), Map.entry("Wohnungsbau", new Trade(0.24, 1.1, 0.62, 0.15, 0.01)),
            Map.entry("Restaurants", new Trade(0.40, 1.7, 0.12, 0.55, 0.09)), Map.entry("Reisen und Freizeit", new Trade(0.48, 1.9, 0.24, 0.41, 0.06)),
            Map.entry("Supermärkte", new Trade(0.23, 0.5, 0.34, 0.22, 0.03)), Map.entry("Einzelhandel", new Trade(0.34, 0.7, 0.33, 0.24, 0.03)),
            Map.entry("Biotechnologie", new Trade(0.84, 2.4, 0.61, 0.17, 0.05)), Map.entry("Pharma", new Trade(0.70, 1.9, 0.43, 0.25, 0.05)),
            Map.entry("Medizintechnik", new Trade(0.61, 1.8, 0.54, 0.22, 0.05)), Map.entry("Banken", BANK), Map.entry("Versicherungen", INSURER),
            Map.entry("Krankenversicherer", new Trade(0, 0.8, 0.33, 0, 0.01)), Map.entry("Luftfahrt und Rüstung", new Trade(0.14, 1.1, 0.19, 0.31, 0.02)),
            Map.entry("Eisenbahn", new Trade(0.48, 2.7, 0.27, 0.46, 0.15)), Map.entry("Öl und Gas", new Trade(0.38, 1.2, 0.55, 0.16, 0.10)),
            Map.entry("Gold und Silber", new Trade(0.45, 2.1, 0.62, 0.11, 0.19)), Map.entry("Metalle und Bergbau", new Trade(0.19, 0.9, 0.58, 0.15, 0.06)),
            Map.entry("Versorger", new Trade(0.42, 3.6, 0.29, 0.43, 0.27)), Map.entry("Erneuerbare Energien", new Trade(0.51, 4.6, 0.27, 0.51, 0.38)),
            Map.entry("Immobilien", new Trade(0.63, 7.5, 0.44, 0.43, 0.32)));

    /** One year or a part of it; money in millions, per share in units. What a line of business does not have is NaN. */
    record Year(int year, double shares, double revenue, double net, double earnings, double dividend, double gross, double operating, double equity,
                double assets, double debt, double cash, double cashFlow, double investments) {
    }

    private final DemoCompanies.Company company;
    private final DemoUsCompanies.Share american;
    private final Trade trade;
    private final String industry;
    private final double price;
    private final int current;

    /**
     * @param price   today's price, from which the companies at home derive their profit
     * @param current the running year; everything before it is reported
     */
    DemoFigures(DemoCompanies.Company company, double price, int current) {
        this.company = company;
        this.price = price;
        this.current = current;
        american = DemoUsCompanies.byIsin(company.isin()).orElse(null);
        industry = DemoPortraits.industry(company);
        trade = TRADES.getOrDefault(industry, USUAL);
    }

    /** The business as the reports in the calendar tell it: the same on every day and whatever the share costs by then. */
    static DemoFigures told(DemoCompanies.Company company) {
        return new DemoFigures(company, company.open() == null ? 100 : Double.parseDouble(company.open()), DemoUsPrices.REFERENCE.getYear());
    }

    Year year(int year) {
        double revenue, earnings, dividend;
        if (american != null) {
            revenue = american.revenueMillions(year).doubleValue();
            earnings = american.earnings(year).doubleValue();
            dividend = american.dividend(year).doubleValue();
        } else {
            int index = DemoCompanies.everywhere().indexOf(company);
            // The profit of the year before last is the measure; from there every company goes its own way.
            double growth = 0.13 * chance(1) - 0.03;
            earnings = price / (12 + index) * Math.pow(1 + growth, year - current + 2) * (1 + 0.08 * Math.sin(year * 1.7 + index));
            revenue = company.shares() * price * 0.9 * Math.pow(1 + growth * 0.6, year - current + 2);
            dividend = Math.max(0, earnings * 0.4);
        }
        // Some buy their own shares back, others hand out new ones.
        double shares = company.shares() * (1 + (chance(8) - 0.6) * 0.03 * (year - current));
        double net = earnings * shares;
        double size = Math.pow(1.035 + 0.03 * chance(2), year - current);
        double assets = (american != null ? american.revenueMillions(current).doubleValue() : company.shares() * price * 0.9) * trade.turnover() * size;
        double equity = assets * Math.min(0.85, trade.equity() * (0.85 + 0.3 * chance(3)));
        // From paying back a tenth a year to borrowing a sixth more.
        double borrowing = 0.90 + 0.26 * chance(4);
        double debt = trade.debt() == 0 ? Double.NaN : assets / size * trade.debt() * (0.7 + 0.6 * chance(5)) * Math.pow(borrowing, year - current);
        double cash = trade.debt() == 0 ? Double.NaN : assets * (0.05 + 0.13 * chance(6)) * (1 + 0.15 * Math.sin(year * 2.3));
        return period(year, shares, revenue, net, earnings, dividend, equity, assets, debt, cash, Double.isNaN(debt) ? 0 : debt * 0.04, year);
    }

    private Year period(int year, double shares, double revenue, double net, double earnings, double dividend, double equity, double assets, double debt, double cash, double interest, double phase) {
        double operating = net > 0 ? net / 0.79 + interest : net + interest;
        double gross = trade.gross() == 0 ? Double.NaN : Math.max(operating * 1.08, revenue * trade.gross());
        double investments = trade.debt() == 0 ? Double.NaN : revenue * trade.investments();
        double cashFlow = trade.debt() == 0 ? Double.NaN : net + investments * 0.85 + revenue * 0.02 * (1 + Math.sin(phase * 1.3 + 7 * chance(7)));
        return new Year(year, shares, revenue, net, earnings, dividend, gross, operating, equity, assets, debt, cash, cashFlow, investments);
    }

    /**
     * Three months of a year. What was sold and earned is what the company's report in the calendar says; what it owned at
     * their end lies between the balance sheets of the two years.
     *
     * @param order   which quarter it is, counted as {@link FundamentalHistory#order} does
     * @param revenue in millions
     */
    Year quarter(int order, double revenue, double earnings) {
        int year = (order - 1) / 4;
        Year before = year(year - 1), whole = year(year);
        double part = (order - 4 * year) / 4d, shares = between(before.shares(), whole.shares(), part), debt = between(before.debt(), whole.debt(), part);
        return period(year, shares, revenue, earnings * shares, earnings, whole.dividend() / 4, between(before.equity(), whole.equity(), part), between(before.assets(), whole.assets(), part), debt,
                between(before.cash(), whole.cash(), part), Double.isNaN(debt) ? 0 : debt * 0.01, year + part);
    }

    /** Four quarters as one time; the balance sheet is that of the last one. */
    static Year together(List<Year> newestFirst) {
        Year last = newestFirst.getFirst();
        ToDoubleFunction<ToDoubleFunction<Year>> sum = figure -> newestFirst.stream().mapToDouble(figure).sum();
        return new Year(last.year(), last.shares(), sum.applyAsDouble(Year::revenue), sum.applyAsDouble(Year::net), sum.applyAsDouble(Year::earnings), sum.applyAsDouble(Year::dividend),
                sum.applyAsDouble(Year::gross), sum.applyAsDouble(Year::operating), last.equity(), last.assets(), last.debt(), last.cash(), sum.applyAsDouble(Year::cashFlow), sum.applyAsDouble(Year::investments));
    }

    private static double between(double before, double after, double part) {
        return before + (after - before) * part;
    }

    /** Whether the company is a bank or an insurer; terms such as operating profit and free cash flow say nothing about those. */
    boolean money() {
        return trade == BANK || trade == INSURER;
    }

    private double chance(int salt) {
        return Math.floorMod(company.instrument().id().hashCode() * 37 + salt * 7919, 1000) / 1000d;
    }
}
