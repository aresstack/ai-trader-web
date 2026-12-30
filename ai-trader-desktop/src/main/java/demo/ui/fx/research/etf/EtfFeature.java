package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.finviz.etf.FinvizEtfTable;
import com.aresstack.aitrader.analysis.research.etf.EtfScreener;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;

/**
 * Entry point of the feature "S11: ETF-Screener mit Kostenvergleich". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels and briefing sections through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 */
public final class EtfFeature {
    private EtfFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return context.overview().search(query); }
            @Override public InstrumentSearchResult find(String query) { return context.overview().findInstruments(query); }
            @Override public Optional<Instrument> resolve(String instrumentId) { return context.overview().instrument(instrumentId); }
        };
        EtfWebSources web = web(setup);
        EtfWorkbench bench = new EtfWorkbench(new EtfFiles(setup.folder("etf")), search, context.overview()::listings,
                context.overview()::marketData, context.orderCapabilities(), context.trading().costs(), new FinvizEtfTable(),
                setup.environment().clock(), () -> context.trading().data().brokerCosts(), web,
                setup.services().findOr(CurrencyRates.class, CurrencyRates.none()));
        // Other features and a later assistant reach the screener and the cost comparison by their class.
        setup.services().provide(EtfScreener.class, bench.screener());
        setup.services().provide(EtfVariants.class, bench.variants());
        setup.services().provide(EtfMasterDataPort.class, web.masterData());
        setup.views().panel(PanelKind.ETF_SCREENER, (state, panelContext, workspace) -> new Panel(bench, panelContext, workspace));
    }

    /** The broker's public fund pages are read in live mode only; the demo mode never leaves the machine. */
    private static EtfWebSources web(ResearchSetup setup) {
        if (demo.ui.fx.DemoMode.active()) {
            // The application-wide demo lists invented funds; their stated master data come with them.
            return new EtfWebSources(setup.folder("etf"),
                    com.aresstack.aitrader.adapter.demo.app.DemoEtfs.masterData(setup.environment().clock()),
                    EtfWebSources.offline(setup.folder("etf"), "Im Demo-Modus werden keine Seiten gelesen.").search());
        }
        if (setup.environment().mode() == com.aresstack.aitrader.domain.trading.TradingMode.DEMO) {
            return EtfWebSources.offline(setup.folder("etf"), "Im Demo-Modus werden keine Seiten gelesen.");
        }
        return EtfWebSources.comdirect(setup.folder("etf"),
                () -> new com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge(true), setup.environment().clock());
    }

    /** The screener as a workspace window; it has no instrument of its own and follows no group. */
    private static final class Panel implements WorkspacePanel {
        private final EtfScreenerView view;
        private final DesktopContext context;
        private final ChangeListener<ConnectionController.State> connectionListener;

        Panel(EtfWorkbench bench, DesktopContext context, FxWorkspace workspace) {
            this.context = context;
            view = new EtfScreenerView(bench, context.worker(), () -> context.connection().state() == ConnectionController.State.CONNECTED,
                    (instrument, listing) -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing)));
            connectionListener = (property, was, state) -> view.connectionChanged();
            context.connection().stateProperty().addListener(connectionListener);
        }

        @Override public Node node() { return view; }
        @Override public ObservableValue<String> title() { return view.titleProperty(); }
        @Override public List<MenuItem> options() { return view.options(); }
        @Override public boolean needsInstrument() { return false; }
        @Override public void refresh() { view.refresh(); }
        @Override public void apply(PanelState state) { }
        @Override public void selectionChanged(Selection selection) { }

        @Override public void close() {
            context.connection().stateProperty().removeListener(connectionListener);
            view.close();
        }
    }
}
