package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Company facts from what the application already collects: event calendar, fundamentals and
 * insider reports. Each part may be missing; then the fact is missing too.
 */
public final class KnownCompanies implements PullbackCompanies {
    /** The provider's row for equity against the balance sheet total. */
    static final String EQUITY_RATIO = "Eigenkapitalquote";
    static final int INSIDER_DAYS = 90;
    /** Words in sector or branch of companies whose balance sheets consist of other people's money. */
    private static final List<String> FINANCIAL = List.of("bank", "versicher", "finanz", "insurance", "financial", "kreditinstitut");

    private final Supplier<EventCalendar> calendar;
    private final Supplier<SecurityInformation> information;
    private final Supplier<InsiderTrades> insiders;
    private final Function<String, Optional<StockFigures>> figures;
    private final CurrencyRates rates;
    private final Clock clock;

    /**
     * Each supplier may give null while its part of the application is not there.
     *
     * @param figures profit and revenue by ISIN, from memory
     * @param rates   for a dividend paid in another currency than the share is quoted in
     */
    public KnownCompanies(Supplier<EventCalendar> calendar, Supplier<SecurityInformation> information, Supplier<InsiderTrades> insiders,
                          Function<String, Optional<StockFigures>> figures, CurrencyRates rates, Clock clock) {
        this.calendar = calendar;
        this.information = information;
        this.insiders = insiders;
        this.figures = figures;
        this.rates = rates;
        this.clock = clock;
    }

    @Override public List<ExDividend> dividends(PullbackStock stock, LocalDate from, LocalDate to) {
        EventCalendar events = calendar.get();
        if (events == null) return List.of();
        List<ExDividend> found = new ArrayList<>();
        for (CalendarEntry entry : events.entries(EventQuery.between(from, to).ofKinds(Set.of(EventKind.EX_DIVIDEND)).forSubjects(Set.of(stock.isin())))) {
            if (entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null && dividend.amount().signum() > 0) {
                found.add(dividend(entry, dividend, stock.currency()));
            }
        }
        return found;
    }

    /** The amount as it shows in the price: in the currency of the share, at the rate of the ex day. Without a rate it stays as it was stated. */
    private ExDividend dividend(CalendarEntry entry, EventDetails.Dividend dividend, String currency) {
        LocalDate day = entry.timing().date();
        Optional<BigDecimal> converted = rates.rateOn(dividend.currency(), currency, day).map(rate -> rate.convert(dividend.amount()));
        return new ExDividend(day, converted.orElse(dividend.amount()).doubleValue(), converted.isPresent() ? currency : dividend.currency(),
                entry.source().name(), entry.source().url());
    }

    @Override public PullbackFacts facts(PullbackStock stock, boolean thorough) {
        LocalDate next = null;
        boolean confirmed = false;
        EventCalendar events = calendar.get();
        if (events != null) {
            Optional<CalendarEntry> report = events.earnings(stock.isin()).next();
            next = report.map(entry -> entry.timing().date()).orElse(null);
            confirmed = report.map(entry -> entry.status() == EventStatus.CONFIRMED).orElse(false);
        }
        Optional<SecurityFundamentals> fundamentals = fundamentals(stock.isin(), thorough);
        Optional<FundamentalFigure> equity = fundamentals.filter(known -> !financial(known, stock.sector())).flatMap(KnownCompanies::equityRatio);
        return new PullbackFacts(next, confirmed, equity.map(figure -> figure.value().doubleValue()).orElse(null),
                equity.map(FundamentalFigure::period).orElse(""), insiders(stock, thorough), business(stock.isin()));
    }

    private PullbackFacts.Business business(String isin) {
        return figures.apply(isin).filter(known -> !Double.isNaN(known.netIncome())).map(known -> new PullbackFacts.Business(known.netIncome(), known.currency(),
                Double.isNaN(known.netIncomeGrowth()) ? null : known.netIncomeGrowth(), known.asOf(), known.source())).orElse(null);
    }

    private Optional<SecurityFundamentals> fundamentals(String isin, boolean thorough) {
        SecurityInformation source = information.get();
        if (source == null) return Optional.empty();
        try {
            if (thorough) source.ensureFundamentals(isin);
        } catch (RuntimeException unavailable) {
            // What was collected earlier still counts.
        }
        return source.fundamentals(isin).filter(SecurityFundamentals::available);
    }

    /** The newest stated figure; estimates say nothing about today's debt. */
    private static Optional<FundamentalFigure> equityRatio(SecurityFundamentals fundamentals) {
        FundamentalFigure newest = null;
        for (String label : fundamentals.labels()) {
            if (!label.toLowerCase(Locale.ROOT).startsWith(EQUITY_RATIO.toLowerCase(Locale.ROOT))) continue;
            for (FundamentalFigure figure : fundamentals.series(label)) {
                if (figure.present() && figure.kind() != FundamentalFigure.Kind.ESTIMATE && (newest == null
                        || FundamentalHistory.order(figure.period()) > FundamentalHistory.order(newest.period()))) newest = figure;
            }
        }
        return Optional.ofNullable(newest);
    }

    private static boolean financial(SecurityFundamentals fundamentals, String sector) {
        String text = (fundamentals.profile().sector() + " " + fundamentals.profile().branch() + " " + sector).toLowerCase(Locale.ROOT);
        return FINANCIAL.stream().anyMatch(text::contains);
    }

    private PullbackFacts.Insiders insiders(PullbackStock stock, boolean thorough) {
        InsiderTrades source = insiders.get();
        if (source == null || !thorough) return null;
        try {
            InsiderTrades.Result result = source.load(stock.instrument(), false);
            if (!result.symbol().known() || result.ledger().lines().isEmpty()) return null;
            LocalDate since = LocalDate.now(clock).minusDays(INSIDER_DAYS);
            Set<String> buyers = new HashSet<>();
            Set<String> sellers = new HashSet<>();
            double bought = 0, sold = 0;
            String currency = "";
            for (InsiderRecord record : result.ledger().records(clock.instant())) {
                InsiderTransaction trade = record.current();
                if (trade.derivative() || !trade.type().executedTrade() || trade.transactionDate() == null || trade.transactionDate().isBefore(since)) continue;
                double value = trade.value() == null ? 0 : trade.value().doubleValue();
                if (!trade.currency().isEmpty()) currency = trade.currency();
                if (trade.type() == InsiderTransactionType.PURCHASE) {
                    buyers.add(trade.personKey());
                    bought += value;
                } else {
                    sellers.add(trade.personKey());
                    sold += value;
                }
            }
            return new PullbackFacts.Insiders(since, buyers.size(), bought, sellers.size(), sold, currency);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
