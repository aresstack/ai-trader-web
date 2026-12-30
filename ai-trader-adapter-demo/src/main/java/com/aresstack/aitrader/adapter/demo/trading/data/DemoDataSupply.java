package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.DemoOrderCapabilities;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.trading.data.AccountReading;
import com.aresstack.aitrader.application.trading.data.DataSources;
import com.aresstack.aitrader.application.trading.data.FeedTradingData;
import com.aresstack.aitrader.application.trading.data.QuotedFxRates;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.UnderlyingResolver;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.Verification;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The complete demo data supply with its controls: market, depot, cost adapter, account
 * selection and connection. It runs on the same {@link FeedTradingData} as the live supply, so
 * everything that is tested here (shared feeds, quote quality, account generations, the cost
 * guard, executions counted once) is the code that runs against the broker session.
 *
 * <p>{@link #data()} is what the trading desk gets. The other accessors script what happens:
 * quotes, fills, an account switch, {@link #disconnect()} and {@link #reconnect()}. With a
 * fixed clock and a direct worker every run is deterministic.
 */
public final class DemoDataSupply implements AutoCloseable {
    public static final UnderlyingId US_UNDERLYING_ID = new UnderlyingId("DEMO-UL-US");

    private final DemoMarket market;
    private final DemoAccount account;
    private final DemoOrderCosts costs;
    private final DemoOrderBroker orderBroker;
    private final OwnOrderFeed orders;
    private final AccountReading reading;
    private final FeedTradingData data;
    private final AtomicReference<AccountId> selected = new AtomicReference<>(TradingFixtures.ACCOUNT);
    private final AtomicBoolean connected = new AtomicBoolean(true);
    private volatile DemoProducts products = DemoProducts.NONE;

    private DemoDataSupply(TradingEnvironment environment) {
        market = new DemoMarket(environment.clock());
        account = new DemoAccount(environment.clock());
        costs = new DemoOrderCosts(environment.clock(), this::bidAsk, this::perEuro);
        orderBroker = new DemoOrderBroker(account, environment.clock(), this::bidAsk, this::perEuro);
        account.valuedBy(this::bidInEuros);
        // The order feed needs its work one after another, whatever the shared worker is.
        orders = new OwnOrderFeed(account, new Serial(environment.worker()));
        reading = new AccountReading(selected::get, account, orders, environment.clock(), environment.worker());
        DemoOrderCapabilities capabilities = new DemoOrderCapabilities(Map.of("XETRA", DemoOrderCapabilities.EXCHANGE,
                TradingFixtures.VENUE, DemoOrderCapabilities.REGIONAL, DemoMarket.DELAYED_VENUE, DemoOrderCapabilities.REGIONAL,
                DemoMarket.QUIET_VENUE, DemoOrderCapabilities.OFF_EXCHANGE, DemoMarket.EVENING_VENUE, DemoOrderCapabilities.REGIONAL,
                DemoMarket.DIRECT_VENUE, DemoOrderCapabilities.OFF_EXCHANGE));
        UnderlyingResolver fallback = new SheetUnderlyings(market, TradingFixtures.SOURCE);
        FeedTradingData[] self = new FeedTradingData[1];
        DataSources sources = new DataSources(TradingFixtures.SOURCE, market, market, market, market, reading, costs, capabilities,
                product -> sheet(product, environment.clock()),
                (product, instrument, sheet) -> known(product).or(() -> followed(product))
                        .orElseGet(() -> fallback.resolve(product, instrument, sheet)),
                new QuotedFxRates(market, market, listing -> self[0].quote(listing), TradingFixtures.SOURCE, DataQuality.FIXTURE),
                DemoDataSupply::calendar, connected::get, DemoDataSupply::paths, DataQuality.FIXTURE, null);
        data = new FeedTradingData(environment, sources);
        self[0] = data;
        orders.follow(selected.get());
    }

    /** Add products whose prices follow from the listed instruments, with their data sheets and their underlyings. */
    public void products(DemoProducts source) {
        products = source == null ? DemoProducts.NONE : source;
        market.products(products);
    }

    private Optional<DemoProducts.Product> product(InstrumentRef reference) {
        return java.util.stream.Stream.of(reference.instrumentId(), reference.isin(), reference.wkn()).filter(key -> !key.isEmpty())
                .map(products::find).flatMap(Optional::stream).findFirst();
    }

    private Optional<ProductSheet> sheet(InstrumentRef reference, java.time.Clock clock) {
        Optional<DemoProducts.Product> made = product(reference).filter(product -> !product.sheet().isEmpty());
        if (made.isEmpty()) {
            return DemoProductSheets.read(reference, clock, price(DemoMarket.UNDERLYING, "EUR"), price(DemoMarket.US_UNDERLYING, "USD"));
        }
        return Optional.of(new ProductSheet(reference, made.get().sheet(), DemoProductSheets.SOURCE, "demo://produkt/" + made.get().instrument().wkn(), clock.instant()));
    }

    /** What a product is made on, under the id every other product on it has. */
    private Optional<UnderlyingLink> followed(InstrumentRef reference) {
        return product(reference).flatMap(DemoProducts.Product::underlying).map(underlying -> {
            InstrumentRef on = InstrumentRef.of(underlying);
            UnderlyingId id = on.sameInstrument(TradingFixtures.UNDERLYING) ? TradingFixtures.UNDERLYING_ID
                    : on.sameInstrument(InstrumentRef.of(DemoMarket.US_UNDERLYING)) ? US_UNDERLYING_ID : SheetUnderlyings.idOf(on);
            return UnderlyingLink.unique(reference, id, on, TradingFixtures.SOURCE);
        });
    }

    public static DemoDataSupply create(TradingEnvironment environment) {
        return new DemoDataSupply(environment);
    }

    /** The data supply for the trading desk. */
    public FeedTradingData data() {
        return data;
    }

    public DemoMarket market() {
        return market;
    }

    public DemoAccount account() {
        return account;
    }

    /** Places, changes and cancels rows of the simulated order book; reaches no broker. */
    public DemoOrderBroker orderBroker() {
        return orderBroker;
    }

    public DemoOrderCosts costs() {
        return costs;
    }

    /** Choose another account, as the account selector of the application does. */
    public void selectAccount(AccountId next) {
        selected.set(next);
        orders.follow(next);
        reading.state();
    }

    /** Lose the connection: streams break, calls fail, nothing is current any more. */
    public void disconnect() {
        connected.set(false);
        market.outage();
        account.outage();
        orders.disconnect();
    }

    /** Come back: the application follows the account again and the feeds resume by themselves. */
    public void reconnect() {
        market.restore();
        account.restore();
        connected.set(true);
        orders.follow(selected.get());
    }

    public boolean connected() {
        return connected.get();
    }

    /** The demo prices have moved: waiting orders are compared with them and the depots are worth something else. */
    public void tick() {
        if (!connected.get()) return;
        orderBroker.tick();
        account.revalue();
    }

    /** What one piece brings now at its first venue, in euros; {@code null} without a price or a rate. */
    private BigDecimal bidInEuros(String instrumentId) {
        com.aresstack.aitrader.domain.Instrument instrument = market.resolve(instrumentId).orElse(null);
        if (instrument == null || instrument.exchangeIds().isEmpty()) return null;
        Listing listing = DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
        BigDecimal[] quote = bidAsk(listing);
        BigDecimal rate = perEuro(listing.currency());
        return quote == null || quote[0] == null || rate == null ? null : quote[0].divide(rate, MathContext.DECIMAL64);
    }

    private BigDecimal perEuro(String currency) {
        if (currency == null || currency.isBlank() || currency.equalsIgnoreCase("EUR")) return BigDecimal.ONE;
        return data.fxRate("EUR", currency).known().filter(rate -> rate.signum() > 0).orElse(null);
    }

    private BigDecimal[] bidAsk(Listing listing) {
        try {
            MarketDataSnapshot snapshot = market.load(listing);
            return new BigDecimal[] {snapshot.bid().map(MarketDataSnapshot.Quote::price).orElse(null),
                    snapshot.ask().map(MarketDataSnapshot.Quote::price).orElse(null)};
        } catch (RuntimeException down) {
            return null;
        }
    }

    private String price(com.aresstack.aitrader.domain.Instrument instrument, String currency) {
        try {
            MarketDataSnapshot snapshot = market.load(DemoMarket.listing(instrument, "XETRA"));
            return snapshot.last().map(quote -> quote.price().toPlainString().replace('.', ',') + " " + currency).orElse("");
        } catch (RuntimeException down) {
            return "";
        }
    }

    /** The underlyings of the fixture products, under the ids the shared fixtures use. */
    private static Optional<UnderlyingLink> known(InstrumentRef product) {
        InstrumentRef usUnderlying = InstrumentRef.of(DemoMarket.US_UNDERLYING);
        for (InstrumentRef onDemoUnderlying : List.of(TradingFixtures.PRODUCT, TradingFixtures.SECOND_PRODUCT, TradingFixtures.UNDERLYING,
                InstrumentRef.of(DemoMarket.TURBO))) {
            if (product.sameInstrument(onDemoUnderlying)) return Optional.of(TradingFixtures.link(product));
        }
        if (product.sameInstrument(InstrumentRef.of(DemoMarket.USD_PRODUCT)) || product.sameInstrument(usUnderlying)) {
            return Optional.of(UnderlyingLink.unique(product, US_UNDERLYING_ID, usUnderlying, TradingFixtures.SOURCE));
        }
        return Optional.empty();
    }

    private static TradingCalendar calendar(String exchangeId) {
        if (DemoMarket.FX_VENUE.equals(exchangeId)) {
            return TradingCalendar.weekdays(TradingFixtures.ZONE, LocalTime.MIDNIGHT, LocalTime.of(23, 59), null);
        }
        if (DemoMarket.EVENING_VENUE.equals(exchangeId) || DemoMarket.DIRECT_VENUE.equals(exchangeId)) {
            return TradingCalendar.weekdays(TradingFixtures.ZONE, LocalTime.of(7, 30), LocalTime.of(22, 0), null);
        }
        return TradingFixtures.calendar();
    }

    private static List<DataPath> paths() {
        String detail = "Synthetische Demo-Daten (" + TradingFixtures.SOURCE + "); kein Brokerzugriff.";
        return List.of(
                new DataPath(DataPath.QUOTES, "Kurse", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.BARS, "Kerzenhistorie", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.ACCOUNT_POSITIONS, "Depotpositionen", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.ACCOUNT_ORDERS, "Eigene Orders und Ausführungen", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.BROKER_COSTS, "Kostenauskunft", Verification.FIXTURE_ONLY, "Testadapter mit dem Demo-Tarif."),
                new DataPath(DataPath.PRODUCT_SHEETS, "Produktstammdaten", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.UNDERLYING_LINKS, "Basiswert-Zuordnung", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.FX_RATES, "Wechselkurse", Verification.FIXTURE_ONLY, detail),
                new DataPath(DataPath.PRICE_GRIDS, "Preisraster", Verification.FIXTURE_ONLY, "Synthetische Ordermöglichkeiten der Demo-Handelsplätze."),
                new DataPath(DataPath.FUNDAMENTALS, "Fundamentaldaten", Verification.MISSING, "Die Demo-Daten enthalten keine Fundamentaldaten."));
    }

    @Override public void close() {
        data.close();
        orders.close();
    }

    /** Runs tasks one after another on a shared executor; inline when that executor runs inline. */
    private static final class Serial implements Executor {
        private final Executor executor;
        private final Queue<Runnable> tasks = new ArrayDeque<>();
        private boolean running;

        Serial(Executor executor) {
            this.executor = executor;
        }

        @Override public void execute(Runnable task) {
            synchronized (tasks) {
                tasks.add(task);
                if (running) return;
                running = true;
            }
            executor.execute(this::drain);
        }

        private void drain() {
            while (true) {
                Runnable next;
                synchronized (tasks) {
                    next = tasks.poll();
                    if (next == null) {
                        running = false;
                        return;
                    }
                }
                try {
                    next.run();
                } catch (RuntimeException ignored) {
                    // One failing task must not stop the queue.
                }
            }
        }
    }
}
