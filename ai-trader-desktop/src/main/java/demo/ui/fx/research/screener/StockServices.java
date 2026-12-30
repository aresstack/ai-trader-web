package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.adapter.sec.SecHttp;
import com.aresstack.aitrader.adapter.sec.SecMarketFigures;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.alerts.AlertField;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.alerts.AlertSearches;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Sets up what screener, sectors, market map and everything else that looks at whole markets share: the daily bars and the
 * one {@link HistoryKeeper} that collects them in the background, sector and figures of every company, the
 * {@link StockDesk} with the state of every market, and the {@link SearchDesk} with the searches.
 *
 * @param universes the indexes that can be searched
 * @param history   the daily bars, read from the broker once for everybody
 * @param connected whether the broker can be asked right now
 * @param searches  runs the searches; its {@code stocks()} hold the state of the markets
 */
record StockServices(IndexUniverses universes, DailyHistory history, BooleanSupplier connected, SearchDesk searches) {
    /** The figures of the companies are asked for when the start of the program is over. */
    private static final Duration AFTER_START = Duration.ofMinutes(3);

    /** Null when the application runs without a broker's prices or without indexes. */
    static StockServices install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        if (context == null || context.indices() == null || context.overview() == null) return null;
        boolean demo = DemoMode.active();
        Clock clock = setup.environment().clock();
        ConnectionController connection = context.connection();
        BooleanSupplier connected = () -> connection != null && connection.state() == ConnectionController.State.CONNECTED;
        CachedDailyHistory history = new CachedDailyHistory(demo ? new BrokerDailySource(context, 0) : new BrokerDailySource(context),
                new DailyHistoryFiles(setup.folder("history")), connected, clock);
        StockServices services = create(setup.services(), context, history, connected, setup.folder("screener"), clock,
                demo ? new DemoStockFigures(LocalDate.now(clock)) : Watched.market(MarketIntel.get().sources(), SourceCatalog.SEC.id(),
                        new SecMarketFigures(new SecHttp(() -> ""), clock)), demo);
        // A check does not wait for it: a whole market takes minutes.
        if (!demo) MarketIntel.get().sources().alsoCheck(SourceCatalog.SEC.id(), () -> context.worker().execute(services.searches().stocks()::figuresAgain));
        if (connection != null) connection.stateProperty().addListener((observable, before, now) -> {
            if (now != ConnectionController.State.CONNECTED) return;
            setup.services().find(HistoryKeeper.class).ifPresent(HistoryKeeper::wake);
            if (!demo) later(context.worker(), services.searches().stocks()::refreshFigures);
        });
        return services;
    }

    private static void later(Executor worker, Runnable task) {
        CompletableFuture.delayedExecutor(AFTER_START.toMillis(), TimeUnit.MILLISECONDS, worker).execute(task);
    }

    /** @param folder where searches and figures are kept; null keeps them for this session only */
    static StockServices create(ResearchServices services, DesktopContext context, CachedDailyHistory history, BooleanSupplier connected,
                                Path folder, Clock clock, StockFiguresPort port, boolean demo) {
        IndexDirectory directory = context.indices();
        IndexUniverses universes = new IndexUniverses(directory::catalog, directory::composition);
        StockSectors sectors = new StockSectors();
        if (demo) sectors.add(DemoStockFigures.sectors());
        StockMarkets markets = new StockMarkets(universes, directory, context.watchlists(), sectors,
                () -> services.findOr(ProductLinks.class, ProductLinks.none()));
        HistoryKeeper keeper = new HistoryKeeper(history, markets::group, connected, clock,
                demo ? HistoryKeeper.Pace.immediate() : HistoryKeeper.Pace.gentle());
        FigureBook figures = new FigureBook(port, folder == null ? null : folder.resolve("figures.json"), context.securityInfo(),
                services.findOr(CurrencyRates.class, CurrencyRates.none()), clock);
        ReportDates reports = new ReportDates(() -> services.find(EventCalendar.class), demo ? DemoStockFigures::reports : (from, to) -> Map.of());
        StockDesk stocks = new StockDesk(history, keeper, markets, sectors, figures, reports,
                () -> services.findOr(CurrencyRates.class, CurrencyRates.none()), clock);
        SearchBook book = new SearchBook(folder == null ? null : folder.resolve("searches.json"));
        SearchBells bells = new SearchBells(() -> services.find(AlertDesk.class), clock);
        SearchDesk searches = new SearchDesk(stocks, book, bells, () -> context.worker().execute(() -> Stagehand.get().open(PanelKind.SCREENER, null)));
        services.provide(DailyHistory.class, history);
        services.provide(IndexUniverses.class, universes);
        services.provide(StockSectors.class, sectors);
        services.provide(SectorFunds.class, demo ? DemoEtfs.sectorFunds() : new SectorFunds());
        services.provide(HistoryKeeper.class, keeper);
        services.provide(StockDesk.class, stocks);
        services.provide(SearchDesk.class, searches);
        services.provide(ViewMemory.class, new ViewMemory(folder == null ? null : folder.resolve("view.json"), context.worker()));
        services.provide(AlertSearches.class, new AlertSearches() {
            @Override public List<AlertField.Choice> choices() {
                return searches.places().stream().map(place -> new AlertField.Choice(SearchBells.profile(place), searches.label(place))).toList();
            }

            @Override public void open(String profile) {
                SearchBells.place(profile).ifPresent(searches::open);
            }
        });

        // The user's own lists first: they are short and matter most.
        Set<String> wanted = new HashSet<>();
        Runnable wish = () -> {
            synchronized (wanted) {
                Set<String> lists = new HashSet<>();
                markets.all().stream().filter(StockMarkets.Market::watchlist).forEach(list -> lists.add(list.id()));
                lists.stream().filter(wanted::add).forEach(id -> keeper.want("markets", id, HistoryKeeper.FIRST_SESSIONS));
                wanted.removeIf(id -> {
                    if (lists.contains(id)) return false;
                    keeper.forget("markets", id);
                    return true;
                });
            }
        };
        markets.onChange(() -> {
            keeper.regroup();
            context.worker().execute(wish);
        });
        context.worker().execute(() -> {
            wish.run();
            for (IndexUniverses.Definition market : universes.definitions()) keeper.want("markets", market.code(), HistoryKeeper.FIRST_SESSIONS);
            keeper.start();
            bells.start(context.worker());
        });
        return new StockServices(universes, history, connected, searches);
    }
}
