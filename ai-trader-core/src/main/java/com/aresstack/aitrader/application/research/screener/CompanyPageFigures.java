package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.DepositaryReceipt;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The numbers a screener sorts by, out of a company page: of the last twelve months, and growth from quarter to quarter,
 * where the page has them, otherwise of whole fiscal years, as with most German shares.
 *
 * <p>A page states what the company is worth in euros, but profit, revenue, dividend and equity in the currency the
 * company reports in, e.g. dollars or yen. Here all of them come in one currency.
 */
public final class CompanyPageFigures {
    private static final String MARKET_VALUE = "marktkapital";
    private static final Pattern AMOUNT = Pattern.compile("([\\d.]+(?:,\\d+)?)\\s*(Mrd|Mio|Tsd)?");
    /** How a source names the last day of a fiscal year or quarter. */
    private static final Pattern LAST_DAY = Pattern.compile("bis (\\d{2}\\.\\d{2}\\.\\d{4})");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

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
     * @return empty when the page holds neither the company's value nor its profit nor the number of its shares
     */
    public static Optional<StockFigures> of(SecurityFundamentals page, CurrencyRates rates, Runnable late) {
        if (page == null || !page.available()) return Optional.empty();
        CompanyFigures figures = CompanyFigures.of(List.of(page));
        FundamentalFigure stated = page.figures().stream().filter(row -> row.present() && row.label().toLowerCase(java.util.Locale.ROOT).startsWith(MARKET_VALUE))
                .findFirst().orElse(null);
        double value = stated == null ? Double.NaN : stated.baseValue().doubleValue();
        // A margin takes profit and revenue of the same time: the last twelve months only where both are known for them.
        boolean years = figures.running(CompanyFigure.NET_INCOME).isPresent() != figures.running(CompanyFigure.REVENUE).isPresent()
                && figures.lastReported(CompanyFigure.NET_INCOME).isPresent() && figures.lastReported(CompanyFigure.REVENUE).isPresent();
        CompanyFigures.Year profit = (years ? figures.lastReported(CompanyFigure.NET_INCOME) : figures.newest(CompanyFigure.NET_INCOME)).orElse(null);
        CompanyFigures.Year revenue = (years ? figures.lastReported(CompanyFigure.REVENUE) : figures.newest(CompanyFigure.REVENUE)).orElse(null);
        CompanyFigures.Year perShare = newest(figures, CompanyFigure.EPS), equity = newest(figures, CompanyFigure.EQUITY);
        String reported = Stream.of(profit, perShare, equity).filter(Objects::nonNull).findFirst().map(figure -> currency(figure.unit())).orElse("");
        String valued = stated == null ? "" : currency(stated.unit() + " " + stated.rawText());
        Into common = new Into(valued.isEmpty() ? reported : valued, rates, late);
        double shares = shares(page, figures, profit, perShare, rates);
        double income = profit != null ? common.amount(profit) : common.amount(perShare) * shares;
        if (Double.isNaN(value) && Double.isNaN(income) && Double.isNaN(shares)) return Optional.empty();
        // Of a receipt only the whole company compares: its number of shares and its dividend belong to the shares behind it.
        boolean receipt = DepositaryReceipt.of(page.isin(), reported);
        CompanyFigure earned = page.figures().stream().anyMatch(row -> row.present() && CompanyFigure.NET_INCOME.matches(row.label())) ? CompanyFigure.NET_INCOME : CompanyFigure.EPS;
        return Optional.of(new StockFigures(page.isin(), common.currency(), asOf(page, figures), receipt ? Double.NaN : shares, value, income, common.amount(revenue),
                growth(page, figures, earned), growth(page, figures, CompanyFigure.REVENUE),
                receipt ? Double.NaN : common.amount(newest(figures, CompanyFigure.DIVIDEND)), common.amount(equity), page.source()));
    }

    /** The last day of the newest period the page has figures of; a fiscal year whose last day it does not name ends with the calendar year. */
    private static LocalDate asOf(SecurityFundamentals page, CompanyFigures figures) {
        return page.figures().stream().filter(FundamentalFigure::present).map(row -> LAST_DAY.matcher(row.origin())).filter(Matcher::find)
                .map(day -> LocalDate.parse(day.group(1), DAY)).max(Comparator.naturalOrder())
                .or(() -> figures.lastReported(CompanyFigure.NET_INCOME).or(() -> figures.lastReported(CompanyFigure.EPS)).map(last -> LocalDate.of(last.year(), 12, 31)))
                .orElse(null);
    }

    private static String currency(String text) {
        return CurrencyUnit.within(text).map(CurrencyUnit::code).orElse("");
    }

    private static CompanyFigures.Year newest(CompanyFigures figures, CompanyFigure figure) {
        return figures.newest(figure).orElse(null);
    }

    /** The newest quarter against the same one a year before; without quarters the newest year against the one before. */
    private static double growth(SecurityFundamentals page, CompanyFigures figures, CompanyFigure figure) {
        TreeMap<Integer, Double> quarters = new TreeMap<>();
        for (FundamentalFigure row : page.figures()) {
            if (row.present() && row.period().startsWith("Q") && figure.matches(row.label())) quarters.put(FundamentalHistory.order(row.period()), row.baseValue().doubleValue());
        }
        Double yearAgo = quarters.isEmpty() ? null : quarters.get(quarters.lastKey() - 4);
        if (yearAgo != null) return growth(quarters.lastEntry().getValue(), yearAgo);
        List<CompanyFigures.Year> years = figures.reported(figure);
        if (years.size() < 2) return Double.NaN;
        CompanyFigures.Year now = years.getLast(), before = years.get(years.size() - 2);
        return now.year() - before.year() != 1 ? Double.NaN : growth(now.value().doubleValue(), before.value().doubleValue());
    }

    /** In percent; after a loss or nothing there is no such number. */
    private static double growth(double now, double before) {
        return before > 0 ? (now / before - 1) * 100 : Double.NaN;
    }

    /** As the page states them, otherwise the profit of a time divided by the profit per share of the same time. */
    private static double shares(SecurityFundamentals page, CompanyFigures figures, CompanyFigures.Year profit, CompanyFigures.Year perShare, CurrencyRates rates) {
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
        CompanyFigures.Year stated = newest(figures, CompanyFigure.SHARES);
        if (stated != null && stated.value().signum() > 0) return stated.value().doubleValue();
        if (profit != null && perShare != null && profit.year() == perShare.year() && perShare.value().signum() != 0) {
            // A company in London states its profit in pounds and the profit per share in pence.
            double count = profit.value().doubleValue() / new Into(currency(profit.unit()), rates, () -> { }).amount(perShare);
            if (count > 0) return count;
        }
        return Double.NaN;
    }
}
