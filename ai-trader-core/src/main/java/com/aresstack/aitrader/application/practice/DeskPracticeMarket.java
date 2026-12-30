package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.derivative.DividendSource;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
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
import java.util.function.Supplier;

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
    private final Supplier<ProductLinks> links;
    private final CurrencyRates rates;
    private final DividendSource dividends;
    private final Clock clock;
    private final Function<String, TradingCalendar> calendars;

    /**
     * @param links     what products hang on; asked anew each time, since the service comes after this market
     * @param rates     knows the exchange rates of the past
     * @param dividends source of ex-days; {@code null} when there is none
     * @param calendars trading hours to use instead of the data supply's; {@code null} for the supply's
     */
    public DeskPracticeMarket(TradingData data, CostPlanning costs, DerivativeAnalysis products, Supplier<ProductLinks> links,
                              CurrencyRates rates, DividendSource dividends, Clock clock, Function<String, TradingCalendar> calendars) {
        this.data = Objects.requireNonNull(data, "data");
        this.costs = Objects.requireNonNull(costs, "costs");
        this.products = Objects.requireNonNull(products, "products");
        this.links = Objects.requireNonNull(links, "links");
        this.rates = Objects.requireNonNull(rates, "rates");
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

    @Override public Optional<BigDecimal> perEuro(String currency, LocalDate day) {
        return rates.rateOn("EUR", currency, day).map(ExchangeRate::value);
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

    /** From the one place that knows what products hang on; it finds out the missing ones and reads moving barriers anew. */
    @Override public Optional<Product> product(Instrument instrument) {
        ProductLink link = links.get().find(instrument);
        return link.terms().filter(terms -> terms.type() != ProductType.UNKNOWN && terms.type() != ProductType.UNDERLYING)
                .map(terms -> new Product(terms, link.listing().filter(listing -> comparable(listing, terms, link))));
    }

    /** Strike and barrier are only worth comparing with a price in their own currency; an index has none, only points. */
    private static boolean comparable(Listing underlying, DerivativeTerms terms, ProductLink link) {
        return link.subject().isIndex() || CurrencyUnit.same(underlying.currency(), terms.underlyingCurrency());
    }

    @Override public Optional<BigDecimal> payout(DerivativeTerms terms, BigDecimal underlyingPrice, LocalDate day) {
        BigDecimal rate = terms.needsFx() ? rates.rateOn(terms.settlementCurrency(), terms.underlyingCurrency(), day).map(ExchangeRate::value).orElse(null) : null;
        if (terms.needsFx() && rate == null) return Optional.empty();
        return products.payoutAtMaturity(terms, underlyingPrice, rate).map(Money::amount);
    }

    @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) {
        if (instrument.isin().isBlank()) return List.of();
        Set<String> currencies = new LinkedHashSet<>();
        currencies.add(currency);
        CurrencyUnit.of(instrument.currency()).map(CurrencyUnit::code).ifPresent(currencies::add);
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
