package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.DemoLiveTrading;
import com.aresstack.aitrader.adapter.demo.DemoOrderCapabilities;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoDataSupply;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.DisconnectReason;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsArticlePort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.QuoteRequestPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The whole application without a broker: one object that offers every source the desktop
 * otherwise takes from the broker connection and the public information pages, all on the same
 * invented data. Session, market, depot, news, order book, single trades, company figures,
 * analyst opinions, derivative finders and indexes answer offline and without a login.
 *
 * <p>The session behaves like a real one towards the application: {@link #connect()} connects
 * at once, {@link #close()} disconnects and breaks the running streams, a later connect brings
 * everything back. The orders of the demo depots are executed by the demo itself, see
 * {@link #orderTradingPort()}; there is no bank anywhere.
 *
 * <p>With a fixed clock every answer is repeatable, which is what automated interface tests
 * need; with a running clock {@link #start(Duration)} moves the quotes along.
 */
public final class DemoBroker implements BrokerSessionPort {
    /** The numbers of the orders before the first start count up to here, far from those of the orders to come. */
    private static final int FORMER_ORDERS = 9000;

    private final TradingEnvironment environment;
    private final DemoDataSupply supply;
    private final DemoAppMarket market;
    private final DemoNews news;
    private final DemoSecurityInfo securityInfo;
    private final DemoDerivatives derivatives;
    private final DemoDerivativeFinder finders;
    private final DemoIndexes indexes;
    private final DemoOrderCapabilities capabilities;
    private final DemoLiveTrading liveTrading;
    private volatile boolean connected;
    private volatile DisconnectReason reason = DisconnectReason.NONE;
    private ScheduledExecutorService clockwork;

    private DemoBroker(TradingEnvironment environment) {
        this.environment = environment;
        supply = DemoDataSupply.create(environment);
        market = new DemoAppMarket(supply.market(), environment.clock());
        news = new DemoNews(environment.clock());
        securityInfo = new DemoSecurityInfo(environment.clock(), this::lastPrice, this::yearEnds);
        derivatives = new DemoDerivatives(supply.market(), environment.clock());
        supply.products(derivatives);
        finders = new DemoDerivativeFinder(environment.clock(), derivatives);
        indexes = new DemoIndexes(environment.clock());
        capabilities = new DemoOrderCapabilities(Map.of("XETRA", DemoOrderCapabilities.EXCHANGE,
                TradingFixtures.VENUE, DemoOrderCapabilities.REGIONAL, DemoMarket.DELAYED_VENUE, DemoOrderCapabilities.REGIONAL,
                DemoMarket.QUIET_VENUE, DemoOrderCapabilities.OFF_EXCHANGE, DemoUsCompanies.NYSE, DemoOrderCapabilities.EXCHANGE,
                DemoUsCompanies.NASDAQ, DemoOrderCapabilities.EXCHANGE, DemoMarket.EVENING_VENUE, DemoOrderCapabilities.REGIONAL,
                DemoMarket.DIRECT_VENUE, DemoOrderCapabilities.OFF_EXCHANGE));
        liveTrading = new DemoLiveTrading();
        fillDepot(new DemoPast(market, environment.clock()));
        // Like a broker before the login: nothing answers until the application connects.
        supply.disconnect();
    }

    /**
     * Next to the reference product: a knock-out, a warrant that ends soon and two shares, bought on some of the last
     * days, so there is something to win, to lose and to be reminded of. A part of the first share is sold again.
     */
    private void fillDepot(DemoPast past) {
        Instrument first = DemoCompanies.byInstrumentId("DEMO-G").orElseThrow().instrument();
        traded(past, first, OrderDraft.Side.BUY, 50, 26);
        hold(past, DemoMarket.TURBO, 500, 16);
        traded(past, first, OrderDraft.Side.SELL, 20, 12);
        hold(past, DemoDerivatives.LAST_WEEKS, 400, 9);
        hold(past, DemoCompanies.byInstrumentId("DEMO-C").orElseThrow().instrument(), 25, 4);
        supply.account().position(TradingFixtures.ACCOUNT, first.id(), "30", past.close(first, 26).toPlainString());
    }

    private void hold(DemoPast past, Instrument instrument, int pieces, int tradingDaysAgo) {
        traded(past, instrument, OrderDraft.Side.BUY, pieces, tradingDaysAgo);
        supply.account().position(TradingFixtures.ACCOUNT, instrument.id(), Integer.toString(pieces),
                past.close(instrument, tradingDaysAgo).toPlainString());
    }

    /** The order of a former purchase or sale, filled at the price the chart shows for the end of that day. */
    private void traded(DemoPast past, Instrument instrument, OrderDraft.Side side, int pieces, int tradingDaysAgo) {
        BigDecimal quantity = BigDecimal.valueOf(pieces);
        Instant time = past.time(instrument, tradingDaysAgo);
        OrderExecution fill = new OrderExecution(quantity, past.close(instrument, tradingDaysAgo), time, ExecutionBookingStatus.BOOKED);
        supply.account().store(TradingFixtures.ACCOUNT, new BrokerOrder("DEMO-" + (FORMER_ORDERS - tradingDaysAgo), instrument.id(), past.listing(instrument).exchangeId(),
                side, "Market", quantity, null, null, "tagesgültig", OrderLifecycleStatus.FILLED, OrderActionState.NONE, quantity, List.of(fill), time, time));
    }

    /** The demo broker, not yet connected. The environment's clock decides what "now" is. */
    public static DemoBroker create(TradingEnvironment environment) {
        return new DemoBroker(environment);
    }

    // ── Session ─────────────────────────────────────────────────

    @Override public synchronized void connect() {
        if (connected) return;
        supply.reconnect();
        connected = true;
        reason = DisconnectReason.NONE;
    }

    @Override public boolean isConnected() {
        return connected;
    }

    @Override public DisconnectReason disconnectReason() {
        return reason;
    }

    @Override public String disconnectDetail() {
        return connected ? "" : "Demo-Verbindung getrennt.";
    }

    @Override public boolean resume() {
        connect();
        return true;
    }

    /** Disconnect; the object stays usable and connects again on the next {@link #connect()}. */
    @Override public synchronized void close() {
        if (!connected) return;
        connected = false;
        reason = DisconnectReason.USER_REQUESTED;
        market.dropStreams();
        supply.disconnect();
    }

    /** Move quotes, histories, order books and trades along every {@code interval}, on a daemon thread. */
    public synchronized void start(Duration interval) {
        if (clockwork != null) return;
        clockwork = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "demo-market");
            thread.setDaemon(true);
            return thread;
        });
        clockwork.scheduleWithFixedDelay(() -> {
            try {
                if (connected) {
                    market.tick();
                    supply.tick();
                }
            } catch (RuntimeException ignored) {
                // A failing reader must not stop the demo market.
            }
        }, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** End the session and the clockwork for good, at the end of the application. */
    public synchronized void shutdown() {
        if (clockwork != null) clockwork.shutdownNow();
        clockwork = null;
        close();
        supply.close();
    }

    // ── What the application reads ──────────────────────────────

    public TradingEnvironment environment() { return environment; }
    /** The data supply of the trading desk; it shares market and depot with everything else here. */
    public TradingData tradingData() { return supply.data(); }
    /** The controls of the demo: script quotes, fills, an outage. */
    public DemoDataSupply supply() { return supply; }
    public DemoAppMarket market() { return market; }
    /** The invented warrants and certificates, e.g. to pick one as an example. */
    public DemoDerivatives derivatives() { return derivatives; }
    public AccountDataPort accountDataPort() { return supply.account(); }
    public InstrumentSearchPort instrumentSearchPort() { return market; }
    public ListingPort listingPort() { return market; }
    public HistoricalDataPort historicalDataPort() { return market; }
    public MarketDataPort marketDataPort() { return market; }
    public TickHistoryPort tickHistoryPort() { return market; }
    public NewsPort newsPort() { return news; }
    public NewsArticlePort newsArticlePort() { return news; }
    public OrderCapabilitiesPort orderCapabilitiesPort() { return capabilities; }
    public QuoteRequestPort quoteRequestPort() { return liveTrading; }
    public com.aresstack.aitrader.application.port.OrderCostPort orderCostPort() { return supply.costs(); }
    public com.aresstack.aitrader.application.port.OrderTradingPort.PlayMoney orderTradingPort() { return supply.orderBroker(); }
    public SecurityInfoPort securityInfoPort() { return securityInfo; }
    public DerivativeFinderPort derivativeFinderPort() { return finders; }
    public IndexCatalogPort indexCatalogPort() { return indexes; }
    public IndexMembersPort indexMembersPort() { return indexes; }

    /** Follow the account the application shows, as its account selector does. */
    public void selectAccount(AccountId account) {
        if (account != null && connected) supply.selectAccount(account);
    }

    /** The last close of every past year, for the price/earnings ratios of those years. */
    private Map<Integer, BigDecimal> yearEnds(String instrumentId) {
        Instrument instrument = supply.market().resolve(instrumentId).orElse(null);
        if (instrument == null || instrument.exchangeIds().isEmpty()) return Map.of();
        LocalDate today = LocalDate.now(environment.clock());
        Map<Integer, BigDecimal> closes = new HashMap<>();
        for (Candle candle : supply.market().load(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst()),
                new HistoryRequest(LocalDate.of(today.getYear() - 6, 12, 1), AggregationPeriod.ONE_DAY)).candles()) {
            closes.put(candle.time().atZone(environment.clock().getZone()).getYear(), candle.close());
        }
        return closes;
    }

    private BigDecimal lastPrice(String instrumentId) {
        Instrument instrument = supply.market().resolve(instrumentId).orElse(null);
        if (instrument == null || instrument.exchangeIds().isEmpty()) return null;
        MarketDataSnapshot snapshot = supply.market().load(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst()));
        return snapshot.last().map(MarketDataSnapshot.Quote::price).orElse(null);
    }
}
