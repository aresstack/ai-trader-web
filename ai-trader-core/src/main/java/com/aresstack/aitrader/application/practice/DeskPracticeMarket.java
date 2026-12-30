package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.derivative.DividendSource;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The market of the practice accounts as the trading system sees it: the same quotes, candles,
 * fees and product data every other window uses. Only the reading half is taken over; the account
 * of the trading data and the broker's cost service are never asked.
 */
public final class DeskPracticeMarket implements PracticeMarket {
    /** Currencies a dividend may be stated in when the traded venue quotes another one. */
    private static final List<String> DIVIDEND_CURRENCIES = List.of("EUR", "USD", "CHF", "GBP");

    private final TradingData data;
    private final CostPlanning costs;
    private final DerivativeAnalysis products;
    private final DividendSource dividends;
    private final Clock clock;
    private final Function<String, TradingCalendar> calendars;

    /**
     * @param dividends source of ex-days; {@code null} when there is none
     * @param calendars trading hours to use instead of the data supply's; {@code null} for the supply's
     */
    public DeskPracticeMarket(TradingData data, CostPlanning costs, DerivativeAnalysis products, DividendSource dividends, Clock clock,
                              Function<String, TradingCalendar> calendars) {
        this.data = Objects.requireNonNull(data, "data");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.products = Objects.requireNonNull(products, "products");
        this.dividends = dividends == null ? DividendSource.none("Keine Quelle.") : dividends;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.calendars = calendars == null ? data::calendar : calendars;
    }

    @Override public Optional<Instrument> instrument(String instrumentId) {
        return data.instrument(new InstrumentRef(instrumentId, "", "", ""));
    }

    @Override public QuoteSnapshot quote(Listing listing) {
        return data.quote(listing);
    }

    @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) {
        return data.followQuote(listing, onQuote, failure -> { });
    }

    @Override public Optional<Candles> candles(Listing listing, Instant since, Instant now) {
        AggregationPeriod period = finest(listing, since, now);
        HistoryRequest request = period == AggregationPeriod.ONE_DAY
                ? new HistoryRequest(calendar(listing.exchangeId()).dayOf(since), period)
                : HistoryRequest.from(since, calendar(listing.exchangeId()).zone(), period);
        return closed(listing, request).map(candles -> new Candles(BarSeries.nominal(period), candles));
    }

    /** The provider keeps fine candles for a short time only and answers a longer range with coarser ones. */
    private AggregationPeriod finest(Listing listing, Instant since, Instant now) {
        TradingCalendar calendar = calendar(listing.exchangeId());
        if (calendar.dayOf(since).equals(calendar.dayOf(now))) return AggregationPeriod.ONE_MINUTE;
        long days = Duration.between(since, now).toDays();
        return days < 3 ? AggregationPeriod.FIVE_MINUTES : days < 7 ? AggregationPeriod.FIFTEEN_MINUTES
                : days < 14 ? AggregationPeriod.ONE_HOUR : AggregationPeriod.ONE_DAY;
    }

    @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) {
        return closed(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY));
    }

    private Optional<List<Candle>> closed(Listing listing, HistoryRequest request) {
        BarSeries series = data.bars(listing, request);
        return series.quality() == DataQuality.UNAVAILABLE ? Optional.empty() : Optional.of(series.closedCandles());
    }

    @Override public TradingCalendar calendar(String exchangeId) {
        return calendars.apply(exchangeId);
    }

    @Override public Optional<BigDecimal> perEuro(String currency) {
        if (currency.equalsIgnoreCase("EUR")) return Optional.of(BigDecimal.ONE);
        return data.fxRate("EUR", currency).known().filter(rate -> rate.signum() > 0);
    }

    @Override public FeeQuote fee(FeeRequest request) {
        return costs.fee(request);
    }

    @Override public String feeGroup(Instrument instrument) {
        String group = ProductType.tariffGroupOf(instrument.type());
        if (!group.isEmpty()) return group;
        String type = instrument.type().toLowerCase(Locale.ROOT);
        return type.contains("etf") || type.contains("fonds") || type.contains("fund") ? "ETF" : "";
    }

    @Override public Optional<DerivativeTerms> terms(Instrument instrument) {
        return data.productSheet(InstrumentRef.of(instrument)).map(products::terms)
                .filter(terms -> terms.type() != ProductType.UNKNOWN && terms.type() != ProductType.UNDERLYING);
    }

    @Override public Optional<Listing> underlying(DerivativeTerms terms) {
        UnderlyingLink link = data.underlying(terms.product());
        if (link.resolution() != UnderlyingLink.Resolution.UNIQUE || link.candidates().isEmpty()) return Optional.empty();
        String currency = terms.underlyingCurrency();
        List<Listing> listings = data.listings(link.candidates().getFirst().instrument());
        return listings.stream().filter(listing -> currency.isEmpty() || listing.currency().isBlank() || listing.currency().equalsIgnoreCase(currency))
                // A venue with running quotes serves a barrier; a delayed or silent one only as a last resort.
                .max(java.util.Comparator.comparingInt(this::usefulness));
    }

    private int usefulness(Listing listing) {
        try {
            QuoteSnapshot quote = data.quote(listing);
            return quote.last().quality() == DataQuality.DELAYED ? 1 : quote.last().fresh().isPresent() ? 2 : 0;
        } catch (RuntimeException unreachable) {
            return 0;
        }
    }

    @Override public Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice) {
        BigDecimal rate = terms.needsFx() ? data.fxRate(terms.settlementCurrency(), terms.underlyingCurrency()).known().orElse(null) : null;
        if (terms.needsFx() && rate == null) return Optional.empty();
        return products.payoutAtMaturity(terms, underlyingPrice, rate).map(Money::amount);
    }

    @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) {
        if (instrument.isin().isBlank()) return List.of();
        Set<String> currencies = new LinkedHashSet<>();
        currencies.add(currency);
        if (!instrument.currency().isBlank()) currencies.add(instrument.currency().toUpperCase(Locale.ROOT));
        currencies.addAll(DIVIDEND_CURRENCIES);
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        for (String stated : currencies) {
            List<Dividend> paid = dividends.outlook(new UnderlyingId(instrument.isin()), stated, after, until, now).payments().stream()
                    // A payment moved forward from an earlier year is a guess and never becomes money.
                    .filter(payment -> !payment.estimated()).map(payment -> new Dividend(payment.exDay(), payment.amount(), stated)).toList();
            if (!paid.isEmpty()) return paid;
        }
        return List.of();
    }
}
