package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizNumbers;
import com.aresstack.aitrader.analysis.research.screener.LocalScreener;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.screener.ScreenerEvents;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.research.ResearchSetup;

import java.util.concurrent.atomic.AtomicBoolean;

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
        StockServices own = StockServices.install(setup);
        ScreenerDesk desk = ScreenerDesk.install(setup.folder("screener"), setup.environment().clock(),
                own == null ? null : new LocalScreener(own.universes(), own.history(), own.connected()));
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
        setup.views().panel(PanelKind.SCREENER, (state, context, workspace) -> own == null ? new ScreenerPanel(new ScreenerView(context, workspace, desk))
                : new SearchPanel(new SearchView(context, workspace, own.searches(), setup.services().find(ViewMemory.class).orElseThrow(), state.panelId()),
                        () -> new ScreenerView(context, workspace, desk)));
        WatchlistMenu.register(setup.context());
        // Demo mode only: an invented hit list, so the window is not empty without any import.
        DemoScreenerHits.install(screeners);
    }
}
