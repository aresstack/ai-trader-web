package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.news.story.StoryRegion;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceCommandBusTest {
    private final Instrument sap = new Instrument("SAP", "SAP SE", "", "", "", "716460", null, List.of("FRA", "ETR"));
    private final Instrument siemens = new Instrument("SIE", "Siemens", "", "", "", "723610", null, List.of("ETR"));
    private final Listing sapFra = new Listing(new ListingId("SAP.FRA"), "SAP", "FRA", "Frankfurt", "EUR", null);
    private final Listing sapEtr = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final Listing sieEtr = new Listing(new ListingId("SIE.ETR"), "SIE", "ETR", "Xetra", "EUR", null);
    private final List<WorkspaceEvent> events = new CopyOnWriteArrayList<>();
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return saved.get(); }
        @Override public void save(PerspectiveSet perspectives) { saved.set(perspectives); }
    };
    private Perspectives perspectives;

    @AfterEach void tearDown() {
        if (perspectives != null) perspectives.close();
    }

    private MarketOverview overview() {
        return new MarketOverview(query -> List.of(sap, siemens).stream()
                .filter(i -> i.id().equalsIgnoreCase(query) || i.wkn().equals(query)).toList(),
                instrument -> instrument == sap ? List.of(sapFra, sapEtr) : List.of(sieEtr),
                null, listing -> null, List::of);
    }

    private WorkspaceCommandBus bus(java.util.concurrent.Executor executor) {
        perspectives = new Perspectives(store);
        perspectives.load();
        perspectives.active().observe(events::add);
        ListingPreference xetra = (instrument, listings) -> listings.stream().filter(l -> l.exchangeId().equals("ETR")).findFirst();
        return new WorkspaceCommandBus(perspectives, overview(), xetra, null, null, executor);
    }

    @Test void selectionUpdatesGroupAndCarriesSourceWithoutEcho() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        bus.execute(new OpenPanel(PanelKind.CHART, "GELB", null, false)).get();
        bus.execute(new OpenPanel(PanelKind.QUOTE, null, null, false)).get();
        CommandResult result = bus.execute(SelectInstrument.of("A", sap).from("chart-1")).get();
        assertTrue(result.ok(), result.message());
        WorkspaceState state = result.state();
        assertEquals(sapEtr, state.selection("A").orElseThrow().listing(), "preferred venue chosen");
        assertTrue(state.selection("GELB").isEmpty(), "other group untouched");
        InstrumentSelected selected = events.stream().filter(InstrumentSelected.class::isInstance)
                .map(InstrumentSelected.class::cast).findFirst().orElseThrow();
        assertEquals("chart-1", selected.sourcePanelId(), "projection can skip the originating panel");
        assertTrue(state.panels().get(state.panels().size() - 1).followsFocus());
    }

    @Test void aChartKeepsAllOfItsSettingsAndTheWindowAroundItKeepsItsOwn() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get();
        bus.execute(new OpenPanel(PanelKind.QUOTE, "A", null, false)).get();
        String chart = bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).findFirst().orElseThrow().panelId();
        String quote = bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.QUOTE).findFirst().orElseThrow().panelId();
        bus.execute(new ConfigureChart(chart, null, null, null, null, null, null, true, true)).get();
        List<PanelSettings.ComparisonSpec> comparisons = List.of(new PanelSettings.ComparisonSpec("@index", "S&P 500"),
                new PanelSettings.ComparisonSpec("SIE", "Siemens", "#0F9AA8", true));
        ChartSettings wanted = ChartSettings.defaults().withComparisons(comparisons).withPatterns(List.of("DOJI")).withPatternLines(40);
        events.clear();
        assertTrue(bus.execute(new KeepChart(chart, wanted)).get().ok());
        ChartSettings kept = (ChartSettings) bus.workspace().state().panel(chart).orElseThrow().settings();
        assertEquals(wanted.withAnalysis(true).withContributions(true), kept, "Analyse und Indexbeiträge gehören dem Fenster");
        assertEquals(1, events.stream().filter(PanelConfigured.class::isInstance).count());
        bus.execute(new KeepChart(chart, wanted)).get();
        assertEquals(1, events.stream().filter(PanelConfigured.class::isInstance).count(), "dasselbe noch einmal ist keine Änderung");
        bus.execute(new ConfigureChart(chart, null, ChartRange.ONE_YEAR, null, null, null)).get();
        kept = (ChartSettings) bus.workspace().state().panel(chart).orElseThrow().settings();
        assertEquals(comparisons, kept.comparisons());
        assertEquals(List.of("DOJI"), kept.patterns());
        assertTrue(bus.workspace().state().panel(chart).orElseThrow().showsUnderlying(), "with a warrant chosen a chart begins with the share behind it");
        assertTrue(bus.execute(ConfigureChart.productPrices(chart, true)).get().ok());
        assertFalse(bus.workspace().state().panel(chart).orElseThrow().showsUnderlying());
        bus.execute(new KeepChart(chart, wanted.withPatternLines(20))).get();
        kept = (ChartSettings) bus.workspace().state().panel(chart).orElseThrow().settings();
        assertEquals(20, kept.patternLines());
        assertTrue(kept.productPrices(), "ob der Chart den Schein oder die Aktie zeigt, gehört dem Fenster");
        bus.execute(ConfigureChart.productPrices(chart, false)).get();
        assertTrue(bus.workspace().state().panel(chart).orElseThrow().showsUnderlying());
        assertFalse(bus.workspace().state().panel(quote).orElseThrow().showsUnderlying(), "Kurse gehören zum Schein");
        PanelSettings before = bus.workspace().state().panel(quote).orElseThrow().settings();
        bus.execute(new KeepChart(quote, wanted)).get();
        assertEquals(before, bus.workspace().state().panel(quote).orElseThrow().settings(), "nur ein Chart hat solche Einstellungen");
        assertFalse(bus.execute(new KeepChart("gibt-es-nicht", wanted)).get().ok());
    }

    @Test void aChartNeverHasMoreThanThreeComparisons() {
        List<PanelSettings.ComparisonSpec> four = List.of(new PanelSettings.ComparisonSpec("A", null), new PanelSettings.ComparisonSpec("B", null),
                new PanelSettings.ComparisonSpec("C", null), new PanelSettings.ComparisonSpec("D", null));
        assertEquals(four.subList(0, 3), ChartSettings.defaults().withComparisons(four).comparisons());
        assertEquals("", four.getFirst().label());
    }

    @Test void resolvesInstrumentAndListingByIdAndRejectsForeignListing() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        assertTrue(bus.execute(SelectInstrument.byId("A", "716460")).get().ok());
        assertEquals("SAP", bus.workspace().state().selection("A").orElseThrow().instrument().id());
        assertTrue(bus.execute(new SelectListing("A", null, "SAP.FRA", null)).get().ok());
        assertEquals(sapFra, bus.workspace().state().selection("A").orElseThrow().listing());
        assertFalse(bus.execute(new SelectListing("A", sieEtr, null, null)).get().ok());
        assertFalse(bus.execute(SelectInstrument.byId("A", "NOPE")).get().ok());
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
        perspectives = new Perspectives(store);
        perspectives.load();
        try {
            WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, slow, null, null, null, executor);
            var first = bus.execute(SelectInstrument.of("A", sap));
            assertTrue(slowLookupStarted.await(5, TimeUnit.SECONDS));
            assertTrue(bus.execute(SelectInstrument.of("A", siemens)).get(5, TimeUnit.SECONDS).ok());
            releaseSlowLookup.countDown();
            first.get(5, TimeUnit.SECONDS);
            assertEquals(siemens, bus.workspace().state().selection("A").orElseThrow().instrument(),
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
        bus.execute(new ConfigureChart(null, "A", null, AggregationPeriod.ONE_HOUR, null, false)).get();
        ChartSettings one = (ChartSettings) bus.workspace().state().panel(first).orElseThrow().settings();
        ChartSettings two = (ChartSettings) bus.workspace().state().panel(second).orElseThrow().settings();
        assertEquals(ChartRange.TODAY, one.range(), "a new chart shows today");
        assertEquals(ChartRange.ONE_YEAR, two.range());
        assertEquals(AggregationPeriod.ONE_HOUR, one.period());
        assertFalse(one.showVolume());
        List<PanelSettings.OverlaySpec> indicators = List.of(new PanelSettings.OverlaySpec("RSI", Map.of("period", "14.0")));
        bus.execute(new ConfigureChart(second, null, null, null, null, null, indicators)).get();
        assertEquals(indicators, ((ChartSettings) bus.workspace().state().panel(second).orElseThrow().settings()).overlays());
        bus.execute(new ConfigureChart(second, null, ChartRange.THREE_MONTHS, null, null, null)).get();
        bus.execute(new ConfigureChart(second, null, null, null, null, null, null, true)).get();
        assertTrue(((ChartSettings) bus.workspace().state().panel(second).orElseThrow().settings()).analysis(),
                "the window switched to the analysis mode");
        assertEquals(ChartRange.THREE_MONTHS, ((ChartSettings) bus.workspace().state().panel(second).orElseThrow().settings()).range(),
                "the chart's own settings survive the switch");
        assertEquals(indicators, ((ChartSettings) bus.workspace().state().panel(second).orElseThrow().settings()).overlays(),
                "other changes keep the indicator list");
        int before = bus.workspace().state().panels().size();
        bus.execute(new ClosePanel(first)).get();
        assertEquals(before - 1, bus.workspace().state().panels().size());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelClosed closed && closed.panelId().equals(first)));
        bus.execute(new UndockPanel(second, true)).get();
        assertTrue(bus.workspace().state().panel(second).orElseThrow().undocked());
    }

    @Test void newsPanelsKeepIndependentFilters() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String first = bus.execute(new OpenPanel(PanelKind.NEWS, "A", null, false)).get().reference();
        String second = bus.execute(new OpenPanel(PanelKind.NEWS, "GELB", null, false)).get().reference();
        assertNotEquals(first, second);
        var filtered = new PanelSettings.NewsSettings(StoryFilter.Scope.IMPORTANT, com.aresstack.aitrader.domain.NewsPeriod.TODAY,
                java.util.Set.of("dpa"), java.util.Set.of("Zinsen"), java.util.Set.of(StoryRegion.USA));
        bus.execute(new ConfigureNews(first, filtered)).get();
        assertEquals(filtered, bus.workspace().state().panel(first).orElseThrow().settings());
        assertEquals(new PanelSettings.NewsSettings(StoryFilter.Scope.THIS), bus.workspace().state().panel(second).orElseThrow().settings());
    }

    @Test void newsToShowBringTheirWindowAlongAndSetItsFilter() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        for (PanelState open : List.copyOf(bus.workspace().state().panels())) bus.execute(new ClosePanel(open.panelId())).get();
        CommandResult shown = bus.execute(new ShowNews(PanelSettings.NewsSettings.following("abo/abo-1/1767"))).get();
        assertEquals(PanelSettings.NewsSettings.following("abo/abo-1/1767"), shown.state().panel(shown.reference()).orElseThrow().settings());
        assertEquals("abo/abo-1/1767", ((PanelSettings.NewsSettings) shown.state().panel(shown.reference()).orElseThrow().settings()).followed());
        // The window that is there already is used, and hears the change.
        events.clear();
        CommandResult all = bus.execute(new ShowNews(PanelSettings.NewsSettings.following(""))).get();
        assertEquals(shown.reference(), all.reference());
        assertEquals(1, all.state().panels().size());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelConfigured told && told.panel().panelId().equals(shown.reference())));
        assertEquals("", new PanelSettings.NewsSettings(StoryFilter.Scope.ALL, "abo/abo-1/1767", null, null, null, null).followed(), "belongs to the subscriptions only");
    }

    @Test void anArticleBringsTheWindowItIsReadInAlong() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        for (PanelState open : List.copyOf(bus.workspace().state().panels())) bus.execute(new ClosePanel(open.panelId())).get();
        events.clear();
        CommandResult opened = bus.execute(new OpenNewsArticle("demo-1")).get();
        assertEquals(List.of(PanelKind.NEWS), opened.state().panels().stream().map(PanelState::kind).toList());
        assertInstanceOf(NewsArticleOpened.class, events.getLast(), "told after the window is there, so the window hears it");
        // Put away at the side, it comes back instead of being opened a second time.
        bus.execute(new ShowTool(opened.reference(), false)).get();
        assertFalse(bus.workspace().state().tools().isOpen(opened.reference()));
        CommandResult again = bus.execute(new OpenNewsArticle("demo-2")).get();
        assertEquals(opened.reference(), again.reference());
        assertTrue(again.state().tools().isOpen(opened.reference()));
        assertEquals(1, again.state().panels().size());
    }

    @Test void panelWindowsMoveMaximizeAndFocusThroughCommands() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        // A kind the market overview does not place itself (its chart and quote start at fixed places).
        String chart = bus.execute(OpenPanel.of(PanelKind.TIMEFRAMES)).get().reference();
        assertTrue(bus.workspace().state().panel(chart).orElseThrow().boundsIfPlaced().isEmpty(), "cascade until placed");
        assertTrue(bus.execute(new MovePanel(chart, new PanelBounds(40, 30, 640, 420))).get().ok());
        PanelState moved = bus.workspace().state().panel(chart).orElseThrow();
        assertEquals(new PanelBounds(40, 30, 640, 420), moved.bounds());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelMoved m && m.panel().panelId().equals(chart)));
        assertTrue(bus.execute(new MaximizePanel(chart, true)).get().ok());
        assertTrue(bus.workspace().state().panel(chart).orElseThrow().maximized());
        assertEquals(new PanelBounds(40, 30, 640, 420), bus.workspace().state().panel(chart).orElseThrow().bounds(),
                "restore bounds survive maximizing");
        assertTrue(bus.execute(new FocusPanel(chart)).get().ok());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelFocused f && f.panelId().equals(chart)));
        assertFalse(bus.execute(new FocusPanel("missing")).get().ok());
        assertFalse(bus.execute(new MovePanel("missing", new PanelBounds(0, 0, 10, 10))).get().ok());
        WorkspaceConfiguration captured = WorkspaceConfiguration.capture(bus.workspace().state());
        assertTrue(captured.panels().stream().anyMatch(panel -> panel.maximized()
                && new PanelBounds(40, 30, 640, 420).equals(panel.bounds())), "geometry is part of the perspective");
    }

    @Test void windowsLieOverEachOtherAsTheyWereLeft() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        for (PanelState panel : bus.workspace().state().panels()) bus.execute(new ClosePanel(panel.panelId())).get();
        String depth = bus.execute(new OpenPanel(PanelKind.DEPTH, null, null, true)).get().reference();
        String quote = bus.execute(new OpenPanel(PanelKind.QUOTE, null, null, true)).get().reference();
        String news = bus.execute(new OpenPanel(PanelKind.NEWS, null, null, true)).get().reference();
        assertEquals(List.of(depth, quote, news), ids(bus.workspace().state().fromBackToFront()), "das zuletzt geöffnete liegt vorn");
        bus.execute(new FocusPanel(quote)).get();
        assertEquals(List.of(depth, news, quote), ids(bus.workspace().state().fromBackToFront()));
        bus.execute(new MaximizePanel(depth, true)).get();
        assertEquals(List.of(news, quote, depth), ids(bus.workspace().state().fromBackToFront()));
        assertEquals(List.of(depth, quote, news), ids(bus.workspace().state().panels()), "die Leiste unten behält ihre Reihenfolge");

        // The next start: other ids, the same order.
        perspectives.saveNow();
        WorkspaceState again = bus(Runnable::run).workspace().state();
        assertEquals(List.of(PanelKind.NEWS, PanelKind.QUOTE, PanelKind.DEPTH), again.fromBackToFront().stream().map(PanelState::kind).toList());
        assertEquals(PanelKind.DEPTH, again.frontWindow().orElseThrow().kind());

        // A file from before the order was stored: only the maximized window is known to be in front.
        WorkspaceConfiguration left = saved.get().perspectives().getFirst();
        saved.set(new PerspectiveSet(List.of(new WorkspaceConfiguration(left.id(), left.name(), left.tools(), left.panels().stream()
                .map(panel -> new WorkspaceConfiguration.PanelConfiguration(panel.kind(), panel.group(), panel.settings(), panel.row(), panel.column(),
                        panel.bounds(), panel.maximized(), panel.placement(), panel.open(), panel.minimized(), panel.selection())).toList(),
                left.selections())), left.id(), PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::id).toList()));
        assertEquals(PanelKind.DEPTH, bus(Runnable::run).workspace().state().fromBackToFront().getLast().kind());
    }

    private static List<String> ids(List<PanelState> panels) {
        return panels.stream().map(PanelState::panelId).toList();
    }

    @Test void aMaximizedWindowMakesRoomForOneThatOpens() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        bus.execute(new PlaceWindows(bus.workspace().state().perspectiveId(), 1400, 900, 0, true)).get();
        String chart = bus.execute(new OpenPanel(PanelKind.CHART, null, null, true)).get().reference();
        String quote = bus.execute(new OpenPanel(PanelKind.QUOTE, null, null, true)).get().reference();
        bus.execute(new MaximizePanel(chart, true)).get();
        String news = bus.execute(new OpenPanel(PanelKind.NEWS, null, null, true)).get().reference();
        WorkspaceState state = bus.workspace().state();
        assertFalse(state.panel(chart).orElseThrow().maximized(), "es läge sonst unter dem neuen");
        List<PanelBounds> places = java.util.stream.Stream.of(chart, quote, news)
                .map(id -> bus.workspace().state().panel(id).orElseThrow().bounds().in(1400, 900)).toList();
        for (int i = 0; i < places.size(); i++) for (int j = i + 1; j < places.size(); j++) {
            assertFalse(places.get(i).overlaps(places.get(j)), places.toString());
        }

        // Taken away and brought back with Ctrl+Z is the same for the one that is large by now.
        bus.execute(new ClosePanel(news)).get();
        bus.execute(new MaximizePanel(chart, true)).get();
        assertTrue(perspectives.history().undo().isPresent());
        assertTrue(bus.workspace().state().panel(news).isPresent());
        assertFalse(bus.workspace().state().panel(chart).orElseThrow().maximized());

        // Only looking at another one leaves it as it is.
        bus.execute(new MaximizePanel(chart, true)).get();
        bus.execute(new FocusPanel(quote)).get();
        assertTrue(bus.workspace().state().panel(chart).orElseThrow().maximized());
    }

    @Test void centralWindowsMinimizeRestoreAndKeepTheirFrame() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String first = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        String second = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        bus.execute(new MovePanel(first, new PanelBounds(10, 20, 500, 300))).get();
        bus.execute(new MaximizePanel(second, true)).get();

        assertTrue(bus.execute(new MinimizePanel(first, true)).get().ok());
        assertTrue(bus.execute(new MinimizePanel(second, true)).get().ok());
        assertTrue(bus.workspace().state().panel(first).orElseThrow().minimized());
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelMinimized m
                && m.panel().panelId().equals(first) && m.panel().minimized()));
        assertEquals(new PanelBounds(10, 20, 500, 300), bus.workspace().state().panel(first).orElseThrow().bounds(),
                "minimizing keeps the frame for the restore");

        assertTrue(bus.execute(new MinimizePanel(first, false)).get().ok());
        PanelState restored = bus.workspace().state().panel(first).orElseThrow();
        assertFalse(restored.minimized());
        assertEquals(new PanelBounds(10, 20, 500, 300), restored.bounds());
        assertTrue(bus.workspace().state().panel(second).orElseThrow().minimized(), "windows minimize independently");
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelFocused f && f.panelId().equals(first)),
                "a restored window comes to the front");

        events.clear();
        assertTrue(bus.execute(new FocusPanel(second)).get().ok());
        PanelState focused = bus.workspace().state().panel(second).orElseThrow();
        assertFalse(focused.minimized(), "focusing a parked window restores it");
        assertTrue(focused.maximized(), "the maximized state survives minimizing");
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelMinimized m && !m.panel().minimized()));
    }

    @Test void minimizedWindowsMoveIntoSlotsAndBackWithoutNewInstances() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String chart = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        int panels = bus.workspace().state().panels().size();
        bus.execute(new MinimizePanel(chart, true)).get();

        assertTrue(bus.execute(new MoveTool(chart, "RIGHT_BOTTOM", Integer.MAX_VALUE)).get().ok());
        WorkspaceState docked = bus.workspace().state();
        assertEquals("RIGHT_BOTTOM", docked.placement(chart));
        assertTrue(docked.tools().isOpen(chart), "a docked panel is shown in its slot");
        assertFalse(docked.panel(chart).orElseThrow().minimized(), "a slot panel is never minimized");
        assertEquals(panels, docked.panels().size(), "the same panel moves, nothing is recreated");

        assertFalse(bus.execute(new MinimizePanel(chart, true)).get().ok(), "slot panels are hidden, not minimized");

        bus.execute(new MoveTool(chart, ToolArrangement.CENTER, 0)).get();
        bus.execute(new MinimizePanel(chart, true)).get();
        assertTrue(bus.execute(new MoveTool(chart, ToolArrangement.CENTER, 0)).get().ok());
        assertFalse(bus.workspace().state().panel(chart).orElseThrow().minimized(), "dropping on the centre restores");
        assertTrue(bus.workspace().state().inCenter(chart));

        bus.execute(new MinimizePanel(chart, true)).get();
        assertTrue(bus.execute(new ShowTool(chart, true)).get().ok());
        assertFalse(bus.workspace().state().panel(chart).orElseThrow().minimized(), "showing the panel restores it");
        bus.execute(new MinimizePanel(chart, true)).get();
        String group = bus.workspace().state().panel(chart).orElseThrow().group();
        bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART
                && !panel.panelId().equals(chart)).toList().forEach(panel -> {
            try { bus.execute(new ClosePanel(panel.panelId())).get(); } catch (Exception e) { throw new AssertionError(e); }
        });
        String reopened = bus.execute(new OpenPanel(PanelKind.CHART, group, null, true)).get().reference();
        assertEquals(chart, reopened, "opening the kind again finds the parked window");
        assertFalse(bus.workspace().state().panel(chart).orElseThrow().minimized());
        assertFalse(bus.execute(new MinimizePanel("missing", true)).get().ok());
    }

    @Test void minimizedStateIsPartOfThePerspective() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        bus.execute(SelectInstrument.of("A", sap, sapFra)).get();
        String chart = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        bus.execute(new MovePanel(chart, new PanelBounds(5, 6, 400, 300))).get();
        bus.execute(new MinimizePanel(chart, true)).get();
        WorkspaceConfiguration captured = WorkspaceConfiguration.capture(bus.workspace().state());
        assertTrue(captured.panels().stream().anyMatch(panel -> panel.minimized()
                && new PanelBounds(5, 6, 400, 300).equals(panel.bounds())));
        perspectives.saveNow();
        perspectives.close();
        perspectives = new Perspectives(store);
        perspectives.load();
        assertTrue(perspectives.active().state().panels().stream().anyMatch(panel -> panel.minimized()
                && new PanelBounds(5, 6, 400, 300).equals(panel.bounds())), "restart restores the parked window");
        assertTrue(perspectives.active().state().panels().stream().filter(PanelState::minimized)
                .allMatch(panel -> perspectives.active().state().inCenter(panel.panelId())));
    }

    @Test void watchlistLayoutIsStoredPerPanel() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String first = bus.execute(new OpenPanel(PanelKind.WATCHLIST, null, null, false)).get().reference();
        String second = bus.execute(new OpenPanel(PanelKind.WATCHLIST, null, null, false)).get().reference();
        assertNotEquals(first, second, "several watchlist views");
        assertInstanceOf(PanelSettings.WatchlistSettings.class, bus.workspace().state().panel(first).orElseThrow().settings());
        PanelSettings.WatchlistSettings layout = PanelSettings.WatchlistSettings.defaults().withWatchlist("strategie")
                .withColumnVisible(com.aresstack.aitrader.application.watchlist.QuoteColumn.BID, true)
                .withSort("last", false).withGroupCollapsed("DAX", true);
        assertTrue(bus.execute(new ConfigureWatchlist(first, layout)).get().ok());
        assertEquals(layout, bus.workspace().state().panel(first).orElseThrow().settings());
        assertEquals(PanelSettings.WatchlistSettings.defaults(), bus.workspace().state().panel(second).orElseThrow().settings(),
                "the other view keeps its own layout");
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelConfigured c && c.panel().panelId().equals(first)));
        String chart = bus.execute(OpenPanel.of(PanelKind.CHART)).get().reference();
        bus.execute(new ConfigureWatchlist(chart, layout)).get();
        assertInstanceOf(ChartSettings.class, bus.workspace().state().panel(chart).orElseThrow().settings(),
                "only watchlist panels take a watchlist layout");
        assertTrue(WorkspaceConfiguration.capture(bus.workspace().state()).panels().stream()
                .anyMatch(panel -> layout.equals(panel.settings())), "layout is part of the perspective");
    }

    @Test void instanceStrategyIsConfiguredPerKind() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        WorkspaceState state = bus.workspace().state();
        String news = state.panelOfKind(PanelKind.NEWS).orElseThrow().panelId();
        String order = state.panelOfKind(PanelKind.ORDER).orElseThrow().panelId();
        assertEquals(news, bus.execute(OpenPanel.of(PanelKind.NEWS)).get().reference(), "plain open focuses");
        String general = bus.execute(new OpenPanel(PanelKind.NEWS, null, null, false)).get().reference();
        assertNotEquals(news, general, "an additional news view is allowed");
        assertTrue(bus.workspace().state().inCenter(general), "additional instances float in the centre");
        assertEquals(2, bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.NEWS).count());
        assertEquals(order, bus.execute(new OpenPanel(PanelKind.ORDER, "B", null, false)).get().reference(),
                "the order ticket exists once, whatever the caller asks");
        assertFalse(PanelKind.PORTFOLIO.multiInstance());
        assertTrue(PanelKind.WATCHLIST.multiInstance());
    }

    @Test void toolWindowsMoveAndToggleThroughCommands() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        assertTrue(bus.execute(new ActivatePerspective("analysis")).get().ok());
        perspectives.active().observe(events::add);
        WorkspaceState state = bus.workspace().state();
        assertTrue(state.isToolOpen(PanelKind.WATCHLIST), "the template opens the watchlist");
        assertTrue(bus.execute(new ShowTool(PerspectiveTemplates.SEARCH, true)).get().ok());
        state = bus.workspace().state();
        assertTrue(state.isToolOpen(PanelKind.SEARCH));
        assertFalse(state.isToolOpen(PanelKind.WATCHLIST), "one open tool per slot");
        String search = state.panelOfKind(PanelKind.SEARCH).orElseThrow().panelId();
        String news = state.panelOfKind(PanelKind.NEWS).orElseThrow().panelId();
        String company = state.panelOfKind(PanelKind.COMPANY).orElseThrow().panelId();
        assertTrue(bus.execute(new MoveTool(PerspectiveTemplates.SEARCH, "RIGHT_BOTTOM", 0)).get().ok());
        ToolArrangement tools;
        tools = bus.workspace().state().tools();
        assertEquals(List.of(search, news, company), tools.order().get("RIGHT_BOTTOM"));
        assertEquals(search, tools.open().get("RIGHT_BOTTOM"), "open tool stays open after a move");
        assertTrue(bus.execute(new ResizeTools("LEFT", 333.0, 0.4)).get().ok());
        assertEquals(333.0, bus.workspace().state().tools().width("LEFT", 0));
        assertFalse(bus.execute(new MoveTool("ghost", "LEFT_TOP", 0)).get().ok());

        // Same instance, different place: news floats in the centre, then docks again.
        assertTrue(bus.execute(new MoveTool(news, ToolArrangement.CENTER, 0)).get().ok());
        state = bus.workspace().state();
        assertTrue(state.inCenter(news));
        assertEquals(news, state.panelOfKind(PanelKind.NEWS).orElseThrow().panelId(), "no new instance");
        assertEquals(news, bus.execute(OpenPanel.of(PanelKind.NEWS)).get().reference(), "open focuses the window");
        assertTrue(events.stream().anyMatch(event -> event instanceof PanelFocused f && f.panelId().equals(news)));
        assertTrue(bus.execute(new MoveTool(PerspectiveTemplates.NEWS, "LEFT_BOTTOM", 0)).get().ok());
        state = bus.workspace().state();
        assertEquals("LEFT_BOTTOM", state.placement(news));
        assertTrue(state.isToolOpen(PanelKind.NEWS), "docking shows the panel in its new slot");
        assertEquals(news, bus.execute(OpenPanel.of(PanelKind.NEWS)).get().reference(), "open shows the slot panel");
        bus.execute(new ClosePanel(news)).get();
        assertTrue(bus.workspace().state().panelOfKind(PanelKind.NEWS).isEmpty());
        assertTrue(bus.execute(new ShowTool(PerspectiveTemplates.NEWS, true)).get().ok(), "show reopens a closed kind");
        assertEquals("RIGHT_BOTTOM", bus.workspace().state().placement(
                bus.workspace().state().panelOfKind(PanelKind.NEWS).orElseThrow().panelId()));
        WorkspaceConfiguration captured = WorkspaceConfiguration.capture(bus.workspace().state());
        assertTrue(captured.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.SEARCH
                && "RIGHT_BOTTOM".equals(panel.placement())), "placement is part of the perspective");
        assertTrue(captured.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.NEWS && panel.open()),
                "the reopened news panel is the visible one in its slot");
        assertTrue(events.stream().anyMatch(ToolsChanged.class::isInstance));
    }

    @Test void perspectivesAreCreatedActivatedRenamedAndClosedThroughCommands() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        List<PerspectiveEvent> perspectiveEvents = new ArrayList<>();
        perspectives.observe(perspectiveEvents::add);
        String initial = perspectives.activeId();
        CommandResult created = bus.execute(new CreatePerspective("Scalping", "trading")).get();
        assertTrue(created.ok(), created.message());
        String id = created.reference();
        assertEquals(id, perspectives.activeId(), "new perspective becomes active");
        assertEquals("Scalping", bus.workspace().state().name());
        WorkspaceState trading = bus.workspace().state();
        assertEquals(List.of(PanelKind.EXCHANGES, PanelKind.DEPTH), trading.panels().stream().filter(panel -> trading.inCenter(panel.panelId()))
                .map(PanelState::kind).toList(), "the template's chart has no instrument yet and is not opened");
        assertTrue(trading.isToolOpen(PanelKind.ORDER), "and the order ticket at the side");
        assertTrue(bus.execute(new RenamePerspective(id, "Daytrading")).get().ok());
        assertEquals("Daytrading", bus.workspace().state().name());
        assertTrue(bus.execute(new ActivatePerspective(initial)).get().ok());
        assertEquals(initial, perspectives.activeId());
        List<String> order = new ArrayList<>(perspectives.ids());
        java.util.Collections.reverse(order);
        assertTrue(bus.execute(new ReorderPerspectives(order)).get().ok());
        assertEquals(order, perspectives.ids());
        CommandResult duplicated = bus.execute(new DuplicatePerspective(id)).get();
        assertTrue(duplicated.ok());
        assertTrue(bus.execute(new ClosePerspective(duplicated.reference())).get().ok());
        assertFalse(perspectives.ids().contains(duplicated.reference()));
        assertTrue(perspectiveEvents.stream().anyMatch(PerspectiveEvent.Opened.class::isInstance));
        assertTrue(perspectiveEvents.stream().anyMatch(PerspectiveEvent.Closed.class::isInstance));
        perspectives.saveNow();
        assertEquals(perspectives.ids(), saved.get().perspectives().stream().map(WorkspaceConfiguration::id).toList());
        assertEquals(perspectives.activeId(), saved.get().activeId());
    }

    @Test void restoresStoredSelectionsAndKeepsLastPerspective() throws Exception {
        WorkspaceConfiguration stored = PerspectiveTemplates.byId("analysis").orElseThrow();
        stored = new WorkspaceConfiguration(stored.id(), stored.name(), stored.tools(), stored.panels(),
                Map.of("A", new WorkspaceConfiguration.SelectionReference("SAP", "SAP SE", "SAP.FRA")));
        saved.set(new PerspectiveSet(List.of(PerspectiveTemplates.byId("market").orElseThrow(), stored), "analysis",
                PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::id).toList()));
        WorkspaceCommandBus bus = bus(Runnable::run);
        assertEquals("analysis", perspectives.activeId(), "last active perspective restored");
        bus.restoreAllSelections();
        assertTrue(bus.workspace().state().selection("A").isEmpty(), "nothing can be looked up before the login");
        assertEquals("SAP", perspectives.pendingSelection("analysis", "A").orElseThrow().instrumentId(), "the reference waits");
        assertEquals(1, bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count(),
                "a chart waiting for its instrument is open");
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(sapFra, bus.workspace().state().selection("A").orElseThrow().listing());
        assertTrue(perspectives.pendingSelection("analysis", "A").isEmpty());
        assertTrue(perspectives.workspace("market").orElseThrow().state().selection("A").isEmpty());
        assertEquals(ConnectionState.CONNECTED, perspectives.workspace("market").orElseThrow().state().connection());
    }

    /** E.ON as the broker describes it: the id is the ISIN, but the details carry no ISIN field. */
    private final Instrument eonDetails = new Instrument("DE000ENAG999", "E.ON SE Namens-Aktien o.N.", "", "",
            "", "ENAG99", null, List.of("ETR", "FRA"), "EOAN", "Aktie");
    private final Listing eonFra = new Listing(new ListingId("DE000ENAG999.FRA"), "DE000ENAG999", "FRA", "Frankfurt", "EUR", null);

    private MarketOverview overviewWithDetails() {
        return new MarketOverview(new com.aresstack.aitrader.application.port.InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return List.of(); }
            @Override public java.util.Optional<Instrument> resolve(String instrumentId) {
                return eonDetails.id().equals(instrumentId) ? java.util.Optional.of(eonDetails) : java.util.Optional.empty();
            }
        }, instrument -> List.of(eonFra), null, listing -> null, List::of);
    }

    @Test void watchlistEntryWithoutIsinIsCompletedForEveryPanelAndStored() throws Exception {
        List<List<Watchlist>> savedLists = new ArrayList<>();
        WatchlistStore watchlistStore = new WatchlistStore() {
            @Override public List<Watchlist> load() {
                return savedLists.isEmpty() ? List.of(new Watchlist("w1", "Alt", List.of(
                        new com.aresstack.aitrader.domain.WatchlistEntry("E.ON SE Namens-Aktien o.N.", eonFra))))
                        : savedLists.get(savedLists.size() - 1);
            }
            @Override public void save(List<Watchlist> watchlists) { savedLists.add(List.copyOf(watchlists)); }
        };
        Watchlists watchlists = new Watchlists(watchlistStore);
        perspectives = new Perspectives(store);
        perspectives.load();
        perspectives.active().observe(events::add);
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overviewWithDetails(), null, watchlists, null, Runnable::run);
        // As the watchlist explorer builds it from an older entry: no ISIN, no WKN, one venue.
        Instrument fromEntry = new Instrument("DE000ENAG999", "E.ON SE Namens-Aktien o.N.", "Frankfurt", "EUR",
                "", "", null, List.of("FRA"));
        assertTrue(bus.execute(SelectInstrument.of("A", fromEntry, eonFra)).get().ok());
        Instrument selected = bus.workspace().state().selection("A").orElseThrow().instrument();
        assertEquals("DE000ENAG999", selected.isin(), "company and analyst panels get an ISIN");
        assertEquals("ENAG99", selected.wkn());
        assertEquals("Aktie", selected.type());
        assertEquals(List.of("FRA", "ETR"), selected.exchangeIds());
        InstrumentSelected event = events.stream().filter(InstrumentSelected.class::isInstance)
                .map(InstrumentSelected.class::cast).reduce((first, second) -> second).orElseThrow();
        assertEquals("DE000ENAG999", event.selection().instrument().isin(), "panels hear the completed instrument");
        var entry = watchlists.all().get(0).entries().get(0);
        assertEquals("DE000ENAG999", entry.isin(), "the older entry learns its ISIN");
        assertEquals("ENAG99", entry.wkn());
        assertFalse(savedLists.isEmpty(), "and it is stored");
    }

    @Test void selectionByBrokerIdUsesInstrumentDetailsForDepotAndRestoredPerspectives() throws Exception {
        perspectives = new Perspectives(store);
        perspectives.load();
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overviewWithDetails(), null, null, null, Runnable::run);
        assertTrue(bus.execute(SelectInstrument.byId("A", "DE000ENAG999")).get().ok(), "search finds nothing, details do");
        Selection selection = bus.workspace().state().selection("A").orElseThrow();
        assertEquals("DE000ENAG999", selection.instrument().isin());
        assertEquals("E.ON SE Namens-Aktien o.N.", selection.instrument().name());
        assertEquals(eonFra, selection.listing());
    }

    @Test void prepareOrderOpensOrderToolAndAddsToWatchlist() throws Exception {
        List<List<Watchlist>> savedLists = new ArrayList<>();
        WatchlistStore watchlistStore = new WatchlistStore() {
            @Override public List<Watchlist> load() { return savedLists.isEmpty() ? List.of() : savedLists.get(savedLists.size() - 1); }
            @Override public void save(List<Watchlist> watchlists) { savedLists.add(List.copyOf(watchlists)); }
        };
        Watchlists watchlists = new Watchlists(watchlistStore);
        perspectives = new Perspectives(store);
        perspectives.load();
        perspectives.active().observe(events::add);
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overview(), null, watchlists, null, Runnable::run);
        assertFalse(bus.execute(new PrepareOrder("A", null, null, null, null, null, null)).get().ok());
        bus.execute(SelectInstrument.of("A", sap, sapFra)).get();
        assertTrue(bus.execute(new PrepareOrder("A", null, null, null, null, null, null)).get().ok());
        assertTrue(bus.workspace().state().isToolOpen(PanelKind.ORDER), "preparing an order shows the order tool");
        assertTrue(events.stream().anyMatch(OrderDraftPrepared.class::isInstance));
        assertTrue(bus.execute(new AddToWatchlist(null, "SAP SE", sapFra)).get().ok());
        assertFalse(bus.execute(new AddToWatchlist(null, "SAP SE", sapFra)).get().ok(), "duplicate rejected");
        assertTrue(bus.execute(new RemoveFromWatchlist(watchlists.all().get(0).id(), "SAP.FRA")).get().ok());
        assertTrue(watchlists.all().get(0).entries().isEmpty());
    }

    private static com.aresstack.aitrader.application.chart.template.ChartTemplates templates() {
        var stored = new AtomicReference<>(com.aresstack.aitrader.application.chart.template.ChartTemplateSet.empty());
        return new com.aresstack.aitrader.application.chart.template.ChartTemplates(new com.aresstack.aitrader.application.port.ChartTemplateStore() {
            @Override public com.aresstack.aitrader.application.chart.template.ChartTemplateSet load() { return stored.get(); }
            @Override public void save(com.aresstack.aitrader.application.chart.template.ChartTemplateSet set) { stored.set(set); }
        });
    }

    private static ChartSettings chart(WorkspaceCommandBus bus, String panel) {
        return (ChartSettings) bus.workspace().state().panel(panel).orElseThrow().settings();
    }

    @Test void newChartsStartWithTheTemplateOfTheirKind() throws Exception {
        var templates = templates();
        perspectives = new Perspectives(store);
        perspectives.load(StartInstrument.DAX);
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overviewWithDetails(), null, null, null, Runnable::run).withChartTemplates(templates);
        String plain = bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference();
        assertEquals(ChartSettings.defaults(), chart(bus, plain), "nothing chosen: as every new chart");

        var all = Set.of(com.aresstack.aitrader.application.chart.template.ChartTemplate.Part.values());
        List<PanelSettings.OverlaySpec> trend = List.of(new PanelSettings.OverlaySpec("SMA", Map.of("period", "50.0")),
                new PanelSettings.OverlaySpec("RSI", Map.of("period", "14.0")));
        ChartSettings weeks = ChartSettings.defaults().withRange(ChartRange.SIX_MONTHS).withOverlays(trend);
        ChartSettings line = ChartSettings.defaults().withStyle(ChartStyle.LINE);
        templates.setStart(com.aresstack.aitrader.application.chart.template.ChartedKind.SHARE, templates.create("Wochen", all, weeks).id());
        templates.setStart(com.aresstack.aitrader.application.chart.template.ChartedKind.INDEX, templates.create("Linie", all, line).id());

        assertEquals(weeks, chart(bus, bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference()), "most charts show shares");
        Instrument index = new Instrument("DEMOIDX", "Demo Index", "", "", "", "", null, List.of("FRA"), "", "Index");
        Listing indexFra = new Listing(new ListingId("DEMOIDX.FRA"), "DEMOIDX", "FRA", "Frankfurt", "EUR", null);
        assertEquals(line, chart(bus, bus.execute(new OpenInstrumentPanel(PanelKind.CHART, index, indexFra, null)).get().reference()));
        // As an older entry of the watchlist: what kind of security it is, the broker knows.
        Instrument entry = new Instrument(eonDetails.id(), eonDetails.name(), "Frankfurt", "EUR", "", "", null, List.of("FRA"));
        assertEquals("", entry.type());
        assertEquals(weeks, chart(bus, bus.execute(new OpenInstrumentPanel(PanelKind.CHART, entry, eonFra, null)).get().reference()));

        // A new perspective brings its own periods, the rest comes from the template.
        for (WorkspaceConfiguration built : PerspectiveTemplates.all()) {
            bus.execute(new CreatePerspective("Neu", built.id())).get();
            assertEquals(built.panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                            .map(panel -> ((ChartSettings) panel.settings()).withOverlays(trend)).toList(),
                    bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).map(PanelState::settings).toList(), built.name());
        }
        assertTrue(PerspectiveTemplates.all().stream().flatMap(built -> built.panels().stream()).anyMatch(panel -> panel.kind() == PanelKind.CHART));

        ChartSettings explicit = ChartSettings.defaults().withRange(ChartRange.ONE_YEAR);
        String restored = bus.execute(new OpenPanel(PanelKind.CHART, "A", explicit, false)).get().reference();
        assertEquals(explicit, chart(bus, restored), "explicit chart configuration stays as it is");
    }

    @Test void templatesThatCannotBeReadKeepNoChartFromOpening() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run).withChartTemplates(new com.aresstack.aitrader.application.chart.template.ChartTemplates(
                new com.aresstack.aitrader.application.port.ChartTemplateStore() {
                    @Override public com.aresstack.aitrader.application.chart.template.ChartTemplateSet load() { throw new IllegalStateException("neuere Version"); }
                    @Override public void save(com.aresstack.aitrader.application.chart.template.ChartTemplateSet set) { }
                }));
        assertEquals(ChartSettings.defaults(), chart(bus, bus.execute(new OpenPanel(PanelKind.CHART, "A", null, false)).get().reference()));
    }

    @Test void aChartGetsAWholeNewLookAtOnce() throws Exception {
        WorkspaceCommandBus bus = bus(Runnable::run);
        String chart = bus.execute(new OpenPanel(PanelKind.CHART, "A", ChartSettings.defaults().withAnalysis(true).withProductPrices(true), false)).get().reference();
        ChartSettings look = ChartSettings.defaults().withRange(ChartRange.ONE_YEAR).withStyle(ChartStyle.LINE).withContributions(true).withPatternsHidden(true);
        bus.execute(new DressChart(chart, look)).get();
        assertEquals(look.withAnalysis(true).withProductPrices(true), chart(bus, chart), "the view of the window and whose prices it shows stay");
        assertFalse(bus.execute(new DressChart("gibt-es-nicht", look)).get().ok());
    }
}
