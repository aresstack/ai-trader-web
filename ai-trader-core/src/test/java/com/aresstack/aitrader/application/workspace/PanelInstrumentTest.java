package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every instrument-bound panel has its own instrument; a drop or a panel's own search changes
 * that panel only, or the group it is explicitly linked to; linking is never presupposed.
 */
class PanelInstrumentTest {
    private final Instrument sap = new Instrument("SAP", "SAP SE", "", "", "", "716460", null, List.of("FRA", "ETR", "TGT"));
    private final Instrument eon = new Instrument("EOAN", "E.ON SE", "", "", "", "ENAG99", null, List.of("ETR", "FRA"));
    private final Listing sapFra = new Listing(new ListingId("SAP.FRA"), "SAP", "FRA", "Frankfurt", "EUR", null);
    private final Listing sapEtr = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final Listing sapTgt = new Listing(new ListingId("SAP.TGT"), "SAP", "TGT", "Tradegate", "EUR", null);
    private final Listing eonEtr = new Listing(new ListingId("EOAN.ETR"), "EOAN", "ETR", "Xetra", "EUR", null);
    private final Listing eonFra = new Listing(new ListingId("EOAN.FRA"), "EOAN", "FRA", "Frankfurt", "EUR", null);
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
        // "DE0007164600" stands for an ISIN the broker answers without echoing it, like TBMX does.
        return new MarketOverview(query -> List.of(sap, eon).stream()
                .filter(i -> i.id().equalsIgnoreCase(query) || i.wkn().equals(query)
                        || (query.equals("DE0007164600") && i == sap)).toList(),
                instrument -> instrument.id().equals("SAP") ? List.of(sapFra, sapEtr, sapTgt) : List.of(eonEtr, eonFra),
                null, listing -> null, List::of);
    }

    private WorkspaceCommandBus bus() {
        perspectives = new Perspectives(store);
        perspectives.load();
        perspectives.active().observe(events::add);
        ListingPreference xetra = (instrument, listings) -> listings.stream().filter(l -> l.exchangeId().equals("ETR")).findFirst();
        return new WorkspaceCommandBus(perspectives, overview(), xetra, null, null, Runnable::run);
    }

    private static String open(WorkspaceCommandBus bus, WorkspaceCommand command) throws Exception {
        CommandResult result = bus.execute(command).get();
        assertTrue(result.ok(), result.message());
        assertNotNull(result.reference());
        return result.reference();
    }

    @Test void freshPanelWithoutInstrumentInFocusStartsEmptyAndUnlinked() throws Exception {
        WorkspaceCommandBus bus = bus();
        String venues = open(bus, OpenPanel.fresh(PanelKind.EXCHANGES));
        PanelState panel = bus.workspace().state().panel(venues).orElseThrow();
        assertFalse(panel.linked(), "a fresh panel is not linked to group A");
        assertEquals(PanelState.ownGroup(venues), panel.selectionGroup());
        assertTrue(bus.workspace().state().selectionOf(venues).isEmpty(), "nothing in focus, nothing to take over");
    }

    @Test void freshPanelTakesOverTheInstrumentOfTheWindowWorkedInLast() throws Exception {
        WorkspaceCommandBus bus = bus();
        bus.execute(SelectInstrument.of("A", eon, eonEtr)).get();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String company = open(bus, OpenPanel.fresh(PanelKind.COMPANY));
        WorkspaceState state = bus.workspace().state();
        PanelState panel = state.panel(company).orElseThrow();
        assertFalse(panel.linked(), "taking over the instrument does not link the windows");
        assertEquals(sapTgt, state.selectionOf(company).orElseThrow().listing(), "the active chart's instrument and venue");

        // The new window stays independent: changing it leaves the chart alone, and vice versa.
        bus.execute(AssignInstrument.of(company, eon, null)).get();
        assertEquals(sapTgt, bus.workspace().state().selectionOf(chart).orElseThrow().listing());
        bus.execute(AssignInstrument.of(chart, sap, sapFra)).get();
        assertEquals("EOAN", bus.workspace().state().selectionOf(company).orElseThrow().instrument().id());
        assertEquals(eonEtr, bus.workspace().state().selection("A").orElseThrow().listing(), "group A untouched");
    }

    @Test void clickingIntoAWindowMakesItsInstrumentTheFocus() throws Exception {
        WorkspaceCommandBus bus = bus();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String venues = open(bus, OpenInstrumentPanel.of(PanelKind.EXCHANGES, eon, eonFra));
        assertTrue(bus.execute(new FocusPanel(chart)).get().ok());
        String analysts = open(bus, OpenPanel.fresh(PanelKind.ANALYSTS));
        assertEquals(sapTgt, bus.workspace().state().selectionOf(analysts).orElseThrow().listing());

        // Clicking into a window without an instrument (here the watchlist) keeps the last one in focus.
        assertTrue(bus.execute(new FocusPanel(venues)).get().ok());
        String watchlist = open(bus, OpenPanel.of(PanelKind.WATCHLIST));
        assertTrue(bus.execute(new FocusPanel(watchlist)).get().ok());
        String quote = open(bus, OpenPanel.fresh(PanelKind.QUOTE));
        assertEquals(eonFra, bus.workspace().state().selectionOf(quote).orElseThrow().listing());
    }

    @Test void aWatchlistClickMovesTheFocusToTheMainGroup() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        bus.execute(SelectInstrument.of("A", eon, eonFra)).get();
        String news = open(bus, OpenPanel.fresh(PanelKind.TIME_AND_SALES));
        assertEquals(eonFra, bus.workspace().state().selectionOf(news).orElseThrow().listing());
        assertFalse(bus.workspace().state().panel(news).orElseThrow().linked());
    }

    @Test void aFreshChartFromTheFocusGetsChartDefaults() throws Exception {
        WorkspaceCommandBus bus = bus();
        bus.execute(SelectInstrument.of("A", sap, sapEtr)).get();
        String chart = open(bus, OpenPanel.fresh(PanelKind.CHART));
        WorkspaceState state = bus.workspace().state();
        assertEquals(sapEtr, state.selectionOf(chart).orElseThrow().listing());
        assertFalse(state.panel(chart).orElseThrow().linked());
    }

    private static PanelState sideOfKind(WorkspaceState state, PanelKind kind) {
        return state.panels().stream().filter(panel -> panel.kind() == kind && !state.inCenter(panel.panelId()))
                .findFirst().orElseThrow(() -> new AssertionError("no side window of " + kind));
    }

    @Test void sideWindowsFollowTheFocusedCentralWindow() throws Exception {
        WorkspaceCommandBus bus = bus();
        String sapChart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String eonChart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, eon, eonFra));
        WorkspaceState state = bus.workspace().state();
        PanelState analysts = sideOfKind(state, PanelKind.ANALYSTS);
        PanelState company = sideOfKind(state, PanelKind.COMPANY);
        assertTrue(analysts.followsFocus(), "side windows follow the focus without being asked to");
        assertEquals(eonFra, state.selectionOf(analysts.panelId()).orElseThrow().listing(), "the window opened last has the focus");

        assertTrue(bus.execute(new FocusPanel(sapChart)).get().ok());
        state = bus.workspace().state();
        assertEquals(sapTgt, state.selectionOf(analysts.panelId()).orElseThrow().listing());
        assertEquals(sapTgt, state.selectionOf(company.panelId()).orElseThrow().listing());
        assertEquals(eonFra, state.selectionOf(eonChart).orElseThrow().listing(), "central windows keep their own");

        // A venue change in the focused chart reaches the side windows too.
        bus.execute(new SelectListing(PanelState.ownGroup(sapChart), sapFra, null, sapChart)).get();
        assertEquals(sapFra, bus.workspace().state().selectionOf(analysts.panelId()).orElseThrow().listing());
    }

    @Test void aChoiceInASideWindowPinsItUntilReleased() throws Exception {
        WorkspaceCommandBus bus = bus();
        String sapChart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String analysts = sideOfKind(bus.workspace().state(), PanelKind.ANALYSTS).panelId();
        String company = sideOfKind(bus.workspace().state(), PanelKind.COMPANY).panelId();
        assertTrue(bus.execute(AssignInstrument.of(analysts, eon, eonFra)).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertFalse(state.panel(analysts).orElseThrow().linked(), "pinned to its own instrument");
        assertEquals(eonFra, state.selectionOf(analysts).orElseThrow().listing());
        assertEquals(sapTgt, state.selectionOf(company).orElseThrow().listing(), "the other side windows keep following");

        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapFra));
        assertEquals(eonFra, bus.workspace().state().selectionOf(analysts).orElseThrow().listing(), "a pin holds");
        assertEquals(sapFra, bus.workspace().state().selectionOf(company).orElseThrow().listing());

        // A click into a side window does not change the focus.
        bus.execute(new FocusPanel(analysts)).get();
        assertEquals(sapFra, bus.workspace().state().selectionOf(company).orElseThrow().listing());

        assertTrue(bus.execute(new LinkPanel(analysts, WorkspaceState.FOCUS_GROUP)).get().ok());
        assertEquals(sapFra, bus.workspace().state().selectionOf(analysts).orElseThrow().listing(), "released, follows again");
        assertNotNull(sapChart);
    }

    @Test void pinsAndFollowersSurviveARestartAndOldFilesFollow() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String analysts = sideOfKind(bus.workspace().state(), PanelKind.ANALYSTS).panelId();
        bus.execute(AssignInstrument.of(analysts, eon, eonFra)).get();
        perspectives.saveNow();
        WorkspaceConfiguration stored = saved.get().perspectives().stream()
                .filter(configuration -> configuration.id().equals(perspectives.activeId())).findFirst().orElseThrow();
        assertTrue(stored.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.ANALYSTS
                && WorkspaceConfiguration.PanelConfiguration.PINNED.equals(panel.group())
                && "EOAN.FRA".equals(panel.selection().listingId())));
        assertTrue(stored.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.COMPANY
                && WorkspaceState.FOCUS_GROUP.equals(panel.group())));
        assertEquals("SAP.TGT", stored.selections().get(WorkspaceState.FOCUS_GROUP).listingId(), "the focus is stored");
        // An older file: unlinked or group-A side windows, no marker.
        List<WorkspaceConfiguration.PanelConfiguration> legacy = stored.panels().stream().map(panel -> panel.inCenter() ? panel
                : new WorkspaceConfiguration.PanelConfiguration(panel.kind(), panel.kind() == PanelKind.COMPANY ? "A" : null,
                panel.settings(), panel.row(), panel.column(), panel.bounds(), panel.maximized(), panel.placement(),
                panel.open(), panel.minimized(), null)).toList();
        WorkspaceConfiguration legacyFile = new WorkspaceConfiguration(stored.id() + "-alt", "Alt", stored.tools(), legacy, stored.selections());
        perspectives.close();

        WorkspaceCommandBus restored = bus();
        WorkspaceState state = restored.workspace().state();
        PanelState pinned = sideOfKind(state, PanelKind.ANALYSTS);
        assertFalse(pinned.linked(), "the pin is kept");
        assertTrue(perspectives.pendingSelection(state.perspectiveId(), pinned.selectionGroup()).isPresent());
        assertTrue(sideOfKind(state, PanelKind.COMPANY).followsFocus());

        saved.set(new PerspectiveSet(List.of(legacyFile), legacyFile.id()));
        perspectives.close();
        WorkspaceCommandBus old = bus();
        WorkspaceState oldState = old.workspace().state();
        assertTrue(sideOfKind(oldState, PanelKind.ANALYSTS).followsFocus(), "unlinked side windows of old files follow");
        assertTrue(sideOfKind(oldState, PanelKind.COMPANY).followsFocus(), "group-A side windows of templates follow");
    }

    @Test void aWindowLeavingTheSideKeepsItsInstrumentAsItsOwn() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String analysts = sideOfKind(bus.workspace().state(), PanelKind.ANALYSTS).panelId();
        assertTrue(bus.execute(new MoveTool(analysts, ToolArrangement.CENTER, 0)).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertFalse(state.panel(analysts).orElseThrow().linked());
        assertEquals(sapTgt, state.selectionOf(analysts).orElseThrow().listing());
        assertTrue(bus.execute(new MoveTool(analysts, "RIGHT_BOTTOM", 0)).get().ok());
        assertTrue(bus.workspace().state().panel(analysts).orElseThrow().followsFocus(), "back in a slot it follows again");
    }

    @Test void severalVenueWindowsShowDifferentInstrumentsSideBySide() throws Exception {
        WorkspaceCommandBus bus = bus();
        bus.execute(SelectInstrument.of("A", eon)).get();
        String first = open(bus, OpenPanel.fresh(PanelKind.EXCHANGES));
        String second = open(bus, OpenPanel.fresh(PanelKind.EXCHANGES));
        assertTrue(bus.execute(AssignInstrument.of(first, sap, null)).get().ok());
        assertTrue(bus.execute(AssignInstrument.of(second, eon, eonFra)).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertEquals("SAP", state.selectionOf(first).orElseThrow().instrument().id());
        assertEquals(sapEtr, state.selectionOf(first).orElseThrow().listing(), "preferred venue when none was dropped");
        assertEquals(eonFra, state.selectionOf(second).orElseThrow().listing(), "dropped venue kept");
        assertEquals(eonEtr, state.selection("A").orElseThrow().listing(), "group A untouched by drops");
        // The event addresses the dropped panel's key only, so no other central window follows
        // (the side windows follow the focus group, which is a separate event).
        InstrumentSelected selected = events.stream().filter(InstrumentSelected.class::isInstance)
                .map(InstrumentSelected.class::cast)
                .filter(event -> !WorkspaceState.FOCUS_GROUP.equals(event.group())).reduce((a, b) -> b).orElseThrow();
        assertEquals(PanelState.ownGroup(second), selected.group());
        assertNull(selected.sourcePanelId(), "the target panel itself must show the dropped instrument");
    }

    @Test void dropOnExplicitlyLinkedPanelChangesItsGroup() throws Exception {
        WorkspaceCommandBus bus = bus();
        String chart = open(bus, new OpenPanel(PanelKind.CHART, "B", null, false));
        String quote = open(bus, new OpenPanel(PanelKind.QUOTE, "B", null, false));
        assertTrue(bus.execute(AssignInstrument.of(chart, sap, sapTgt)).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertEquals(sapTgt, state.selection("B").orElseThrow().listing());
        assertEquals(sapTgt, state.selectionOf(quote).orElseThrow().listing(), "the linked group follows");
        assertTrue(state.selection("A").isEmpty());
    }

    @Test void openInstrumentPanelCreatesNewIndependentChartOnTheListing() throws Exception {
        WorkspaceCommandBus bus = bus();
        String linked = open(bus, new OpenPanel(PanelKind.CHART, "A", null, false));
        bus.execute(SelectInstrument.of("A", eon)).get();
        String first = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String second = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapFra));
        assertNotEquals(first, second, "every double-click opens a window of its own");
        WorkspaceState state = bus.workspace().state();
        assertTrue(state.inCenter(first));
        assertEquals(sapTgt, state.selectionOf(first).orElseThrow().listing());
        assertEquals(sapFra, state.selectionOf(second).orElseThrow().listing());
        assertEquals("EOAN", state.selectionOf(linked).orElseThrow().instrument().id(), "existing chart keeps its instrument");
        assertTrue(state.panel(first).orElseThrow().settings() instanceof PanelSettings.ChartSettings);
    }

    @Test void venueChangeOfIndependentChartStaysInThatChart() throws Exception {
        WorkspaceCommandBus bus = bus();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapEtr));
        String other = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapEtr));
        PanelState panel = bus.workspace().state().panel(chart).orElseThrow();
        assertTrue(bus.execute(new SelectListing(panel.selectionGroup(), sapTgt, null, chart)).get().ok());
        assertEquals(sapTgt, bus.workspace().state().selectionOf(chart).orElseThrow().listing());
        assertEquals(sapEtr, bus.workspace().state().selectionOf(other).orElseThrow().listing());
    }

    @Test void linkingCarriesTheInstrumentAndUnlinkingKeepsIt() throws Exception {
        WorkspaceCommandBus bus = bus();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapFra));
        assertTrue(bus.execute(new LinkPanel(chart, "C")).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertEquals("C", state.panel(chart).orElseThrow().group());
        assertEquals(sapFra, state.selection("C").orElseThrow().listing(), "an empty group takes the panel's instrument");
        assertTrue(state.selection(PanelState.ownGroup(chart)).isEmpty(), "no stale own instrument while linked");

        bus.execute(SelectInstrument.of("C", eon, eonEtr)).get();
        assertTrue(bus.execute(new LinkPanel(chart, null)).get().ok());
        state = bus.workspace().state();
        assertFalse(state.panel(chart).orElseThrow().linked());
        assertEquals(eonEtr, state.selectionOf(chart).orElseThrow().listing(), "unlinking does not blank the window");

        bus.execute(SelectInstrument.of("A", sap, sapEtr)).get();
        assertTrue(bus.execute(new LinkPanel(chart, "A")).get().ok());
        assertEquals(sapEtr, bus.workspace().state().selectionOf(chart).orElseThrow().listing(),
                "a group with a selection keeps it");
        assertFalse(bus.execute(new LinkPanel("missing", "A")).get().ok());
    }

    @Test void ownGroupNamesCannotBeUsedAsLinks() throws Exception {
        WorkspaceCommandBus bus = bus();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String quote = open(bus, new OpenPanel(PanelKind.QUOTE, "A", null, false));
        bus.execute(new LinkPanel(quote, PanelState.ownGroup(chart))).get();
        assertFalse(bus.workspace().state().panel(quote).orElseThrow().linked(), "a private key is no shared group");
    }

    @Test void closingAPanelDropsItsOwnInstrumentOnly() throws Exception {
        WorkspaceCommandBus bus = bus();
        bus.execute(SelectInstrument.of("A", eon)).get();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, null));
        assertTrue(bus.execute(new ClosePanel(chart)).get().ok());
        WorkspaceState state = bus.workspace().state();
        assertTrue(state.selection(PanelState.ownGroup(chart)).isEmpty());
        assertTrue(state.selection("A").isPresent());
    }

    @Test void dropByIsinResolvesAtTheBroker() throws Exception {
        WorkspaceCommandBus bus = bus();
        String company = open(bus, OpenPanel.fresh(PanelKind.COMPANY));
        CommandResult result = bus.execute(new AssignInstrument(company, null, null, "DE0007164600")).get();
        assertTrue(result.ok(), result.message());
        assertEquals("SAP", bus.workspace().state().selectionOf(company).orElseThrow().instrument().id());
        assertFalse(bus.execute(new AssignInstrument(company, null, null, "UNKNOWN")).get().ok());
        assertFalse(bus.execute(AssignInstrument.of("missing", sap, null)).get().ok());
        assertThrows(IllegalArgumentException.class, () -> AssignInstrument.of(company, sap, eonEtr));
    }

    @Test void ownInstrumentsSurviveSaveAndReloadWithNewPanelIds() throws Exception {
        WorkspaceCommandBus bus = bus();
        String empty = open(bus, OpenPanel.fresh(PanelKind.DEPTH));
        bus.execute(SelectInstrument.of("A", eon, eonEtr)).get();
        String chart = open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        String venues = open(bus, OpenPanel.fresh(PanelKind.EXCHANGES));
        bus.execute(AssignInstrument.of(venues, eon, eonFra)).get();
        String linked = open(bus, new OpenPanel(PanelKind.QUOTE, "A", null, false));
        perspectives.saveNow();

        WorkspaceConfiguration stored = saved.get().perspectives().stream()
                .filter(configuration -> configuration.id().equals(perspectives.activeId())).findFirst().orElseThrow();
        assertTrue(stored.selections().keySet().stream().noneMatch(PanelState::isOwnGroup),
                "own instruments travel with their panels, not as shared groups");
        perspectives.close();

        WorkspaceCommandBus restored = bus();
        restored.connectionChanged(ConnectionState.CONNECTED);
        WorkspaceState state = restored.workspace().state();
        List<PanelState> charts = state.panels().stream().filter(panel -> panel.kind() == PanelKind.CHART
                && state.selectionOf(panel.panelId()).map(s -> s.listing().equals(sapTgt)).orElse(false)).toList();
        assertEquals(1, charts.size(), "the independent chart keeps SAP on Tradegate");
        assertFalse(charts.get(0).linked());
        assertNotEquals(chart, charts.get(0).panelId(), "panel ids are new after a load");
        assertTrue(state.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.EXCHANGES && !panel.linked()
                && state.selectionOf(panel.panelId()).map(s -> s.listing().equals(eonFra)).orElse(false)));
        assertTrue(state.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.QUOTE && "A".equals(panel.group())),
                "explicit links are kept");
        assertEquals(eonEtr, state.selection("A").orElseThrow().listing());
        assertTrue(state.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.DEPTH && !panel.linked()
                && state.selectionOf(panel.panelId()).isEmpty()), "an empty panel stays empty");
        assertNotNull(linked);
        assertNotNull(empty);
    }

    @Test void saveBeforeRestoreKeepsPendingOwnInstruments() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        perspectives.saveNow();
        perspectives.close();
        bus();
        // Saved again before the references were resolved, e.g. by an early layout change.
        perspectives.saveNow();
        WorkspaceConfiguration stored = saved.get().perspectives().stream()
                .filter(configuration -> configuration.id().equals(perspectives.activeId())).findFirst().orElseThrow();
        assertTrue(stored.panels().stream().anyMatch(panel -> panel.selection() != null
                && "SAP.TGT".equals(panel.selection().listingId())));
    }

    @Test void aStartBeforeTheLoginKeepsTheWindowAndItsInstrumentForLater() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        perspectives.saveNow();
        perspectives.close();

        // Started, not logged in, closed again: nothing could be looked up.
        WorkspaceCommandBus offline = bus();
        offline.restoreAllSelections();
        String waiting = chartIds(offline).get(0);
        assertTrue(offline.workspace().state().selectionOf(waiting).isEmpty());
        assertEquals("SAP SE", perspectives.pendingSelection(perspectives.activeId(), PanelState.ownGroup(waiting))
                .orElseThrow().instrumentName(), "the window knows what it waits for");
        perspectives.saveNow();
        perspectives.close();

        WorkspaceCommandBus online = bus();
        online.restoreAllSelections();
        assertEquals(1, chartIds(online).size(), "the chart is still there after the start without a login");
        online.connectionChanged(ConnectionState.CONNECTED);
        String chart = chartIds(online).get(0);
        assertEquals(sapTgt, online.workspace().state().selectionOf(chart).orElseThrow().listing());
        assertTrue(perspectives.pendingSelections(perspectives.activeId()).isEmpty());
    }

    @Test void aChoiceMadeWhileWaitingWinsOverTheStoredInstrument() throws Exception {
        WorkspaceCommandBus bus = bus();
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        perspectives.saveNow();
        perspectives.close();

        WorkspaceCommandBus restored = bus();
        String chart = chartIds(restored).get(0);
        restored.execute(AssignInstrument.of(chart, eon, eonFra)).get();
        restored.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(eonFra, restored.workspace().state().selectionOf(chart).orElseThrow().listing());
    }

    @Test void aChartWithoutAnInstrumentIsNotOpenedAgain() throws Exception {
        WorkspaceCommandBus bus = bus();
        assertTrue(chartIds(bus).isEmpty(), "the templates open no empty chart");
        CommandResult refused = bus.execute(OpenPanel.fresh(PanelKind.CHART)).get();
        assertFalse(refused.ok(), "with nothing in focus there is no instrument to open a chart for");
        assertTrue(refused.message().contains("Doppelklick"), refused.message());
        assertTrue(chartIds(bus).isEmpty());
        // A chart linked to a group that has no instrument, e.g. one an older version stored.
        open(bus, new OpenPanel(PanelKind.CHART, "A", null, false));
        open(bus, OpenInstrumentPanel.of(PanelKind.CHART, sap, sapTgt));
        assertEquals(2, chartIds(bus).size());
        perspectives.saveNow();
        perspectives.close();

        WorkspaceCommandBus restored = bus();
        assertEquals(1, chartIds(restored).size(), "only the chart that had an instrument comes back");
        perspectives.saveNow();
        assertEquals(1, saved.get().perspectives().stream()
                .filter(configuration -> configuration.id().equals(perspectives.activeId())).findFirst().orElseThrow()
                .panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count(), "and the empty ones leave the file");
    }

    private static List<String> chartIds(WorkspaceCommandBus bus) {
        return bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                .map(PanelState::panelId).toList();
    }

    @Test void instrumentBoundKinds() {
        for (PanelKind kind : List.of(PanelKind.CHART, PanelKind.TIMEFRAMES, PanelKind.QUOTE, PanelKind.EXCHANGES,
                PanelKind.DEPTH, PanelKind.TIME_AND_SALES, PanelKind.COMPANY, PanelKind.ANALYSTS, PanelKind.NEWS,
                PanelKind.WARRANTS, PanelKind.CERTIFICATES)) {
            assertTrue(kind.instrumentBound(), kind.name());
        }
        for (PanelKind kind : List.of(PanelKind.WATCHLIST, PanelKind.SEARCH, PanelKind.ORDER, PanelKind.PORTFOLIO,
                PanelKind.INDICES, PanelKind.ORDERS, PanelKind.ASSISTANT)) {
            assertFalse(kind.instrumentBound(), kind.name());
        }
    }
}
