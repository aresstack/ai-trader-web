package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.DemoMode;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.research.screener.StockMarkets;
import demo.ui.fx.research.screener.ViewMemory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Entry point of the feature "S7 und S10: Branchenvergleich und Marktkarte". The application calls {@link #install} once at
 * start; the feature provides its services through {@code setup.services()} and registers its
 * panels through {@code setup.views()}. Only the body changes, never the
 * signature. A failure in here is reported and leaves every other feature running.
 *
 * <p>Both windows, the tool of the advisors and the search in the title bar read one state: that of the {@link StockDesk},
 * taken apart by the {@link SectorDesk}, which others may ask too.
 */
public final class SectorsFeature {
    /** Between the windows and the settings: who types "Halbleiter" means the industry. */
    private static final int SEARCH_ORDER = 350;
    /** One company every few seconds: nobody waits for it, and the provider should not notice it. */
    private static final long TOP_UP_PAUSE_MILLIS = 6_000;

    private SectorsFeature() {
    }

    public static void install(ResearchSetup setup) {
        ResearchServices services = setup.services();
        StockDesk stocks = services.find(StockDesk.class).orElse(null);
        // Without a broker's prices there is no market to compare anything with.
        if (stocks == null) return;
        ViewMemory memory = services.find(ViewMemory.class).orElseThrow();
        SectorDesk desk = new SectorDesk(stocks, services.findOr(SectorFunds.class, new SectorFunds()), setup.environment().worker(),
                kind -> Stagehand.get().open(kind, null), isin -> fund(setup, isin));
        services.provide(SectorDesk.class, desk);
        collectCompanyData(setup, stocks);
        setup.views().panel(PanelKind.SECTORS, (state, context, workspace) -> new SectorsPanel(new SectorsView(context, workspace, desk, memory, state.panelId())));
        setup.views().panel(PanelKind.MARKET_MAP, (state, context, workspace) -> new MapPanel(new MapView(context, workspace, desk, memory, state.panelId())));
        setup.tools().topic(SectorTools.TOPIC);
        setup.tools().register(SectorTools.read(desk, memory));
        services.find(ProgramSearch.class).ifPresent(search -> setup.environment().worker().execute(() -> {
            List<ProgramEntry> entries = entries(desk);
            search.register("sectors", SEARCH_ORDER, () -> entries);
        }));
    }

    private static Optional<Instrument> fund(ResearchSetup setup, String isin) {
        return setup.context().overview().findInstruments(isin).instruments().stream().filter(found -> isin.equalsIgnoreCase(found.isin())).findFirst();
    }

    /** Every sector and every industry in it by its name, so that they are found from the title bar. */
    static List<ProgramEntry> entries(SectorDesk desk) {
        Map<Sector, Map<String, Integer>> industries = new TreeMap<>();
        for (StockSectors.Classified share : StockSectors.shipped()) {
            if (!share.industry().isBlank()) industries.computeIfAbsent(share.sector(), key -> new TreeMap<>()).merge(share.industry(), 1, Integer::sum);
        }
        List<ProgramEntry> entries = new ArrayList<>();
        for (Sector sector : Sector.values()) {
            entries.add(new ProgramEntry("Branche", sector.label(), "Zeigt, wie die Branche gegen den Markt läuft.", List.of("Sektor " + sector.label(), "Branche " + sector.label()),
                    () -> desk.open(PanelKind.SECTORS, new SectorDesk.Request(null, sector.name()))));
            industries.getOrDefault(sector, Map.of()).keySet().stream().filter(industry -> !industry.equals(sector.label())).forEach(industry ->
                    entries.add(new ProgramEntry("Branche", industry, "Zeigt, wie diese Teilbranche von " + sector.label() + " gegen den Markt läuft.", List.of(),
                            () -> desk.open(PanelKind.SECTORS, new SectorDesk.Request(null, sector.name() + "/" + industry)))));
        }
        return List.copyOf(entries);
    }

    /**
     * Value and figures of companies outside the USA come from comdirect's company pages, one company at a time, for the
     * market somebody looks at. American ones come from the SEC all at once.
     */
    private static void collectCompanyData(ResearchSetup setup, StockDesk stocks) {
        SecurityInformation information = setup.context().securityInfo();
        if (information == null || DemoMode.active() || "off".equalsIgnoreCase(System.getProperty("aitrader.sectors.masterdata"))) return;
        MasterDataTopUp topUp = new MasterDataTopUp(information, setup.environment().clock(), TOP_UP_PAUSE_MILLIS, () -> { });
        setup.services().provide(MasterDataTopUp.class, topUp);
        stocks.listen(new StockDesk.Listener() {
            @Override public void shown(String market) {
                setup.environment().worker().execute(() -> stocks.markets().group(market).map(HistoryGroup::members).ifPresent(members ->
                        topUp.want(members.stream().map(HistoryGroup.Member::isin).filter(isin -> !isin.startsWith("US")).toList())));
            }
        });
    }
}
