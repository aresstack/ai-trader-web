package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.DepositaryReceipt;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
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
 *
 * <p>A page states what the company is worth in euros, but profit, revenue, dividend and equity in the currency the
 * company reports in, e.g. dollars or yen. Here all of them come in one currency.
 */
public final class CompanyPageFigures {
    private static final String MARKET_VALUE = "marktkapital";
    private static final Pattern AMOUNT = Pattern.compile("([\\d.]+(?:,\\d+)?)\\s*(Mrd|Mio|Tsd)?");

    /** Brings amounts into one currency. One that names none is taken to be in that currency already. */
    private record Into(String currency, CurrencyRates rates, Runnable late) {
        /** Unknown without a figure, and without a rate: no ratio is better than a wrong one. */
        double amount(CompanyFigures.Year figure) {
            if (figure == null) return Double.NaN;
            String stated = CompanyPageFigures.currency(figure.unit());
            if (stated.isEmpty() || currency.isEmpty()) return figure.value().doubleValue();
            Optional<ExchangeRate> rate = rates.rate(stated, currency);
            if (rate.isEmpty()) late.run();
            return rate.map(found -> found.convert(figure.value()).doubleValue()).orElse(Double.NaN);
        }
    }

    private CompanyPageFigures() {
    }

    /**
     * @param late told when an amount stays unknown because its exchange rate is not there yet
     * @return empty when the page holds neither the company's value nor its profit
     */
    public static Optional<StockFigures> of(SecurityFundamentals page, CurrencyRates rates, Runnable late) {
        if (page == null || !page.available()) return Optional.empty();
        CompanyFigures figures = CompanyFigures.of(List.of(page));
        FundamentalFigure stated = page.figures().stream().filter(row -> row.present() && row.label().toLowerCase(java.util.Locale.ROOT).startsWith(MARKET_VALUE))
                .findFirst().orElse(null);
        double value = stated == null ? Double.NaN : stated.baseValue().doubleValue();
        CompanyFigures.Year profit = figures.lastReported(CompanyFigure.NET_INCOME).orElse(null);
        CompanyFigures.Year perShare = figures.lastReported(CompanyFigure.EPS).orElse(null);
        CompanyFigures.Year newest = profit != null ? profit : perShare;
        String reported = newest == null ? "" : currency(newest.unit());
        String valued = stated == null ? "" : currency(stated.unit() + " " + stated.rawText());
        Into common = new Into(valued.isEmpty() ? reported : valued, rates, late);
        double shares = shares(page, profit, perShare, rates);
        double income = profit != null ? common.amount(profit) : common.amount(perShare) * shares;
        if (Double.isNaN(value) && Double.isNaN(income)) return Optional.empty();
        // Of a receipt only the whole company compares: its number of shares and its dividend belong to the shares behind it.
        boolean receipt = DepositaryReceipt.of(page.isin(), reported);
        return Optional.of(new StockFigures(page.isin(), common.currency(), newest == null ? null : LocalDate.of(newest.year(), 12, 31),
                receipt ? Double.NaN : shares, value, income, common.amount(last(figures, CompanyFigure.REVENUE)),
                growth(figures, profit != null ? CompanyFigure.NET_INCOME : CompanyFigure.EPS), growth(figures, CompanyFigure.REVENUE),
                receipt ? Double.NaN : common.amount(last(figures, CompanyFigure.DIVIDEND)), common.amount(last(figures, CompanyFigure.EQUITY)), page.source()));
    }

    private static String currency(String text) {
        return CurrencyUnit.within(text).map(CurrencyUnit::code).orElse("");
    }

    private static CompanyFigures.Year last(CompanyFigures figures, CompanyFigure figure) {
        return figures.lastReported(figure).orElse(null);
    }

    private static double growth(CompanyFigures figures, CompanyFigure figure) {
        List<CompanyFigures.Year> years = figures.reported(figure);
        if (years.size() < 2) return Double.NaN;
        CompanyFigures.Year now = years.getLast(), before = years.get(years.size() - 2);
        return now.year() - before.year() != 1 || before.value().signum() <= 0 ? Double.NaN
                : (now.value().doubleValue() / before.value().doubleValue() - 1) * 100;
    }

    /** As the page states them, otherwise the profit of a year divided by the profit per share of the same year. */
    private static double shares(SecurityFundamentals page, CompanyFigures.Year profit, CompanyFigures.Year perShare, CurrencyRates rates) {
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
            // A company in London states its profit in pounds and the profit per share in pence.
            double count = profit.value().doubleValue() / new Into(currency(profit.unit()), rates, () -> { }).amount(perShare);
            if (count > 0) return count;
        }
        return Double.NaN;
    }
}
