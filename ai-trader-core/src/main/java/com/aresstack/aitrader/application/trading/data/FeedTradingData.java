package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.InstrumentMasterData;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.trading.DataQuality;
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
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The data supply of the trading system on top of the application's existing ports. It adds no
 * second stream and no second account: quotes and history are shared per listing between all
 * readers, the account is the {@link AccountReading} of the application's selection and its one
 * order feed, and cost answers pass a guard that drops everything outdated.
 *
 * <p>After a lost connection every running feed delivers its last value marked stale; when the
 * account reading reports the session again, the feeds are opened anew without any reader
 * subscribing again. Closing the supply releases every subscription.
 */
public final class FeedTradingData implements TradingData {
    private static final Duration SHEET_LIFETIME = Duration.ofHours(6);
    private static final Duration SHEET_RETRY = Duration.ofMinutes(2);

    private record CachedSheet(Optional<ProductSheet> sheet, Instant readAt) {
    }

    private final TradingEnvironment environment;
    private final DataSources sources;
    private final SharedQuotes quotes;
    private final SharedBars bars;
    private final GuardedOrderCosts costs;
    private final Subscription accountWatch;
    private final Map<String, CachedSheet> sheets = new ConcurrentHashMap<>();
    private volatile boolean wasConnected;

    public FeedTradingData(TradingEnvironment environment, DataSources sources) {
        this.environment = environment;
        this.sources = sources;
        QuoteReading reading = new QuoteReading(sources.source(), environment.clock(), sources.freshness(), sources.fixedQuality());
        this.quotes = new SharedQuotes(sources.quotes(), reading);
        this.bars = new SharedBars(sources.history(), sources.calendars(), this::historyQuality, environment.clock(), sources.source());
        this.costs = new GuardedOrderCosts(sources.costs(), sources.account()::generation);
        this.wasConnected = sources.connected().getAsBoolean();
        this.accountWatch = sources.account().follow(state -> connectionChanged());
    }

    @Override public TradingMode mode() {
        return environment.mode();
    }

    @Override public Optional<Instrument> instrument(InstrumentRef reference) {
        try {
            // The broker files a security under its ISIN and sends no separate field for it.
            for (String id : new LinkedHashSet<>(List.of(reference.instrumentId(), reference.isin()))) {
                if (id.isEmpty()) continue;
                Optional<Instrument> resolved = sources.search().resolve(id);
                if (resolved.isPresent()) return resolved.map(InstrumentMasterData::withIsinFromId);
            }
            for (String key : List.of(reference.isin(), reference.wkn())) {
                if (key.isEmpty()) continue;
                List<Instrument> hits = sources.search().search(key).stream().map(InstrumentMasterData::withIsinFromId)
                        .filter(hit -> key.equalsIgnoreCase(hit.isin()) || key.equalsIgnoreCase(hit.wkn())).toList();
                // A WKN or ISIN is a search key: only a single exact hit identifies the instrument.
                if (hits.size() == 1) return Optional.of(hits.get(0));
            }
        } catch (RuntimeException failure) {
            // Not found is the honest answer when the search is unavailable.
        }
        return Optional.empty();
    }

    @Override public List<Listing> listings(InstrumentRef reference) {
        try {
            return instrument(reference).map(sources.listings()::findListings).orElse(List.of());
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    @Override public QuoteSnapshot quote(Listing listing) {
        connectionChanged();
        return quotes.current(listing);
    }

    @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
        return quotes.follow(listing, onQuote, onError);
    }

    @Override public BarSeries bars(Listing listing, HistoryRequest request) {
        connectionChanged();
        return bars.current(listing, request);
    }

    @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
        return bars.follow(listing, request, onSeries, onError);
    }

    @Override public TradingCalendar calendar(String exchangeId) {
        return sources.calendars().apply(exchangeId);
    }

    @Override public PriceGrid priceGrid(Listing listing) {
        try {
            OrderCapabilities capabilities = sources.capabilities().capabilities(listing);
            return capabilities == null ? PriceGrid.unknown() : PriceGrid.of(capabilities);
        } catch (RuntimeException failure) {
            return PriceGrid.unknown();
        }
    }

    @Override public AccountState account() {
        return sources.account().state();
    }

    @Override public Subscription followAccount(Consumer<AccountState> onState) {
        return sources.account().follow(onState);
    }

    /** Every execution of the selected account's orders, each exactly once. */
    public List<TradeActivity.Execution> executions() {
        return sources.account().executions();
    }

    @Override public UnderlyingLink underlying(InstrumentRef product) {
        try {
            return sources.underlyings().resolve(product, instrument(product), productSheet(product));
        } catch (RuntimeException failure) {
            return UnderlyingLink.unknown(product, sources.source());
        }
    }

    @Override public Optional<ProductSheet> productSheet(InstrumentRef product) {
        Instant now = environment.clock().instant();
        CachedSheet cached = sheets.get(product.key());
        if (cached != null) {
            Duration lifetime = cached.sheet().isPresent() ? SHEET_LIFETIME : SHEET_RETRY;
            if (Duration.between(cached.readAt(), now).compareTo(lifetime) < 0) return cached.sheet();
        }
        Optional<ProductSheet> sheet;
        try {
            sheet = sources.sheets().apply(product);
        } catch (RuntimeException failure) {
            sheet = Optional.empty();
        }
        // A read page is kept for hours; an unreadable one is asked again after a short pause, not on every call.
        sheets.put(product.key(), new CachedSheet(sheet, now));
        return sheet;
    }

    @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) {
        if (sources.fx() == null) return Sourced.unavailable(sources.source(), "Keine Quelle für Wechselkurse.");
        try {
            return sources.fx().rate(baseCurrency, quoteCurrency);
        } catch (RuntimeException failure) {
            return Sourced.unavailable(sources.source(), SharedQuotes.reason(failure));
        }
    }

    @Override public OrderCostPort brokerCosts() {
        return costs;
    }

    /** Cost answers dropped because the account, the connection or the draft had changed. */
    public long discardedCostAnswers() {
        return costs.discarded();
    }

    @Override public List<DataPath> paths() {
        return sources.paths().get();
    }

    /** Running provider streams, for diagnosis and tests: quotes, then history. */
    public int[] streams() {
        return new int[] {quotes.streams(), bars.streams()};
    }

    /** Mark feeds stale when the session is lost and open them again when it is back. */
    private void connectionChanged() {
        boolean connected = sources.connected().getAsBoolean();
        boolean before = wasConnected;
        wasConnected = connected;
        if (!connected && before) {
            quotes.interrupted();
            bars.interrupted();
        } else if (connected) {
            quotes.resume();
            bars.resume();
        }
    }

    private DataQuality historyQuality(Listing listing) {
        if (sources.fixedQuality() != null) return sources.fixedQuality();
        // History has no marker of its own; it is as current as the venue's quotes.
        return quotes.qualityHint(listing).orElseGet(() -> {
            QuoteSnapshot snapshot = quotes.current(listing);
            DataQuality quality = snapshot.last().available() ? snapshot.last().quality()
                    : snapshot.bid().available() ? snapshot.bid().quality() : DataQuality.DELAYED;
            return quality == DataQuality.LIVE ? DataQuality.LIVE : DataQuality.DELAYED;
        });
    }

    @Override public void close() {
        SharedQuotes.closeQuietly(accountWatch);
        quotes.close();
        bars.close();
        sources.account().close();
    }
}
