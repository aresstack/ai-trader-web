package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The figures of the invented companies as a screener needs them, the same ones {@link DemoSecurityInfo} shows on the page
 * of a single company. They are there from the start, so nothing has to be loaded.
 */
public final class DemoStockFigures implements StockFiguresPort {
    private final Map<String, StockFigures> figures = new LinkedHashMap<>();

    public DemoStockFigures(LocalDate today) {
        int year = today.getYear();
        List<DemoCompanies.Company> companies = DemoCompanies.everywhere();
        for (int i = 0; i < companies.size(); i++) {
            DemoCompanies.Company company = companies.get(i);
            DemoUsCompanies.Share american = DemoUsCompanies.byIsin(company.isin()).orElse(null);
            figures.put(company.isin(), american == null ? german(company, i % 20, today) : american(american, year, today));
        }
    }

    private static StockFigures american(DemoUsCompanies.Share share, int year, LocalDate today) {
        double shares = share.company().shares() * 1e6;
        double income = share.earnings(year).doubleValue() * shares;
        double revenue = share.revenueMillions(year).doubleValue() * 1e6;
        double incomeBefore = share.earnings(year - 1).doubleValue() * shares;
        double revenueBefore = share.revenueMillions(year - 1).doubleValue() * 1e6;
        return new StockFigures(share.company().isin(), share.company().instrument().currency(), today, shares, Double.NaN, income, revenue,
                growth(income, incomeBefore), growth(revenue, revenueBefore), share.dividend(year).doubleValue(), equity(income, revenue),
                DemoSecurityInfo.SOURCE);
    }

    private static StockFigures german(DemoCompanies.Company company, int index, LocalDate today) {
        double price = company.open() == null ? 100 : Double.parseDouble(company.open());
        double shares = company.shares() * 1e6;
        double income = price / (12 + index) * 1.15 * shares;
        double revenue = price * shares * 1.03;
        return new StockFigures(company.isin(), company.instrument().currency(), today, shares, Double.NaN, income, revenue, 5, 4,
                income / shares * 0.4, equity(income, revenue), DemoSecurityInfo.SOURCE);
    }

    private static double growth(double now, double before) {
        return before > 0 ? (now / before - 1) * 100 : Double.NaN;
    }

    private static double equity(double income, double revenue) {
        return Math.max(income * 5, revenue * 0.4);
    }

    /** Sector and industry of every invented company. */
    public static List<Classified> sectors() {
        return DemoCompanies.everywhere().stream().map(company -> new Classified(company.isin(), company.instrument().symbol(),
                Sector.of(company.sector()).orElse(Sector.DISCRETIONARY), company.branch())).toList();
    }

    /** The first quarterly report of every invented American company in these days, by ISIN. */
    public static Map<String, LocalDate> reports(LocalDate from, LocalDate to) {
        Map<String, LocalDate> days = new LinkedHashMap<>();
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            List<LocalDate> reports = DemoUsPrices.reports(share, from, to);
            if (!reports.isEmpty()) days.put(share.company().isin(), reports.getFirst());
        }
        return days;
    }

    @Override public Map<String, StockFigures> shipped() {
        return Map.copyOf(figures);
    }

    @Override public void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found) {
        isins.stream().filter(isin -> !known.containsKey(isin)).map(figures::get).filter(Objects::nonNull).forEach(found);
    }
}
