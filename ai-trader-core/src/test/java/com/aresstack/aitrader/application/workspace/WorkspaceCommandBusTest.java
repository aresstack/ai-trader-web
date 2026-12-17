package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceCommandBusTest {
    private final Instrument sap = new Instrument("SAP", "SAP SE", "", "", "", "716460", null, List.of("FRA", "ETR"));
    private final Instrument siemens = new Instrument("SIE", "Siemens", "", "", "", "723610", null, List.of("ETR"));
    private final Listing sapFra = new Listing(new ListingId("SAP.FRA"), "SAP", "FRA", "Frankfurt", "EUR", null);
    private final Listing sapEtr = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final Listing sieEtr = new Listing(new ListingId("SIE.ETR"), "SIE", "ETR", "Xetra", "EUR", null);
    private final List<WorkspaceEvent> events = new CopyOnWriteArrayList<>();
    private final Workspace workspace = new Workspace(WorkspaceState.empty("test", "Test"));

    private MarketOverview overview() {
        return new MarketOverview(query -> List.of(sap, siemens).stream()
                .filter(i -> i.id().equalsIgnoreCase(query) || i.wkn().equals(query)).toList(),
                instrument -> instrument == sap ? List.of(sapFra, sapEtr) : List.of(sieEtr),
                null, listing -> null, List::of);
    }

    private WorkspaceCommandBus bus(java.util.concurrent.Executor executor) {
        workspace.observe(events::add);
        ListingPreference xetra = listings -> listings.stream().filter(l -> l.exchangeId().equals("ETR")).findFirst();
        return new WorkspaceCommandBus(workspace, overview(), xetra, null, null, executor);
    }

    @Test void selectionUpdatesGroupAndCarriesSourceWithoutEcho() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        bus.execute(OpenPanel.of(PanelKind.CHART)).get();
        bus.execute(new OpenPanel(PanelKind.CHART, "B", null, false)).get();
        bus.execute(new OpenPanel(PanelKind.NEWS, null, null, false)).get();
        CommandResult result = bus.execute(SelectInstrument.of("A", sap).from("chart-1")).get();
        assertTrue(result.ok(), result.message());
        WorkspaceState state = result.state();
        assertEquals(sapEtr, state.selection("A").orElseThrow().listing(), "preferred venue chosen");
        assertTrue(state.selection("B").isEmpty(), "other group untouched");
        InstrumentSelected selected = events.stream().filter(InstrumentSelected.class::isInstance)
                .map(InstrumentSelected.class::cast).findFirst().orElseThrow();
        assertEquals("chart-1", selected.sourcePanelId(), "projection can skip the originating panel");
        assertEquals(2, state.panelsInGroup("A").size() + state.panelsInGroup("B").size());
        assertFalse(state.panels().get(2).linked());
    }

    @Test void resolvesInstrumentAndListingByIdAndRejectsForeignListing() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        assertTrue(bus.execute(SelectInstrument.byId("A", "716460")).get().ok());
        assertEquals("SAP", workspace.state().selection("A").orElseThrow().instrument().id());
        assertTrue(bus.execute(new SelectListing("A", null, "SAP.FRA", null)).get().ok());
        assertEquals(sapFra, workspace.state().selection("A").orElseThrow().listing());
        CommandResult foreign = bus.execute(new SelectListing("A", sieEtr, null, null)).get();
        assertFalse(foreign.ok());
        CommandResult unknown = bus.execute(SelectInstrument.byId("A", "NOPE")).get();
        assertFalse(unknown.ok());
        assertTrue(events.stream().anyMatch(SelectionFailed.class::isInstance));
    }

    @Test void discardsLookupThatFinishesAfterNewerSelection() throws Exception {
        CountDownLatch slowLookupStarted = new CountDownLatch(1);
        CountDownLatch releaseSlowLookup = new CountDownLatch(1);
        MarketOverview slow = new MarketOverview(query -> List.of(sap), instrument -> {
            if (instrument == sap) {
                slowLookupStarted.countDown();
                try {
                    releaseSlowLookup.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return List.of(sapFra, sapEtr);
            }
            return List.of(sieEtr);
        }, null, listing -> null, List::of);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            WorkspaceCommandBus bus = new WorkspaceCommandBus(workspace, slow, null, null, null, executor);
            var first = bus.execute(SelectInstrument.of("A", sap));
            assertTrue(slowLookupStarted.await(5, TimeUnit.SECONDS));
            assertTrue(bus.execute(SelectInstrument.of("A", siemens)).get(5, TimeUnit.SECONDS).ok());
            releaseSlowLookup.countDown();
            first.get(5, TimeUnit.SECONDS);
            assertEquals(siemens, workspace.state().selection("A").orElseThrow().instrument(),
                    "late answer must not overwrite the newer selection");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void configuresChartsPerGroupAndClosesPanels() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String first = bus.execute(OpenPanel.of(PanelKind.CHART)).get().reference();
        String second = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        assertNotEquals(first, second);
        assertEquals(first, bus.execute(OpenPanel.of(PanelKind.CHART)).get().reference(), "focus existing");
        bus.execute(new ConfigureChart(second, null, ChartRange.ONE_YEAR, null, null, null)).get();
        bus.execute(new ConfigureChart(null, "A", null, AggregationPeriod.ONE_DAY, null, false)).get();
        ChartSettings one = (ChartSettings) workspace.state().panel(first).orElseThrow().settings();
        ChartSettings two = (ChartSettings) workspace.state().panel(second).orElseThrow().settings();
        assertEquals(ChartRange.FIVE_DAYS, one.range());
        assertEquals(ChartRange.ONE_YEAR, two.range());
        assertEquals(AggregationPeriod.ONE_DAY, one.period());
        assertEquals(AggregationPeriod.ONE_DAY, two.period());
        assertFalse(one.showVolume());
        bus.execute(new ClosePanel(first)).get();
        assertEquals(1, workspace.state().panels().size());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelClosed closed && closed.panelId().equals(first)));
        bus.execute(new UndockPanel(second, true)).get();
        assertTrue(workspace.state().panel(second).orElseThrow().undocked());
    }

    @Test void appliesConfigurationAndRestoresSelections() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        WorkspaceConfiguration trading = WorkspaceConfiguration.defaults().get(1);
        WorkspaceConfiguration restored = new WorkspaceConfiguration(trading.id(), trading.name(), trading.explorerMode(),
                false, 200, false, 300, true, 360, trading.panels(),
                Map.of("A", new WorkspaceConfiguration.SelectionReference("SAP", "SAP SE", "SAP.FRA")));
        assertTrue(bus.execute(new ApplyConfiguration(restored)).get().ok());
        WorkspaceState state = workspace.state();
        assertEquals("trading", state.workspaceId());
        assertFalse(state.explorerVisible());
        assertTrue(state.orderPanelVisible());
        assertEquals(List.of(PanelKind.CHART, PanelKind.QUOTE), state.panels().stream().map(PanelState::kind).toList());
        assertEquals(sapFra, state.selection("A").orElseThrow().listing());
        WorkspaceConfiguration captured = WorkspaceConfiguration.capture(state, 250, 320, 360);
        assertEquals("SAP.FRA", captured.selections().get("A").listingId());
        assertEquals(250, captured.explorerWidth());
    }

    @Test void explorerAndSidebarsAndOrderPreparation() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        assertFalse(bus.execute(new SetExplorerMode(ExplorerMode.SECTORS)).get().ok(), "no data source yet");
        assertTrue(bus.execute(new SetExplorerMode(ExplorerMode.SEARCH)).get().ok());
        assertTrue(bus.execute(new ShowExplorer(false)).get().ok());
        assertFalse(workspace.state().explorerVisible());
        CommandResult noSelection = bus.execute(new PrepareOrder("A", null, null, null, null, null, null)).get();
        assertFalse(noSelection.ok());
        bus.execute(SelectInstrument.of("A", sap, sapFra)).get();
        assertTrue(bus.execute(new PrepareOrder("A", null, null, null, null, null, null)).get().ok());
        assertTrue(workspace.state().orderPanelVisible(), "preparing an order shows the order panel");
        assertTrue(events.stream().anyMatch(OrderDraftPrepared.class::isInstance));
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(ConnectionState.CONNECTED, workspace.state().connection());
    }

    @Test void addsToWatchlistThroughSharedService() throws Exception {
        List<List<Watchlist>> saved = new ArrayList<>();
        WatchlistStore store = new WatchlistStore() {
            @Override public List<Watchlist> load() { return saved.isEmpty() ? List.of() : saved.get(saved.size() - 1); }
            @Override public void save(List<Watchlist> watchlists) { saved.add(List.copyOf(watchlists)); }
        };
        Watchlists watchlists = new Watchlists(store);
        workspace.observe(events::add);
        WorkspaceCommandBus bus = new WorkspaceCommandBus(workspace, overview(), null, watchlists, null, Runnable::run);
        assertTrue(bus.execute(new AddToWatchlist(null, "SAP SE", sapFra)).get().ok());
        assertEquals(1, watchlists.all().get(0).entries().size());
        assertFalse(bus.execute(new AddToWatchlist(null, "SAP SE", sapFra)).get().ok(), "duplicate rejected");
        assertTrue(bus.execute(new RemoveFromWatchlist(watchlists.all().get(0).id(), "SAP.FRA")).get().ok());
        assertTrue(watchlists.all().get(0).entries().isEmpty());
        assertEquals(2, events.stream().filter(WatchlistChanged.class::isInstance).count());
    }
}
