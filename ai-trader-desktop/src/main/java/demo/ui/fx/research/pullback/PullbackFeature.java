package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.adapter.sec.SecHttp;
import com.aresstack.aitrader.adapter.sec.SecMarketFigures;
import com.aresstack.aitrader.analysis.pullback.LocalPullbackRadar;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.application.pullback.KnownCompanies;
import com.aresstack.aitrader.application.pullback.PullbackCompanies;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.pullback.PullbackTools;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.StockFiguresPort;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Entry point of the pullback radar: stocks that fell, why, and what followed similar falls. Offers the service
 * {@link PullbackRadar}, the tools of the advisors and the window.
 */
public final class PullbackFeature {
    private PullbackFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        // Without a broker there is neither an index nor a price; the program then does not offer the window.
        if (context == null || context.overview() == null) return;
        ResearchServices services = setup.services();
        Clock clock = setup.environment().clock();
        boolean demo = DemoMode.active();
        PullbackFiles files = new PullbackFiles(setup.folder("pullback"));
        DeskMarkets markets = new DeskMarkets(context, services, demo);
        BooleanSupplier online = () -> context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
        PullbackCompanies companies = new KnownCompanies(() -> services.find(EventCalendar.class).orElse(null), context::securityInfo,
                () -> services.find(InsiderTrades.class).orElse(null), figures(services, demo, clock), services.findOr(CurrencyRates.class, CurrencyRates.none()), clock);
        LocalPullbackRadar radar = new LocalPullbackRadar(new LocalPullbackRadar.Parts(markets, history(services), services.find(HistoryKeeper.class).orElse(null),
                new DeskQuotes(context.overview()), demo ? invented(services, clock) : sources(context, services, clock), companies,
                new ModelSentence(services), files, online, clock));
        // Closed with the other research services when the application ends.
        services.provide(PullbackRadar.class, radar);
        DerivativeAnalysis valuation = context.trading() == null ? DerivativeAnalysis.unavailable("Ohne Broker keine Berechnung.") : context.trading().derivatives();
        PullbackDesk desk = new PullbackDesk(radar, files, markets, services, valuation, clock);
        services.provide(PullbackDesk.class, desk);
        setup.views().panel(PanelKind.PULLBACKS, (state, shared, workspace) -> new PullbackPanel(desk, state, shared, workspace));
        PullbackActions.register(desk, services);
        PullbackTools.register(setup.tools(), radar, new ShareFinder(context.overview(), services, desk::viewed, online), desk::open, desk::product);
        setup.environment().worker().execute(() -> files.forgetOld(clock.instant()));
    }

    /** The features are installed in any order, so every partner is looked up when it is needed. */
    private static List<CauseSource> sources(DesktopContext context, ResearchServices services, Clock clock) {
        SymbolLookup symbols = instrument -> services.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).orElseGet(() -> SymbolMatch.none(""));
        return CauseSources.of(() -> services.find(EventCalendar.class).orElse(null), context::news, () -> services.find(MarketContext.class).orElse(null),
                () -> services.find(InsiderTrades.class).orElse(null), context::securityInfo, symbols, clock);
    }

    /** In the demo mode only the stories of the invented market count; its other headlines speak of days that are not in its prices. */
    private static List<CauseSource> invented(ResearchServices services, Clock clock) {
        return List.of(CauseSources.calendar(() -> services.find(EventCalendar.class).orElse(null), instrument -> SymbolMatch.none("")), DemoCases.stories(clock),
                CauseSources.insiders(() -> services.find(InsiderTrades.class).orElse(null)));
    }

    /** Profits as the screener knows them; for a company it has not loaded yet, those shipped with the program. */
    private static Function<String, Optional<StockFigures>> figures(ResearchServices services, boolean demo, Clock clock) {
        StockFiguresPort port = demo ? new DemoStockFigures(LocalDate.now(clock)) : new SecMarketFigures(new SecHttp(() -> ""), clock);
        AtomicReference<Map<String, StockFigures>> shipped = new AtomicReference<>();
        return isin -> services.find(StockDesk.class).flatMap(stocks -> stocks.stock(isin)).flatMap(StockFacts::figures).or(() -> {
            if (shipped.get() == null) shipped.set(port.shipped());
            return Optional.ofNullable(shipped.get().get(isin));
        });
    }

    private static DailyHistory history(ResearchServices services) {
        return new DailyHistory() {
            @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
                return services.find(DailyHistory.class).flatMap(history -> history.series(isin, name, market, sessions));
            }

            @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
                return services.find(DailyHistory.class).flatMap(history -> history.stored(isin, market));
            }
        };
    }
}
