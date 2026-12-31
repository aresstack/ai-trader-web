package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductDirectory;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductLookup;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.informer.CompanyDesk;
import demo.ui.fx.informer.JsonIndexDataStore;
import demo.ui.fx.informer.JsonSecurityInfoStore;
import demo.ui.fx.research.news.NewsDesks;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** The program's data services on the demo's invented companies, as a script's questions meet them. */
final class DemoLab {
    /** A Wednesday, 16:20 in Germany: Xetra is open, today's candle still moves. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-04T15:20:00Z"), ZoneId.of("Europe/Berlin"));
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    final ResearchServices services = new ResearchServices();
    final Prices prices = new Prices();
    /** What the broker was asked for. */
    final List<HistoryRequest> requests = new ArrayList<>();
    /** By ISIN, the names people know that the broker writes differently. */
    final Map<String, String> commonNames = new HashMap<>();
    final DesktopContext context;
    final LabData data;
    /** While true, nobody has logged in to the broker. */
    boolean offline;
    /** What the broker makes of a candle. */
    UnaryOperator<Candle> candles = UnaryOperator.identity();
    private final Path home;
    private final TradingEnvironment environment;
    private final DemoBroker broker;

    DemoLab(Path home) {
        this(home, CLOCK);
    }

    DemoLab(Path home, Clock clock) {
        this.home = home;
        environment = TradingEnvironment.forTest(TradingMode.DEMO, clock);
        broker = DemoBroker.create(environment);
        broker.connect();
        HistoricalDataPort history = broker.historicalDataPort();
        InstrumentSearchPort search = broker.instrumentSearchPort();
        MarketOverview overview = new MarketOverview(new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) {
                if (offline) throw new IllegalStateException("Keine TBMX-Verbindung");
                return search.search(query);
            }

            @Override public Optional<Instrument> resolve(String instrumentId) {
                return search.resolve(instrumentId);
            }

            @Override public Optional<String> commonName(Instrument instrument) {
                return Optional.ofNullable(commonNames.get(instrument.isin()));
            }
        }, broker.listingPort(), new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                requests.add(request);
                HistoricalDataSnapshot loaded = history.load(listing, request);
                return new HistoricalDataSnapshot(loaded.listing(), loaded.period(), loaded.candles().stream().map(candles).toList(),
                        loaded.expectedClosingTime(), loaded.lastAggregateEndTime());
            }

            @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                                    Consumer<Throwable> onError) {
                throw new AssertionError("a script never listens");
            }
        }, broker.marketDataPort(), broker.newsPort());
        IndexDirectory indexes = new IndexDirectory(broker.indexCatalogPort(), broker.indexMembersPort(), new JsonIndexDataStore(home));
        indexes.refreshCompositions(indexes.refreshCatalog().indexes().stream().map(index -> index.isin()).toList());
        SecurityInformation information = new SecurityInformation(broker.securityInfoPort(), new JsonSecurityInfoStore(home), () -> java.time.Duration.ofDays(1));
        context = new DesktopContext(overview, new LiveNews(broker.newsPort()), new ReadNewsArticle(id -> ""), new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml"))),
                null, null, ListingPreference.first(), Runnable::run, indexes, null, null, null, null, null, null, information, null, null, services);
        prices.overview = overview;
        services.provide(DailyHistory.class, prices);
        services.provide(IndexUniverses.class, new IndexUniverses(indexes::catalog, indexes::composition));
        data = new LabData(context, services, CompanyDesk.lookup(context, false), symbol -> Optional.empty(), clock);
    }

    /** From now on there are the news of the demo's broker, at the one place the news window reads them from as well. */
    void readNews() {
        services.provide(NewsDesk.class, NewsDesks.of(context.news(), environment.clock()));
    }

    /** From now on the demo's warrants and certificates are looked up and calculated as in the program. */
    void calculateProducts() {
        DerivativeAnalysis analysis = DerivativeModule.create(environment, null);
        ProductLinks links = new ProductDirectory(new ProductLookup(broker.tradingData(), analysis, ListingPreference.first(), UnaryOperator.identity())::look, new ProductDirectory.Store() {
            @Override public List<ProductLink> load() {
                return List.of();
            }

            @Override public void save(List<ProductLink> all) {
            }
        }, Runnable::run, environment.clock(), () -> !offline);
        services.provide(ProductSituations.class, new ProductSituations(links, Holdings.of(broker.tradingData()), broker.tradingData(), analysis,
                MarketDataModule.create(environment, broker.tradingData()), ListingPreference.first(), environment));
    }

    /** A product of this kind on a share or an index, by its ISIN. */
    String product(String underlying, ProductType type) {
        return broker.derivatives().example(underlying, type).orElseThrow().isin();
    }

    /** The program without a single window open: what the user looks at is what a test selects. */
    FxWorkspace workspace() {
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        return new FxWorkspace(perspectives.active(), new WorkspaceCommandBus(perspectives, context.overview(), ListingPreference.first(), context.watchlists(), null, Runnable::run));
    }

    /** The shared store of daily prices: what was asked for is kept, and a test may keep something itself. */
    static final class Prices implements DailyHistory {
        final Map<String, DailySeries> kept = new HashMap<>();
        final List<String> asked = new ArrayList<>();
        private MarketOverview overview;

        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            asked.add(isin);
            Optional<Instrument> instrument = BrokerInstruments.byIsin(overview, isin);
            if (instrument.isEmpty()) return Optional.empty();
            Listing listing = overview.listings(instrument.get()).get(0);
            LocalDate since = LocalDate.now(CLOCK).minusDays(sessions * 7L / 5);
            List<DailyBar> bars = overview.history(listing, new HistoryRequest(since, AggregationPeriod.ONE_DAY)).candles().stream()
                    .map(candle -> new DailyBar(candle.time().atZone(BERLIN).toLocalDate(), candle.open(), candle.high(), candle.low(), candle.close(), candle.volume())).toList();
            DailySeries series = new DailySeries(isin, instrument.get().id(), "", instrument.get().name(), "", listing, true, since, bars, CLOCK.instant());
            kept.put(isin, series);
            return Optional.of(series);
        }

        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
            return Optional.ofNullable(kept.get(isin));
        }
    }
}
