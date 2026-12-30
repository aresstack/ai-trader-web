package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/** For tests: a warrant in euros on a share in dollars that also trades in Germany, with prices set by hand. */
public final class ProductWorld {
    public static final Instant NOW = Instant.parse("2026-03-02T08:30:00Z");
    public static final Instrument WARRANT = product("DEMO-W", "Demo Call", "DEMOW1");
    public static final Instrument SHARE = new Instrument("DEMO-A", "Demo Corp", "", "USD", "", "DEMOA1", null, List.of(), "", "Aktie");
    public static final Listing WARRANT_VENUE = venue("DEMO-W", "STU", "EUR");
    public static final Listing HOME = venue("DEMO-A", "NAS", "USD");
    public static final Listing GERMANY = venue("DEMO-A", "GAT", "EUR");

    public final Map<String, QuoteSnapshot> quotes = new ConcurrentHashMap<>();
    public final Map<String, Consumer<QuoteSnapshot>> streams = new ConcurrentHashMap<>();
    final List<String> read = java.util.Collections.synchronizedList(new ArrayList<>());
    /** Venues that answer only when their latch opens. */
    final Map<String, CountDownLatch> slow = new ConcurrentHashMap<>();
    /** Without a connection no venue is found. */
    volatile boolean connected = true;
    final Map<String, BigDecimal> rates = new HashMap<>(Map.of("EURUSD", new BigDecimal("1.10")));
    final List<MarketInputs> valued = new ArrayList<>();
    /** By the id of the product. */
    public final Map<String, ProductLink> links = new ConcurrentHashMap<>(Map.of("DEMO-W", call(WARRANT, "110")));
    Consumer<ProductLink> linked = changed -> { };
    Consumer<AccountState> account = state -> { };
    List<AccountPosition> positions = List.of();
    public AccountId depot = new AccountId("DEMO-DEPOT");
    TradingCalendar calendar = TradingData.unavailable(TradingMode.DEMO, "").calendar("");
    /** What the analysis answers; without one no product can be valued. */
    public ProductCurve curve;
    /** The same for single products, by their WKN. */
    final Map<String, ProductCurve> curves = new HashMap<>();

    static Instrument product(String id, String name, String wkn) {
        return new Instrument(id, name, "", "EUR", "", wkn, null, List.of(), "", "Optionsschein");
    }

    static Listing venue(String id, String exchange, String currency) {
        return new Listing(new ListingId(id + "." + exchange), id, exchange, exchange, currency, BigDecimal.ONE);
    }

