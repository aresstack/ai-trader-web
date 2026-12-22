package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.research.ResearchSetup;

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
        ScreenerDesk desk = ScreenerDesk.install(setup.folder("screener"), setup.environment().clock());
        setup.services().provide(Screeners.class, desk.screeners());
        setup.views().panel(PanelKind.SCREENER, (state, context, workspace) -> new ScreenerPanel(new ScreenerView(context, workspace, desk)));
    }
}
