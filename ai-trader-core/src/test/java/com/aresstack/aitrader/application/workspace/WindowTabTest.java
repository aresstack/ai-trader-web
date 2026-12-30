package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static com.aresstack.aitrader.application.workspace.ColourGroup.BLUE;
import static com.aresstack.aitrader.application.workspace.ColourGroup.RED;
import static com.aresstack.aitrader.application.workspace.ColourGroup.YELLOW;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.FOCUS_GROUP;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The tabs of "Optionsscheine" and "Zertifikate", each with a chain of its own: linked it goes by the other windows,
 * with a colour it shows what the colour shows, and crossed out it stays as it is. Turning them over changes none.
 */
class WindowTabTest {
    private static final List<String> INTRODUCED = PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::id).toList();

    private final Instrument sap = share("DE0007164600", "SAP SE", "716460", "SAP"), eon = share("DE000ENAG999", "E.ON SE", "ENAG99", "EOAN"),
            bmw = share("DE0005190003", "BMW AG", "519000", "BMW"), rwe = share("DE0007037129", "RWE AG", "703712", "RWE");
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return saved.get(); }
        @Override public void save(PerspectiveSet perspectives) { saved.set(perspectives); }
    };
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;
    /** Numbers that were looked up. */
    private final List<String> asked = new ArrayList<>();
    private String window;

    private static Instrument share(String isin, String name, String wkn, String symbol) {
        return new Instrument(isin, name, "", "", "", wkn, null, List.of("ETR"), symbol, "Aktie");
    }

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "ETR", "EUR", null);
    }

    private void start(Executor executor) {
        if (perspectives != null) perspectives.close();
        asked.clear();
        perspectives = new Perspectives(store);
        perspectives.load();
        MarketOverview overview = new MarketOverview(query -> {
            asked.add(query);
            return List.of(sap, eon, bmw, rwe).stream().filter(instrument -> instrument.id().equals(query)).toList();
        }, instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, executor);
    }

    @BeforeEach void open() {
        start(Runnable::run);
        run(new CreatePerspective("Test", null));
        bus.connectionChanged(ConnectionState.CONNECTED);
        window = run(new OpenPanel(PanelKind.WARRANTS, FOCUS_GROUP, null, false)).reference();
    }

    @AfterEach void tearDown() {
        perspectives.close();
    }

    private void restart() {
        perspectives.saveNow();
        start(Runnable::run);
        window = state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId();
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = bus.execute(command).join();
        assertTrue(result.ok(), result.message());
        return result;
    }

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private PanelState window() {
        return state().panel(window).orElseThrow();
    }

    private String chart(Instrument instrument) {
        return run(OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing(instrument))).reference();
    }

    private String quote() {
        return run(new OpenPanel(PanelKind.QUOTE, FOCUS_GROUP, null, false)).reference();
    }

    private void pick(Instrument instrument) {
        run(new SelectInstrument(WorkspaceState.DEFAULT_GROUP, instrument, listing(instrument), null, null));
    }

    private void name(Instrument instrument) {
        run(new AssignInstrument(window, instrument, listing(instrument), null));
    }

    private String plus() {
        return run(new OpenTab(window)).reference();
    }

    private void turnTo(String tab) {
        run(new ShowTab(window, tab));
    }

    private void link(String tab, String group) {
        run(new LinkTab(window, tab, group));
    }

    private String symbol(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    /** All tabs from left to right as the user sees them, the one in front in brackets: "~" is linked, "x" crossed out. */
    private String tabs() {
        PanelState panel = window();
        return panel.tabs().stream().map(tab -> {
            String chain = tab.colour().map(colour -> colour.label() + " ").orElse(tab.linked() ? "~" : "x");
            String shown = perspectives.awaited(state(), panel, tab.id()).map(reference -> "(" + reference.symbol() + ")")
                    .or(() -> state().selectionOf(window, tab.id()).map(selection -> selection.instrument().symbol())).orElse("-");
            return tab.id().equals(panel.tab()) ? "[" + chain + shown + "]" : chain + shown;
        }).collect(Collectors.joining(" "));
    }

    /** Nothing is kept for a window or a tab that is not there or has no use for it. */
    private void nothingLeftOver() {
        for (String key : state().selections().keySet()) {
            if (!PanelState.isOwnGroup(key)) continue;
            PanelState panel = state().panels().stream().filter(each -> each.keeps(key)).findFirst().orElse(null);
            assertNotNull(panel, () -> "nobody has a use for " + key);
            if (!PanelState.isTabGroup(key) && panel.kind().tabbed()) assertFalse(panel.linked(), "a linked tab in front shows what the others show");
        }
        for (PanelState panel : state().panels()) {
            if (panel.kind().tabbed()) assertEquals(panel.group(), panel.tab(panel.tab()).orElseThrow().group());
        }
    }

    private void nothingWaitedFor() {
        assertTrue(perspectives.pendingSelections(state().perspectiveId()).keySet().stream()
                .noneMatch(key -> !PanelState.isOwnGroup(key) || PanelState.belongsTo(window, key)));
    }

    // ── The chain before each tab ──────────────────────────────

    @Test void aWindowOpensWithOneTabThatIsLinkedAndOnlyTheseWindowsHaveSome() {
        String chart = chart(sap);
        assertEquals("[~SAP]", tabs());
        assertTrue(state().panel(chart).orElseThrow().tabs().isEmpty());
        assertNull(state().panel(chart).orElseThrow().tab());
        assertEquals("Dieses Fenster hat keine Reiter.", bus.execute(new OpenTab(chart)).join().message());
        assertEquals("Fenster nicht gefunden: weg", bus.execute(new OpenTab("weg")).join().message());
        assertEquals("Reiter nicht gefunden: weg", bus.execute(new ShowTab(window, "weg")).join().message());
    }

    @Test void oneClickCrossesTheChainOutAndTheTabStaysWhileANewOneFollows() {
        chart(sap);
        String first = window().tab();
        link(first, null);
        assertEquals("[xSAP]", tabs());
        String second = plus();
        assertEquals("xSAP [~SAP]", tabs());
        pick(eon);
        assertEquals("xSAP [~EOAN]", tabs(), "the crossed out one stays as it is");
        link(second, null);
        plus();
        pick(bmw);
        assertEquals("xSAP xEOAN [~BMW]", tabs(), "nothing opens a tab by itself");
        nothingLeftOver();
    }

    @Test void turningTheTabsOverChangesNoneOfThem() {
        chart(sap);
        String linked = window().tab(), fixed = run(new OpenTab(window, eon, listing(eon))).reference();
        assertEquals("~SAP [xEOAN]", tabs());
        turnTo(linked);
        assertEquals("[~SAP] xEOAN", tabs());
        turnTo(fixed);
        assertEquals("~SAP [xEOAN]", tabs());
        turnTo(linked);
        turnTo(linked);
        assertEquals("[~SAP] xEOAN", tabs());
        nothingLeftOver();
    }

    @Test void theOtherWindowsGoByTheTabInFront() {
        String chart = chart(sap), quote = quote();
        String linked = window().tab(), fixed = run(new OpenTab(window, eon, listing(eon))).reference();
        assertEquals("EOAN", symbol(quote), "a tab with an instrument of its own leads like a window");
        assertEquals("SAP", symbol(chart));
        turnTo(linked);
        assertEquals("SAP", symbol(quote), "the linked one brings along what it kept");
        turnTo(fixed);
        assertEquals("EOAN", symbol(quote));
        name(bmw);
        assertEquals("~SAP [xBMW]", tabs());
        assertEquals("BMW", symbol(quote));
        turnTo(linked);
        assertEquals("[~SAP] xBMW", tabs());
        assertEquals("SAP", symbol(quote));
        nothingLeftOver();
    }

    @Test void aLinkedTabBehindGoesAlongWhenSomethingIsChosenElsewhere() {
        String chart = chart(sap);
        String linked = window().tab(), fixed = run(new OpenTab(window, eon, listing(eon))).reference();
        pick(bmw);
        assertEquals("~BMW [xEOAN]", tabs(), "a pick in a list is meant for every linked tab");
        turnTo(linked);
        turnTo(fixed);
        assertEquals("~BMW [xEOAN]", tabs());
        run(new FocusPanel(chart));
        assertEquals("~SAP [xEOAN]", tabs(), "so is a click into another window");
        run(new AssignInstrument(chart, rwe, listing(rwe), null));
        assertEquals("~RWE [xEOAN]", tabs());
        turnTo(linked);
        assertEquals("[~RWE] xEOAN", tabs());
        nothingLeftOver();
    }

    @Test void theTabsOfOneWindowGoAlongWithThoseOfAnother() {
        chart(sap);
        String certificates = run(new OpenPanel(PanelKind.CERTIFICATES, FOCUS_GROUP, null, false)).reference();
        String linked = state().panel(certificates).orElseThrow().tab();
        run(new OpenTab(certificates, eon, listing(eon)));
        run(new ShowTab(certificates, linked));
        run(new OpenTab(window, bmw, listing(bmw)));
        assertEquals("BMW", symbol(certificates));
        assertEquals("~SAP [xBMW]", tabs());
        nothingLeftOver();
    }

    @Test void linkingATabChangesNothingUntilSomethingElseIsChosen() {
        String chart = chart(sap), quote = quote();
        String first = window().tab(), second = run(new OpenTab(window, eon, listing(eon))).reference();
        link(second, FOCUS_GROUP);
        assertEquals("~SAP [~EOAN]", tabs(), "it is linked and keeps what it shows, as a window does");
        assertEquals("EOAN", symbol(quote));
        turnTo(first);
        assertEquals("[~SAP] ~EOAN", tabs());
        link(second, null);
        assertEquals("[~SAP] xEOAN", tabs(), "also for one behind the front");
        link(second, FOCUS_GROUP);
        assertEquals("[~SAP] ~EOAN", tabs());
        link(first, null);
        assertEquals("[xSAP] ~EOAN", tabs());
        run(new FocusPanel(chart));
        assertEquals("[xSAP] ~SAP", tabs(), "the chart got the focus, and the linked one behind goes by it");
        nothingLeftOver();
    }

    @Test void namingAnInstrumentCrossesTheChainOfTheTabInFrontOut() {
        chart(sap);
        name(eon);
        assertEquals("[xEOAN]", tabs());
        plus();
        name(bmw);
        assertEquals("xEOAN [xBMW]", tabs());
        name(rwe);
        assertEquals("xEOAN [xRWE]", tabs());
        nothingLeftOver();
    }

    // ── Colours ────────────────────────────────────────────────

    @Test void aTabWithAColourShowsWhatTheColourShows() {
        String chart = chart(sap);
        run(new LinkPanel(chart, YELLOW.id()));
        String first = window().tab(), second = plus();
        link(first, YELLOW.id());
        assertEquals("Gelb SAP [~SAP]", tabs());
        run(new AssignInstrument(chart, eon, listing(eon), null));
        assertEquals("Gelb EOAN [~EOAN]", tabs(), "behind the front too");
        turnTo(first);
        name(bmw);
        assertEquals("[Gelb BMW] ~EOAN", tabs(), "the whole colour changes, and the linked tab behind is not touched");
        assertEquals("BMW", symbol(chart));
        link(second, YELLOW.id());
        assertEquals("[Gelb BMW] Gelb BMW", tabs());
        link(second, null);
        assertEquals("[Gelb BMW] xBMW", tabs());
        nothingLeftOver();
    }

    @Test void theFirstTabOfAColourBringsItsInstrumentAlong() {
        chart(sap);
        String first = window().tab(), second = run(new OpenTab(window, eon, listing(eon))).reference();
        turnTo(first);
        link(second, RED.id());
        assertEquals("[~SAP] Rot EOAN", tabs());
        assertEquals("E.ON SE", bus.instrumentOf(RED, null).orElseThrow().name());
        assertTrue(bus.instrumentOf(RED, PanelState.place(window, second)).isEmpty(), "worn by no other tab or window");
        assertTrue(bus.instrumentOf(RED, window).isPresent(), "the window itself stands for the tab in front");
        link(first, RED.id());
        assertEquals("[Rot EOAN] Rot EOAN", tabs());
        assertTrue(bus.instrumentOf(RED, window).isPresent());
        assertTrue(bus.instrumentOf(BLUE, null).isEmpty());
        nothingLeftOver();
    }

    @Test void aColourMeansTheSameInAnotherPerspectiveAlsoForATabBehind() {
        chart(sap);
        String first = window().tab();
        plus();
        link(first, YELLOW.id());
        String here = state().perspectiveId();
        run(new CreatePerspective("Zweite", null));
        String chart = chart(eon);
        run(new LinkPanel(chart, YELLOW.id()));
        assertEquals("SAP", symbol(chart), "the colour is worn by the tab of the other perspective");
        run(new AssignInstrument(chart, bmw, listing(bmw), null));
        run(new ActivatePerspective(here));
        assertTrue(tabs().startsWith("Gelb BMW "), tabs());
        nothingLeftOver();
    }

    // ── Closing and bringing back ──────────────────────────────

    @Test void inPlaceOfAClosedTabComesItsNeighbourAndTheLastOneStays() {
        chart(sap);
        String first = window().tab(), second = run(new OpenTab(window, eon, listing(eon))).reference(),
                third = run(new OpenTab(window, bmw, listing(bmw))).reference();
        turnTo(second);
        run(new CloseTab(window, second));
        assertEquals("~SAP [xBMW]", tabs());
        run(new CloseTab(window, first));
        assertEquals("[xBMW]", tabs());
        CommandResult last = bus.execute(new CloseTab(window, third)).join();
        assertFalse(last.ok());
        assertEquals("Der letzte Reiter bleibt offen.", last.message());
        assertEquals("[xBMW]", tabs());
        nothingLeftOver();
    }

    @Test void aClosedTabComesBackToItsPlaceWithWhatItShowed() {
        String quote = quote();
        chart(sap);
        String linked = window().tab();
        run(new OpenTab(window, eon, listing(eon)));
        run(new OpenTab(window, bmw, listing(bmw)));
        turnTo(linked);
        run(new CloseTab(window, linked));
        assertEquals("[xEOAN] xBMW", tabs());
        assertEquals("EOAN", symbol(quote));
        assertEquals("Reiter „SAP SE“ geschlossen", perspectives.history().newest().orElseThrow().what());
        run(new Undo());
        assertEquals("[~SAP] xEOAN xBMW", tabs());
        assertEquals("SAP", symbol(quote));

        run(new CloseTab(window, window().tabs().get(2).id()));
        run(new CloseTab(window, window().tabs().get(1).id()));
        assertEquals("[~SAP]", tabs());
        run(new Undo());
        run(new Undo());
        assertEquals("[~SAP] xEOAN xBMW", tabs(), "one behind comes back behind the front");
        nothingLeftOver();
    }

    @Test void aClosedWindowComesBackWithAllItsTabs() {
        chart(sap);
        String linked = window().tab();
        run(new OpenTab(window, eon, listing(eon)));
        run(new OpenTab(window, bmw, listing(bmw)));
        link(window().tabs().get(1).id(), RED.id());
        String before = tabs();
        assertEquals("~SAP Rot EOAN [xBMW]", before);
        run(new ClosePanel(window));
        assertTrue(state().selections().keySet().stream().noneMatch(key -> PanelState.belongsTo(window, key)), "nothing is left of it");
        run(new Undo());
        assertEquals(before, tabs());
        turnTo(linked);
        assertEquals("[~SAP] Rot EOAN xBMW", tabs());
        nothingLeftOver();
    }

    @Test void thePerspectiveOfTheTemplateKeepsTheTabsTheUserOpened() {
        run(new ActivatePerspective("derivatives"));
        window = state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId();
        pick(sap);
        String first = window().tab();
        run(new OpenTab(window, eon, listing(eon)));
        run(new OpenTab(window, bmw, listing(bmw)));
        assertEquals("~SAP xEOAN [xBMW]", tabs());
        run(new ResetPerspective("derivatives"));
        assertEquals("~SAP xEOAN [~BMW]", tabs(), "the window is linked again, what the tabs show stays");
        run(new Undo());
        assertEquals("~SAP xEOAN [xBMW]", tabs());
        run(new ResetPerspective("derivatives"));
        run(new CloseTab(window, first));
        run(new Undo());
        run(new Undo());
        assertEquals("~SAP xEOAN [xBMW]", tabs());
        nothingLeftOver();
    }

    // ── A restart, and the time before the login ───────────────

    @Test void theTabsAreStillThereAfterARestart() {
        String chart = chart(sap);
        run(new LinkPanel(chart, YELLOW.id()));
        String linked = window().tab();
        run(new OpenTab(window, eon, listing(eon)));
        run(new OpenTab(window, bmw, listing(bmw)));
        plus();
        link(window().tab(), YELLOW.id());
        turnTo(window().tabs().get(2).id());
        String before = tabs();
        assertEquals("~SAP xEOAN [xBMW] Gelb SAP", before);
        List<String> ids = window().tabs().stream().map(PanelTab::id).toList();
        restart();
        assertEquals("~(SAP) x(EOAN) [x(BMW)] Gelb (SAP)", tabs(), "named before the login");
        assertEquals(ids, window().tabs().stream().map(PanelTab::id).toList());
        assertEquals(List.of(), asked);
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(before, tabs());
        nothingWaitedFor();
        turnTo(linked);
        assertEquals("[~SAP] xEOAN xBMW Gelb SAP", tabs());
        nothingLeftOver();
    }

    @Test void beforeTheLoginTheTabsAreTurnedOverLikeAfterwards() {
        chart(sap);
        String linked = window().tab(), fixed = run(new OpenTab(window, eon, listing(eon))).reference();
        String third = run(new OpenTab(window, bmw, listing(bmw))).reference();
        restart();
        assertEquals("~(SAP) x(EOAN) [x(BMW)]", tabs());
        turnTo(linked);
        assertEquals("[~(SAP)] x(EOAN) x(BMW)", tabs());
        turnTo(fixed);
        assertEquals("~(SAP) [x(EOAN)] x(BMW)", tabs());
        link(third, FOCUS_GROUP);
        link(third, BLUE.id());
        assertEquals("~(SAP) [x(EOAN)] Blau (BMW)", tabs());
        link(third, null);
        assertEquals("~(SAP) [x(EOAN)] x(BMW)", tabs());
        run(new CloseTab(window, fixed));
        assertEquals("~(SAP) [x(BMW)]", tabs());
        run(new Undo());
        assertEquals("~(SAP) [x(EOAN)] x(BMW)", tabs());
        restart();
        assertEquals("~(SAP) [x(EOAN)] x(BMW)", tabs());
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("~SAP [xEOAN] xBMW", tabs());
        turnTo(linked);
        assertEquals("[~SAP] xEOAN xBMW", tabs());
        nothingWaitedFor();
        nothingLeftOver();
    }

    @Test void aLinkedTabWhoseInstrumentIsStillWaitedForMakesTheOthersWaitForIt() {
        chart(sap);
        String quote = quote(), linked = window().tab();
        run(new OpenTab(window, eon, listing(eon)));
        restart();
        // Without a login the user names a share that is known from the watchlist.
        run(new AssignInstrument(window, rwe, listing(rwe), null));
        assertEquals("~(SAP) [xRWE]", tabs());
        turnTo(linked);
        assertEquals("[~(SAP)] xRWE", tabs());
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("[~SAP] xRWE", tabs());
        assertEquals("SAP", symbol(state().panelOfKind(PanelKind.QUOTE).orElseThrow().panelId()));
        assertNotNull(quote);
        nothingLeftOver();
    }

    @Test void aCopyOfThePerspectiveHasTheSameTabs() {
        chart(sap);
        run(new OpenTab(window, eon, listing(eon)));
        run(new DuplicatePerspective(state().perspectiveId()));
        window = state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId();
        assertEquals("~SAP [xEOAN]", tabs());
    }

    // ── Two things at a time ───────────────────────────────────

    /** Carries out what it is given when told to. */
    private static final class Later implements Executor {
        final Deque<Runnable> waiting = new ArrayDeque<>();
        @Override public void execute(Runnable task) { waiting.add(task); }
        void all() { while (!waiting.isEmpty()) waiting.poll().run(); }
    }

    @Test void aNamedInstrumentReachesTheTabItWasNamedInAlsoWhenTheUserHasTurnedToAnother() {
        chart(sap);
        String first = window().tab();
        // While the number is looked up, the user opens another tab.
        MarketOverview slow = new MarketOverview(query -> {
            if (query.equals(eon.id()) && window().tabs().size() == 1) run(new OpenTab(window));
            return List.of(sap, eon, bmw, rwe).stream().filter(instrument -> instrument.id().equals(query)).toList();
        }, instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, slow, null, null, null, Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        run(new AssignInstrument(window, null, null, eon.id()));
        assertEquals("xEOAN [~SAP]", tabs());
        turnTo(first);
        assertEquals("[xEOAN] ~SAP", tabs());
        nothingLeftOver();
    }

    @Test void whatIsLookedUpAfterTheLoginReachesTheTabThatWaitsForIt() {
        chart(sap);
        String linked = window().tab(), fixed = run(new OpenTab(window, eon, listing(eon))).reference();
        perspectives.saveNow();
        perspectives.close();
        perspectives = new Perspectives(store);
        perspectives.load();
        window = perspectives.active().state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId();
        // The user turns to the other tab while the instrument of the one in front is looked up.
        MarketOverview slow = new MarketOverview(query -> {
            if (query.equals(eon.id()) && fixed.equals(window().tab())) run(new ShowTab(window, linked));
            return List.of(sap, eon, bmw, rwe).stream().filter(instrument -> instrument.id().equals(query)).toList();
        }, instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, slow, null, null, null, Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("[~SAP] xEOAN", tabs());
        nothingWaitedFor();
        nothingLeftOver();
    }

    @Test void commandsAtTheSameTimeLeaveNoTabBehind() {
        chart(sap);
        Later later = new Later();
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        WorkspaceCommandBus queued = new WorkspaceCommandBus(perspectives, overview, null, null, null, later);
        String first = window().tab();
        CompletableFuture<CommandResult> one = queued.execute(new CloseTab(window, first)), two = queued.execute(new OpenTab(window));
        later.all();
        assertFalse(one.join().ok(), "the only one stays");
        assertTrue(two.join().ok());
        assertEquals("~SAP [~SAP]", tabs());
        nothingLeftOver();
    }
}
