package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The numbers a screener sorts by, out of a company page the application has stored: for shares the SEC knows nothing
 * about, e.g. most German ones. They cover whole fiscal years, so growth is year against year.
 */
public final class CompanyPageFigures {
    private static final String MARKET_VALUE = "marktkapital";
    private static final Pattern AMOUNT = Pattern.compile("([\\d.]+(?:,\\d+)?)\\s*(Mrd|Mio|Tsd)?");

    private CompanyPageFigures() {
    }

    /** Empty when the page holds neither the company's value nor its profit. */
    public static Optional<StockFigures> of(SecurityFundamentals page) {
        if (page == null || !page.available()) return Optional.empty();
        CompanyFigures figures = CompanyFigures.of(List.of(page));
        FundamentalFigure stated = page.figures().stream().filter(row -> row.present() && row.label().toLowerCase(java.util.Locale.ROOT).startsWith(MARKET_VALUE))
                .findFirst().orElse(null);
        double value = stated == null ? Double.NaN : stated.baseValue().doubleValue();
        CompanyFigures.Year profit = figures.lastReported(CompanyFigure.NET_INCOME).orElse(null);
        CompanyFigures.Year perShare = figures.lastReported(CompanyFigure.EPS).orElse(null);
        double shares = shares(page, profit, perShare);
        double income = profit != null ? profit.value().doubleValue() : perShare != null && !Double.isNaN(shares) ? perShare.value().doubleValue() * shares : Double.NaN;
        if (Double.isNaN(value) && Double.isNaN(income)) return Optional.empty();
        CompanyFigures.Year newest = profit != null ? profit : perShare;
        String currency = stated != null ? CompanyFigures.currency(stated.unit() + " " + stated.rawText()) : newest == null ? "" : CompanyFigures.currency(newest.unit());
        return Optional.of(new StockFigures(page.isin(), currency, newest == null ? null : LocalDate.of(newest.year(), 12, 31), shares, value, income,
                last(figures, CompanyFigure.REVENUE), growth(figures, profit != null ? CompanyFigure.NET_INCOME : CompanyFigure.EPS),
                growth(figures, CompanyFigure.REVENUE), last(figures, CompanyFigure.DIVIDEND), last(figures, CompanyFigure.EQUITY), page.source()));
    }

    private static double last(CompanyFigures figures, CompanyFigure figure) {
        return figures.lastReported(figure).map(year -> year.value().doubleValue()).orElse(Double.NaN);
    }

    private static double growth(CompanyFigures figures, CompanyFigure figure) {
        List<CompanyFigures.Year> years = figures.reported(figure);
        if (years.size() < 2) return Double.NaN;
        CompanyFigures.Year now = years.getLast(), before = years.get(years.size() - 2);
        return now.year() - before.year() != 1 || before.value().signum() <= 0 ? Double.NaN
                : (now.value().doubleValue() / before.value().doubleValue() - 1) * 100;
    }

    /** As the page states them, otherwise the profit of a year divided by the profit per share of the same year. */
    private static double shares(SecurityFundamentals page, CompanyFigures.Year profit, CompanyFigures.Year perShare) {
        for (var attribute : page.profile().attributes().entrySet()) {
            if (!CompanyFigure.SHARES.matches(attribute.getKey())) continue;
            Matcher amount = AMOUNT.matcher(attribute.getValue());
            if (!amount.find()) continue;
            BigDecimal number = new BigDecimal(amount.group(1).replace(".", "").replace(',', '.'));
            String unit = amount.group(2) == null ? "" : amount.group(2);
            int zeros = unit.equals("Mrd") ? 9 : unit.equals("Mio") ? 6 : unit.equals("Tsd") ? 3 : 0;
            double count = number.movePointRight(zeros).doubleValue();
            if (count > 0) return count;
        }
        if (profit != null && perShare != null && profit.year() == perShare.year() && perShare.value().signum() != 0) {
            double count = profit.value().doubleValue() / perShare.value().doubleValue();
            if (count > 0) return count;
        }
        return Double.NaN;
    }
}
