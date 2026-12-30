package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge;
import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.analysis.research.etf.EtfScreener;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.etf.EtfPositions;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.DemoMode;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.research.screener.StockInstruments;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.workspace.DesktopContext;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Entry point of the feature "S11: ETF-Screener mit Kostenvergleich". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 *
 * <p>The window, the tools of the advisors and the search in the title bar read one state, that of the {@link EtfDesk}. The
 * prices of the funds are collected by the {@link HistoryKeeper} like those of any market.
 */
public final class EtfFeature {
    /** After the sectors: who types "Technologie" sees the sector first and then its funds. */
    private static final int SEARCH_ORDER = 360;

    private EtfFeature() {
    }

    public static void install(ResearchSetup setup) {
        DesktopContext context = setup.context();
        ResearchServices services = setup.services();
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return context.overview().search(query); }
            @Override public InstrumentSearchResult find(String query) { return context.overview().findInstruments(query); }
            @Override public Optional<Instrument> resolve(String instrumentId) { return context.overview().instrument(instrumentId); }
        };
        EtfWebSources web = web(setup);
        EtfWorkbench bench = new EtfWorkbench(new EtfFiles(setup.folder("etf")), search, context.overview()::listings,
                context.overview()::marketData, context.orderCapabilities(), context.trading().costs(), setup.environment().clock(),
                () -> context.trading().data().brokerCosts(), web, services.findOr(CurrencyRates.class, CurrencyRates.none()));
        // Other features reach the search, the cost comparison and the figures of the funds by their class.
        services.provide(EtfScreener.class, bench.thorough());
        services.provide(EtfVariants.class, bench.variants());
        services.provide(EtfMasterDataPort.class, web.masterData());

        StockDesk stocks = services.find(StockDesk.class).orElse(null);
        DailyHistory history = services.find(DailyHistory.class).orElse(null);
        // Without a broker's prices there is nothing to compare.
        if (stocks == null || history == null) return;
        boolean demo = DemoMode.active();
        ViewMemory memory = services.find(ViewMemory.class).orElseThrow();
        EtfDesk desk = new EtfDesk(bench, demo ? DemoEtfs.catalog() : new EtfCatalog(), demo ? DemoEtfs.positions() : new EtfPositions(), stocks, history,
                () -> services.findOr(CurrencyRates.class, CurrencyRates.none()), isin -> StockInstruments.byIsin(context, isin),
                () -> Stagehand.get().open(PanelKind.ETF_SCREENER, null), setup.environment().worker());
        services.provide(EtfDesk.class, desk);
        services.find(HistoryKeeper.class).ifPresent(keeper -> setup.environment().worker().execute(() ->
                desk.areas().forEach(area -> keeper.want("etf", EtfDesk.group(area), HistoryKeeper.FIRST_SESSIONS))));
        setup.views().panel(PanelKind.ETF_SCREENER, (state, panels, workspace) -> new EtfPanel(new EtfView(panels, workspace, desk, memory, state.panelId())));
        setup.tools().topic(EtfTools.TOPIC);
        setup.tools().register(EtfTools.search(desk)).register(EtfTools.compare(desk));
        List<ProgramEntry> entries = entries(desk);
        services.find(ProgramSearch.class).ifPresent(program -> program.register("etf", SEARCH_ORDER, () -> entries));
    }

    /** Every area by its name, so that its funds are found from the title bar. */
    static List<ProgramEntry> entries(EtfDesk desk) {
        return desk.areas().stream().map(area -> new ProgramEntry("ETFs", "ETFs " + area.label(), "Zeigt die ETFs im Vergleich: Kosten, Größe und Verlauf.", others(area),
                () -> desk.open(new EtfDesk.Request(area, List.of())))).toList();
    }

    private static List<String> others(EtfArea area) {
        return List.of("ETF " + area.label(), "Fonds " + area.label(), "Sparplan " + area.label());
    }

    /** The broker's public fund pages are read in live mode only; the demo mode never leaves the machine. */
    private static EtfWebSources web(ResearchSetup setup) {
        Path folder = setup.folder("etf");
        Clock clock = setup.environment().clock();
        String reason = "Im Demo-Modus werden keine Seiten gelesen.";
        // The application-wide demo lists invented funds; their stated master data come with them.
        if (DemoMode.active()) return new EtfWebSources(folder, DemoEtfs.masterData(clock), EtfWebSources.offline(folder, reason).search());
        if (setup.environment().mode() == TradingMode.DEMO) return EtfWebSources.offline(folder, reason);
        return EtfWebSources.comdirect(folder, () -> new PlaywrightBrowserBridge(true), clock);
    }
}
