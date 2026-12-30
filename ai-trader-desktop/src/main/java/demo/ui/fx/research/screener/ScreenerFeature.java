package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizNumbers;
import com.aresstack.aitrader.analysis.research.screener.LocalScreener;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.application.research.screener.ScreenerEvents;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Entry point of the feature "S6: Screener-Profile und Trefferlisten". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class ScreenerFeature {
    private ScreenerFeature() {
    }

    public static void install(ResearchSetup setup) {
        ScreenerDesk desk = ScreenerDesk.install(setup.folder("screener"), setup.environment().clock(), local(setup));
        Screeners screeners = desk.screeners();
        // Other research features find the central key store here; keys never go into settings files.
        setup.services().provide(com.aresstack.aitrader.application.port.AccessKeyVault.class, demo.ui.fx.connection.AccessKeys.shared());
        setup.services().provide(Screeners.class, screeners);
        // Sector comparison and market map mark the hits of the run accepted last.
        setup.services().provide(ScreenerHits.class, ScreenerEvents.hits(screeners));
        // The calendar may be installed after this feature, so it is looked up when a run arrives.
        AtomicBoolean grouped = new AtomicBoolean();
        screeners.onAccepted((profile, run) -> setup.services().find(EventCalendar.class).ifPresent(calendar -> {
            if (grouped.compareAndSet(false, true)) {
                calendar.registerGroup(ScreenerEvents.GROUP, () -> ScreenerEvents.currentSymbols(screeners));
            }
            // A computed run carries no report dates; there is nothing to record from it.
            if (!LocalScreener.PROVIDER.equals(profile.provider())) calendar.record(ScreenerEvents.of(screeners, profile, run, FinvizNumbers::parse));
        }));
        setup.views().panel(PanelKind.SCREENER, (state, context, workspace) -> new ScreenerPanel(new ScreenerView(context, workspace, desk)));        // Demo mode only: an invented hit list, so the window is not empty without any import.
        DemoScreenerHits.install(screeners);
    }

    /**
     * The screener computed from collected index members and the broker's daily bars; null when
     * the application runs without them. The daily bars are offered to the other features as
     * {@link DailyHistory}, so several hundred histories are read from the broker only once, and
     * one {@link HistoryKeeper} collects them in the background for everybody.
     */
    private static LocalScreener local(ResearchSetup setup) {
        DesktopContext context = setup.context();
        if (context == null || context.indices() == null || context.overview() == null) return null;
        BooleanSupplier connected = () -> context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
        CachedDailyHistory history = new CachedDailyHistory(DemoMode.active() ? new BrokerDailySource(context, 0) : new BrokerDailySource(context),
                new DailyHistoryFiles(setup.folder("history")), connected, setup.environment().clock());
        setup.services().provide(DailyHistory.class, history);
        IndexDirectory directory = context.indices();
        IndexUniverses universes = new IndexUniverses(directory::catalog, directory::composition);
        setup.services().provide(IndexUniverses.class, universes);
        setup.services().provide(HistoryKeeper.class, keeper(setup, history, universes, connected));
        return new LocalScreener(universes, history, connected);
    }

    /** Keeps the daily bars of every market the screener offers; other features add their own wishes. */
    private static HistoryKeeper keeper(ResearchSetup setup, CachedDailyHistory history, IndexUniverses universes, BooleanSupplier connected) {
        HistoryKeeper keeper = new HistoryKeeper(history, universes::group, connected, setup.environment().clock(),
                DemoMode.active() ? HistoryKeeper.Pace.immediate() : HistoryKeeper.Pace.gentle());
        for (IndexUniverses.Definition market : universes.definitions()) keeper.want("markets", market.code(), HistoryKeeper.FIRST_SESSIONS);
        setup.context().indices().observe(event -> {
            if (event instanceof IndexDirectory.Event.CompositionUpdated) keeper.regroup();
        });
        if (setup.context().connection() != null) {
            setup.context().connection().stateProperty().addListener((observable, before, now) -> {
                if (now == ConnectionController.State.CONNECTED) keeper.wake();
            });
        }
        keeper.start();
        return keeper;
    }
}
