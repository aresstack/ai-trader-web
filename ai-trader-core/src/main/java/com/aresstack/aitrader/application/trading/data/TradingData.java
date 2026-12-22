package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The data supply of the trading system: one reading of quotes, bars, account and product data
 * for chart, finder, risk display and evaluation alike. Implementations share the existing
 * subscriptions and the existing session; they open no second login and no second depot truth.
 * Calls may block; run them on a worker and keep them cancellable through the subscription.
 */
public interface TradingData extends AutoCloseable {
    /** Whether the data is synthetic or real; shown wherever it is used. */
    TradingMode mode();

    Optional<Instrument> instrument(InstrumentRef reference);

    List<Listing> listings(InstrumentRef reference);

    /** Current quote with provenance per field; unavailable fields stay unavailable. */
    QuoteSnapshot quote(Listing listing);

    Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError);

    /** History joined with live data: ordered, de-duplicated, at most the last bar unfinished. */
    BarSeries bars(Listing listing, HistoryRequest request);

    Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError);

    /** Session times and trading days of a venue. */
    TradingCalendar calendar(String exchangeId);

    /** Tick sizes of a listing; unknown unless a confirmed source delivers them. */
    PriceGrid priceGrid(Listing listing);

    /** The current reading of the selected account. */
    AccountState account();

    /** Every change of the account reading: account switch, reconnect, positions, orders. */
    Subscription followAccount(Consumer<AccountState> onState);

    /** The underlying of a product; ambiguous and unknown links are reported as such. */
    UnderlyingLink underlying(InstrumentRef product);

    /** A provider's master data page of a product, verbatim; empty when none could be read. */
    Optional<ProductSheet> productSheet(InstrumentRef product);

    /** Units of {@code quoteCurrency} per unit of {@code baseCurrency}, e.g. base EUR, quote USD: USD per EUR. */
    Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency);

    /** The broker's non-binding cost information; unavailable until its data contract is confirmed. */
    OrderCostPort brokerCosts();

    /** Every data path with how well it is proven. */
    List<DataPath> paths();

    @Override void close();

    /** A supply that delivers nothing and says why. */
    static TradingData unavailable(TradingMode mode, String reason) {
        return new TradingData() {
            @Override public TradingMode mode() { return mode; }
            @Override public Optional<Instrument> instrument(InstrumentRef reference) { return Optional.empty(); }
            @Override public List<Listing> listings(InstrumentRef reference) { return List.of(); }
            @Override public QuoteSnapshot quote(Listing listing) { return QuoteSnapshot.unavailable(listing, reason); }
            @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
                onQuote.accept(QuoteSnapshot.unavailable(listing, reason));
                return () -> { };
            }
            @Override public BarSeries bars(Listing listing, HistoryRequest request) {
                return new BarSeries(listing, request.period(), java.time.ZoneId.of("Europe/Berlin"), List.of(), "",
                        com.aresstack.aitrader.domain.trading.DataQuality.UNAVAILABLE, null, false);
            }
            @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
                onSeries.accept(bars(listing, request));
                return () -> { };
            }
            @Override public TradingCalendar calendar(String exchangeId) {
                return TradingCalendar.weekdays(java.time.ZoneId.of("Europe/Berlin"), java.time.LocalTime.of(9, 0), java.time.LocalTime.of(17, 30), null);
            }
            @Override public PriceGrid priceGrid(Listing listing) { return PriceGrid.unknown(); }
            @Override public AccountState account() { return AccountState.none(0); }
            @Override public Subscription followAccount(Consumer<AccountState> onState) {
                onState.accept(AccountState.none(0));
                return () -> { };
            }
            @Override public UnderlyingLink underlying(InstrumentRef product) { return UnderlyingLink.unknown(product, ""); }
            @Override public Optional<ProductSheet> productSheet(InstrumentRef product) { return Optional.empty(); }
            @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) { return Sourced.unavailable("", reason); }
            @Override public OrderCostPort brokerCosts() { return OrderCostPort.unavailable(reason); }
            @Override public List<DataPath> paths() { return List.of(); }
            @Override public void close() { }
        };
    }
}
