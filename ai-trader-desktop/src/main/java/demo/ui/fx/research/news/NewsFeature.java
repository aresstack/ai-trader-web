package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.briefing.ReportDays;
import com.aresstack.aitrader.application.events.PastFigures;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;

/**
 * Entry point of the feature "S9 und S12: internationale Nachrichten und Insidergeschäfte". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class NewsFeature {
    private NewsFeature() {
    }

    public static void install(ResearchSetup setup) {
        MarketIntel intel = MarketIntel.get();
        // The export access is the one the screener settings hold; symbols assigned through a screener hit count as confirmed.
        var access = new demo.ui.fx.research.screener.FinvizAccessSettings(setup.folder("screener").resolve("finviz-access.json"));
        intel.setFinvizAccess(access::get);
        intel.setFinvizEntry(access::entry);
        intel.setScreenerSymbols(instrument -> setup.services()
                .find(com.aresstack.aitrader.application.research.screener.Screeners.class)
                .flatMap(screeners -> screeners.symbolOf(instrument.id(), instrument.isin()))
                .map(symbol -> new com.aresstack.aitrader.application.news.SymbolMatch(symbol, true, "über einen Screener-Treffer zugeordnet"))
                .orElseGet(() -> com.aresstack.aitrader.application.news.SymbolMatch.none("")));
        if (demo.ui.fx.DemoMode.active()) {
            // The demo asks no outside source: invented insider reports and invented international headlines.
            intel.install(new com.aresstack.aitrader.adapter.demo.app.DemoWorldNews(setup.environment().clock()), new com.aresstack.aitrader.adapter.demo.app.DemoInsiderTrades(setup.environment().clock()),
                    com.aresstack.aitrader.adapter.demo.app.DemoInsiderTrades.symbols(), setup.environment().clock());
        } else {
            intel.install(setup.folder("news"));
            // What companies published themselves, for the calendar and the page about a share.
            setup.services().provide(ReportDays.class, intel.reportDays());
            setup.services().provide(PastFigures.class, intel.pastFigures());
        }
        // Other features find the merged news, the insider reports and the symbol lookup by their type.
        setup.services().provide(CombinedNews.class, intel.news());
        setup.services().provide(InsiderTrades.class, intel.insider());
        // What the advisors look up about US companies without a window; registered as desk tools by the application.
        if (intel.context() != null) setup.services().provide(com.aresstack.aitrader.application.context.MarketContext.class, intel.context());
        if (intel.subscriptions() != null) {
            setup.services().provide(com.aresstack.aitrader.application.subscriptions.NewsSubscriptions.class, intel.subscriptions());
        }
        // German versions of foreign headlines, for every window that shows news.
        setup.services().provide(NewsInGerman.class, new NewsInGerman(() -> setup.services().find(BackgroundModel.class).orElse(null),
                demo.ui.fx.DemoMode.active() ? new DemoTranslations(setup.environment().clock().instant()) : new GermanNewsFiles(setup.folder("news")),
                setup.environment().clock().withZone(java.time.ZoneId.systemDefault())));
        // All news in one place, for the window and for whoever else wants to know what matters.
        setup.services().provide(NewsDesk.class, NewsDeskSetup.start(setup));
        setup.services().provide(NewsWindowMemory.class, new NewsWindowMemory(setup.folder("news").resolve("window.json")));
        setup.views().panel(PanelKind.NEWS_SUBSCRIPTIONS, (state, context, workspace) ->
                new SubscriptionsPanel(new SubscriptionsView(MarketIntel.get().subscriptions())));
        setup.services().provide(SymbolLookup.class, instrument -> intel.insider().symbolOf(instrument));
        setup.views().panel(PanelKind.INSIDER_TRADES, (state, context, workspace) -> new InsiderPanel(new InsiderView()));
        setup.views().section("news", "Nachrichten", 100, (context, workspace) -> {
            StoriesView view = new StoriesView(context, setup.services().find(NewsDesk.class).orElseThrow());
            view.setPrefHeight(320);
            return new ResearchViews.Section() {
                @Override public Node node() { return view; }
                @Override public void show(Selection selection) {
                    view.show(selection == null ? null : selection.instrument());
                }
                @Override public void close() { view.close(); }
            };
        });
        setup.views().section("insider", "Insidergeschäfte", 400, (context, workspace) -> {
            InsiderView view = new InsiderView(MarketIntel.get().insider(), true);
            return new ResearchViews.Section() {
                @Override public Node node() { return view; }
                @Override public void show(Selection selection) {
                    view.show(selection == null ? null : selection.instrument());
                }
                @Override public void close() { view.close(); }
            };
        });
    }

    /** The window of the news subscriptions; it follows no instrument. */
    private record SubscriptionsPanel(SubscriptionsView view) implements WorkspacePanel {
        @Override public Node node() { return view; }
        @Override public ObservableValue<String> title() { return view.titleProperty(); }
        @Override public boolean needsInstrument() { return false; }
        @Override public void refresh() { view.readAll(); }
        @Override public void apply(PanelState state) { }
        @Override public void selectionChanged(Selection selection) { }
        @Override public void close() { view.close(); }
    }

    /** The insider window: follows the selection of its group like the other instrument windows. */
    private record InsiderPanel(InsiderView view) implements WorkspacePanel {
        @Override public Node node() { return view; }
        @Override public ObservableValue<String> title() { return view.titleProperty(); }
        @Override public List<MenuItem> options() { return view.options(); }
        @Override public void refresh() { view.refresh(); }
        @Override public void apply(PanelState state) { }
        @Override public void selectionChanged(Selection selection) {
            view.show(selection == null ? null : selection.instrument());
        }
        @Override public void close() { view.close(); }
    }
}
