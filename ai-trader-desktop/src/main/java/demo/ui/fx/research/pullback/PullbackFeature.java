package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.analysis.pullback.LocalPullbackRadar;
import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.pullback.CauseSource;
import com.aresstack.aitrader.application.pullback.CauseSources;
import com.aresstack.aitrader.application.pullback.KnownCompanies;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.pullback.PullbackTools;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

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
        LocalPullbackRadar radar = new LocalPullbackRadar(new LocalPullbackRadar.Parts(markets, history(services), services.find(HistoryKeeper.class).orElse(null),
                new DeskQuotes(context.overview()), sources(context, services, clock),
                new KnownCompanies(() -> services.find(EventCalendar.class).orElse(null), context::securityInfo, () -> services.find(InsiderTrades.class).orElse(null), clock),
                new ModelSentence(() -> files.choices().sentence()), files, online, clock));
        // Closed with the other research services when the application ends.
        services.provide(PullbackRadar.class, radar);
        PullbackDesk desk = new PullbackDesk(radar, files, markets, services, clock);
        PullbackTools.register(setup.tools(), radar, new ShareFinder(context, markets, desk::viewed), desk::open, desk::product);
        setup.environment().worker().execute(() -> files.forgetOld(clock.instant()));
    }

    /** The features are installed in any order, so every partner is looked up when it is needed. */
    private static List<CauseSource> sources(DesktopContext context, ResearchServices services, Clock clock) {
        SymbolLookup symbols = instrument -> services.find(SymbolLookup.class).map(lookup -> lookup.symbolOf(instrument)).orElseGet(() -> SymbolMatch.none(""));
        return CauseSources.of(() -> services.find(EventCalendar.class).orElse(null), context::news, () -> services.find(MarketContext.class).orElse(null),
                () -> services.find(InsiderTrades.class).orElse(null), context::securityInfo, symbols, clock);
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