    static DerivativeTerms terms(Instrument product, ProductType type, String strike, String barrier, LocalDate end) {
        return new DerivativeTerms(InstrumentRef.of(product), type, Optional.empty(), "USD", "EUR", new BigDecimal(strike), null,
                barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), end, null, null, false, false, "", null, "Test", NOW);
    }

    static ProductLink call(Instrument product, String strike) {
        return link(product, terms(product, ProductType.CLASSIC_CALL, strike, null, LocalDate.of(2026, 6, 19)));
    }

    static ProductLink link(Instrument product, DerivativeTerms terms) {
        return ProductLink.searching(product).withTerms(terms, Optional.empty(), NOW).to(SHARE, Optional.of(HOME));
    }

    public static QuoteSnapshot quote(Listing listing, String bid, String ask, String last, DataQuality quality, Instant at) {
        return new QuoteSnapshot(listing, value(bid, quality, at), value(ask, quality, at), value(last, quality, at), null, null);
    }

    private static Sourced<BigDecimal> value(String price, DataQuality quality, Instant at) {
        return price == null ? null : Sourced.of(new BigDecimal(price), at, "Test", quality);
    }

    /** Worth a hundredth of the share's price, less one, on every day but the last; then a tenth of what lies above the strike. */
    public static ProductCurve straight(DerivativeTerms terms) {
        return new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return 100; }
            @Override public double price() { return worth(100, 0, 0, false); }
            @Override public double spread() { return 0; }
            @Override public OptionalInt days() { return terms.valuationDate() == null ? OptionalInt.empty() : OptionalInt.of(109); }
            @Override public OptionalDouble volatility() { return OptionalDouble.empty(); }
            @Override public boolean volatilityFitted() { return false; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                return settled(day) ? Math.max(0, underlying - terms.strike().doubleValue()) / 10 : Math.max(0, underlying - 80) / 10;
            }
        };
    }

    /** Worth one euro, of which every day takes the same share of it. */
    static ProductCurve melting(DerivativeTerms terms, double share) {
        return new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return 100; }
            @Override public double price() { return worth(100, 0, 0, false); }
            @Override public double spread() { return 0; }
            @Override public OptionalInt days() { return terms.valuationDate() == null ? OptionalInt.empty() : OptionalInt.of(60); }
            @Override public OptionalDouble volatility() { return OptionalDouble.empty(); }
            @Override public boolean volatilityFitted() { return false; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                return Math.max(0, underlying / 100 - share * day);
            }
        };
    }

    /** What a search found: offered for two cents more than it brings, while the share stands at 100. */
    FittingProduct found(DerivativeTerms terms, String ask, ProductAnswer.Fit fit) {
        curves.put(terms.product().wkn(), straight(terms));
        BigDecimal price = new BigDecimal(ask);
        ProductAnswer.Outcome none = new ProductAnswer.Outcome(new BigDecimal("100"), price, Money.eur("0"), BigDecimal.ZERO, false);
        return new FittingProduct(ProductFamily.of(terms.type()).orElseThrow(), new ProductAnswer(terms, price.subtract(new BigDecimal("0.02")), price, BigDecimal.TEN,
                Money.eur("20"), none, none, none, none, Optional.empty(), Optional.empty(), Money.eur("0"), Optional.empty(), Money.eur("0.20"), Optional.empty(), Money.eur("20"),
                BigDecimal.TEN, Optional.empty(), Optional.empty(), false, Optional.empty(), fit, 1, List.of()), List.of(), "");
    }

    /** What a search answers with these products. */
    static FittingProducts.Result result(FittingProducts.Request request, FittingProducts.State state, String message, FittingProduct... products) {
        MarketInputs inputs = new MarketInputs(Sourced.of(new BigDecimal("100"), NOW, "Test", DataQuality.LIVE), null, null, null, NOW);
        return new FittingProducts.Result(request, state, null, Map.of(request.families().getFirst(), List.of(products)), null, List.of(), inputs, "USD", 1, 1, message, NOW);
    }

    /** The service has found out something. */
    void found(ProductLink link) {
        links.put(link.instrument().id(), link);
        linked.accept(link);
    }

    public AccountState state() {
        return new AccountState(depot, depot != null, positions, TradeActivity.OrderState.CURRENT, List.of(), NOW, 1);
    }

    public void holds(String id, String quantity, String cost) {
        List<AccountPosition> all = new ArrayList<>(positions);
        all.add(new AccountPosition(id, new BigDecimal(quantity), cost == null ? null : new BigDecimal(cost), null));
        positions = List.copyOf(all);
        account.accept(state());
    }

    public void tradedNow() {
        quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        quotes.put("NAS", quote(HOME, "99.9", "100.1", "100", DataQuality.LIVE, NOW.minusSeconds(20)));
    }

    public final TradingData data = (TradingData) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TradingData.class}, (proxy, method, arguments) -> switch (method.getName()) {
        case "instrument" -> java.util.stream.Stream.concat(java.util.stream.Stream.of(SHARE), links.values().stream().map(ProductLink::instrument))
                .filter(one -> one.id().equals(((InstrumentRef) arguments[0]).instrumentId())).findFirst();
        case "listings" -> !connected ? List.of() : ((InstrumentRef) arguments[0]).instrumentId().equals("DEMO-A") ? List.of(HOME, GERMANY)
                : List.of(venue(((InstrumentRef) arguments[0]).instrumentId(), "STU", "EUR"));
        case "quote" -> {
            String venue = ((Listing) arguments[0]).exchangeId();
            read.add(venue);
            if (slow.containsKey(venue)) slow.get(venue).await();
            yield quotes.getOrDefault(venue, QuoteSnapshot.unavailable((Listing) arguments[0], "keiner"));
        }
        case "followQuote" -> {
            String venue = ((Listing) arguments[0]).exchangeId();
            @SuppressWarnings("unchecked") Consumer<QuoteSnapshot> reader = (Consumer<QuoteSnapshot>) arguments[1];
            streams.put(venue, reader);
            if (quotes.containsKey(venue)) reader.accept(quotes.get(venue));
            yield (Subscription) () -> streams.remove(venue);
        }
        case "followAccount" -> {
            @SuppressWarnings("unchecked") Consumer<AccountState> reader = (Consumer<AccountState>) arguments[0];
            account = account.andThen(reader);
            yield (Subscription) () -> account = state -> { };
        }
        case "account" -> state();
        case "productSheet" -> {
            read.add("page");
            yield Optional.empty();
        }
        case "bars" -> TradingData.unavailable(TradingMode.DEMO, "").bars((Listing) arguments[0], (HistoryRequest) arguments[1]);
        case "underlying" -> UnderlyingLink.unknown((InstrumentRef) arguments[0], "Test");
        case "calendar" -> calendar;
        case "fxRate" -> {
            BigDecimal rate = rates.get("" + arguments[0] + arguments[1]);
            yield rate == null ? Sourced.unavailable("Test", "keiner") : Sourced.of(rate, NOW, "Test", DataQuality.LIVE);
        }
        default -> throw new AssertionError(method.getName());
    });

    final DerivativeAnalysis analysis = (DerivativeAnalysis) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {DerivativeAnalysis.class}, (proxy, method, arguments) -> switch (method.getName()) {
        case "complete" -> arguments[0];
        case "curve" -> {
            valued.add((MarketInputs) arguments[3]);
            yield Optional.ofNullable(curves.getOrDefault(((DerivativeTerms) arguments[0]).product().wkn(), curve));
        }
        default -> throw new AssertionError(method.getName());
    });

    public final ProductLinks service = new ProductLinks() {
        @Override public ProductLink find(Instrument instrument) {
            return links.getOrDefault(instrument.id(), ProductLink.itself(instrument));
        }

        @Override public List<ProductLink> on(Instrument underlying) {
            return links.values().stream().filter(link -> link.known() && link.subject().id().equals(underlying.id()))
                    .sorted(java.util.Comparator.comparing(link -> link.instrument().id())).toList();
        }

        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            linked = linked.andThen(listener);
            return () -> linked = changed -> { };
        }

        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }

        @Override public void choose(Instrument product, Instrument underlying) { }
    };

    public TradingEnvironment environment(Clock clock) {
        return TradingEnvironment.forTest(TradingMode.DEMO, clock);
    }

    ProductSituations situations() {
        return situations(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    public ProductSituations situations(Clock clock) {
        TradingEnvironment environment = environment(clock);
        return new ProductSituations(service, Holdings.of(data), data, analysis, MarketDataModule.create(environment, data), ListingPreference.first(), environment);
    }

    /** With threads of its own, as in the running program, so that a slow venue does not stop everything. */
    ProductSituations situations(Clock clock, Duration late) {
        TradingEnvironment environment = new TradingEnvironment(TradingMode.DEMO, clock, work -> Thread.ofVirtual().start(work));
        return new ProductSituations(service, Holdings.of(data), data, analysis, MarketDataModule.create(environment, data), ListingPreference.first(), environment, late);
    }
}
