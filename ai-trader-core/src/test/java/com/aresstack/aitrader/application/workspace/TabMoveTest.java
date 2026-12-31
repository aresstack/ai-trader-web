package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WindowPlaces.Side;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.aresstack.aitrader.application.workspace.ColourGroup.RED;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.FOCUS_GROUP;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tabs that are taken out of their window, put into another one or to another place in their row: the views of
 * "Unternehmen", which are about the company of their window, and the searches of "Optionsscheine", each with a share of its
 * own. No tab changes what it shows because of that, and everything can be taken back.
 */
class TabMoveTest {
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

    private static Instrument share(String isin, String name, String wkn, String symbol) {
        return new Instrument(isin, name, "", "", "", wkn, null, List.of("ETR"), symbol, "Aktie");
    }

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "ETR", "EUR", null);
    }

    private void start(Executor executor) {
        if (perspectives != null) perspectives.close();
        perspectives = new Perspectives(store);
        perspectives.load();
        MarketOverview overview = new MarketOverview(query -> Stream.of(sap, eon, bmw, rwe).filter(instrument -> instrument.id().equals(query)).toList(),
                instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, executor);
    }

    @BeforeEach void open() {
        saved.set(new PerspectiveSet(List.of(PerspectiveTemplates.blank("test", "Test")), "test", INTRODUCED));
        start(Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        run(new PlaceWindows("test", 1400, 900, 0, true));
        // Only the windows a test opens itself have tabs.
        state().panels().stream().filter(panel -> !panel.tabNames().isEmpty()).forEach(panel -> run(new ClosePanel(panel.panelId(), true)));
    }

    @AfterEach void tearDown() {
        perspectives.close();
    }

    private void restart() {
        // New tabs are named by the clock, and hundreds of them in a moment run ahead of it; no program starts again that quickly.
        long newest = state().panels().stream().flatMap(panel -> panel.tabs().stream()).mapToLong(tab -> Long.parseLong(tab.id(), 36)).max().orElse(0);
        while (System.currentTimeMillis() <= newest) Thread.onSpinWait();
        perspectives.saveNow();
        start(Runnable::run);
        run(new PlaceWindows("test", 1400, 900, 0, true));
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = bus.execute(command).join();
        assertTrue(result.ok(), result.message());
        return result;
    }

    private String refused(WorkspaceCommand command) {
        WorkspaceState before = state();
        CommandResult result = bus.execute(command).join();
        assertFalse(result.ok());
        assertEquals(before.panels(), state().panels(), "nothing happened");
        return result.message();
    }

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private PanelState panel(String panelId) {
        return state().panel(panelId).orElseThrow();
    }

    private String chart(Instrument instrument) {
        return own(PanelKind.CHART, instrument);
    }

    private String quote() {
        return run(new OpenPanel(PanelKind.QUOTE, FOCUS_GROUP, null, false)).reference();
    }

    private String window(PanelKind kind) {
        return inTheMiddle(run(new OpenPanel(kind, FOCUS_GROUP, null, false)).reference());
    }

    private String own(PanelKind kind, Instrument instrument) {
        return inTheMiddle(run(OpenInstrumentPanel.of(kind, instrument, listing(instrument))).reference());
    }

    /** The first window of some kinds opens at the side. */
    private String inTheMiddle(String panelId) {
        if (!state().inCenter(panelId)) run(new MoveTool(panelId, ToolArrangement.CENTER, 0));
        return panelId;
    }

    private void pick(Instrument instrument) {
        run(new SelectInstrument(WorkspaceState.DEFAULT_GROUP, instrument, listing(instrument), null, null));
    }

    private String tab(String window, Instrument instrument) {
        return run(new OpenTab(window, instrument, listing(instrument))).reference();
    }

    private String takeOut(String window, String tab) {
        return run(new TakeOutTab(window, tab)).reference();
    }

    private void undo() {
        run(new Undo());
    }

    private String newest() {
        return perspectives.history().newest().map(UndoHistory.Step::what).orElse(null);
    }

    private String symbol(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private static String chain(String group) {
        return ColourGroup.of(group).map(colour -> colour.label() + " ").orElse(group == null ? "x" : "~");
    }

    /**
     * The tabs of a window from left to right as the user sees them, the one in front in brackets: "~" is linked, "x"
     * crossed out. Those of "Unternehmen" have the chain of the window: "~SAP: [Profil] Bilanz".
     */
    private String tabs(String panelId) {
        PanelState panel = state().panel(panelId).orElse(null);
        if (panel == null) return "zu";
        if (panel.settings() instanceof FixedViews views) {
            String shown = perspectives.awaited(state(), panel, null).map(reference -> "(" + reference.symbol() + ")").orElseGet(() -> symbol(panelId));
            return chain(panel.group()) + shown + ": " + views.views().stream().map(view -> view.equals(views.view()) ? "[" + views.label(view) + "]" : views.label(view))
                    .collect(Collectors.joining(" "));
        }
        return panel.tabs().stream().map(tab -> {
            String shown = perspectives.awaited(state(), panel, tab.id()).map(reference -> "(" + reference.symbol() + ")")
                    .or(() -> state().selectionOf(panelId, tab.id()).map(selection -> selection.instrument().symbol())).orElse("-");
            return tab.id().equals(panel.tab()) ? "[" + chain(tab.group()) + shown + "]" : chain(tab.group()) + shown;
        }).collect(Collectors.joining(" "));
    }

    /** Everything the user sees of the windows: their tabs or what they show, and where they stand. */
    private Map<String, String> desk() {
        Map<String, String> desk = new TreeMap<>();
        for (PanelState panel : state().panels()) {
            String id = panel.panelId(), shown = panel.tabNames().isEmpty() ? chain(panel.group()) + symbol(id) : tabs(id);
            String place = state().inCenter(id) ? panel.undocked() ? "draußen " + panel.outside() : place(panel.bounds()) : state().placement(id) + (state().tools().isOpen(id) ? " offen" : "");
            desk.put(id, shown + " @ " + place + (panel.maximized() ? " groß" : "") + (panel.minimized() ? " unten" : ""));
        }
        return desk;
    }

    /** Only where the windows stand. */
    private static Map<String, String> places(Map<String, String> desk) {
        Map<String, String> places = new TreeMap<>(desk);
        places.replaceAll((id, shown) -> shown.substring(shown.indexOf(" @ ")));
        return places;
    }

    private static String place(PanelBounds bounds) {
        if (bounds == null) return "nirgends";
        PanelBounds place = bounds.in(1400, 900);
        return Math.round(place.x()) + "," + Math.round(place.y()) + " " + Math.round(place.width()) + "x" + Math.round(place.height());
    }

    /** Nothing is kept or waited for on behalf of a window or a tab that is not there or has no use for it. */
    private void nothingLeftOver() {
        List<String> keys = new ArrayList<>(state().selections().keySet());
        keys.addAll(perspectives.pendingSelections(state().perspectiveId()).keySet());
        for (String key : keys) {
            if (!PanelState.isOwnGroup(key)) continue;
            PanelState panel = state().panels().stream().filter(each -> each.keeps(key)).findFirst().orElse(null);
            assertNotNull(panel, () -> "nobody has a use for " + key);
            if (!PanelState.isTabGroup(key) && panel.kind().tabbed()) assertFalse(panel.linked(), "a linked tab in front shows what the others show");
        }
        for (PanelState panel : state().panels()) {
            if (panel.kind().tabbed()) assertEquals(panel.group(), panel.tab(panel.tab()).orElseThrow().group());
        }
        List<PanelBounds> places = state().panels().stream().filter(panel -> state().inCenter(panel.panelId()) && !panel.undocked())
                .map(panel -> Objects.requireNonNull(panel.bounds(), panel.panelId() + " has no place")).toList();
        assertFalse(places.isEmpty());
    }

    // ── The views of one window ────────────────────────────────

    @Test void aViewLeavesItsWindowAndBothShowTheSameCompany() {
        String chart = chart(sap), quote = quote(), company = window(PanelKind.COMPANY);
        run(new ConfigureCompany(company, CompanyTab.ANALYSTS));
        run(new ShowQuarters(company, true));
        String analysts = takeOut(company, "ANALYSTS");
        assertEquals("~SAP: Profil Bilanz Prognose Dividende [Kennzahlen]", tabs(company), "its neighbour comes to the front");
        assertEquals("~SAP: [Analysten]", tabs(analysts));
        assertEquals("Analysten", panel(analysts).label());
        assertEquals("Unternehmen", panel(company).label());
        assertTrue(((PanelSettings.CompanySettings) panel(analysts).settings()).quarters(), "with the settings of its window");
        assertTrue(state().inCenter(analysts));
        assertNotNull(panel(analysts).bounds());
        assertEquals("SAP", symbol(quote));

        // Both go along with the others, as the one window did.
        run(new AssignInstrument(chart, eon, listing(eon), null));
        assertEquals("~EOAN: [Analysten]", tabs(analysts));
        assertEquals("~EOAN: Profil Bilanz Prognose Dividende [Kennzahlen]", tabs(company));
        nothingLeftOver();
    }

    @Test void aViewBehindTheFrontLeavesTheFrontAsItIs() {
        chart(sap);
        String company = window(PanelKind.COMPANY), figures = takeOut(company, "FIGURES");
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Analysten", tabs(company));
        assertEquals("~SAP: [Kennzahlen]", tabs(figures));
    }

    @Test void theNewWindowHasTheLinkAndTheCompanyOfTheOldOne() {
        chart(sap);
        String company = window(PanelKind.COMPANY);
        run(new AssignInstrument(company, eon, listing(eon), null));
        String balance = takeOut(company, "BALANCE");
        assertEquals("xEOAN: [Bilanz]", tabs(balance));
        run(new AssignInstrument(balance, bmw, listing(bmw), null));
        assertEquals("xEOAN: [Profil] Prognose Dividende Analysten Kennzahlen", tabs(company), "from now on each has its own");

        run(new LinkPanel(company, RED.id()));
        String forecast = takeOut(company, "FORECAST");
        assertEquals("Rot EOAN: [Prognose]", tabs(forecast));
        run(new AssignInstrument(company, rwe, listing(rwe), null));
        assertEquals("Rot RWE: [Prognose]", tabs(forecast));
        // The window remembers what it showed before it was linked, and so does the one that came out of it.
        run(new LinkPanel(forecast, null));
        assertEquals("xEOAN: [Prognose]", tabs(forecast));
        nothingLeftOver();
    }

    @Test void aViewReturnsToItsPlaceAndTheEmptyWindowCloses() {
        chart(sap);
        String company = window(PanelKind.COMPANY), forecast = takeOut(company, "FORECAST"), analysts = takeOut(company, "ANALYSTS");
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals("~SAP: Profil Bilanz Dividende [Analysten] Kennzahlen", tabs(company), "it comes to the front");
        assertEquals("zu", tabs(analysts));
        assertEquals(company, state().frontWindow().orElseThrow().panelId());
        run(new MoveTab(forecast, "FORECAST", company, 0));
        assertEquals("~SAP: [Prognose] Profil Bilanz Dividende Analysten Kennzahlen", tabs(company), "or to the one it is dropped at");
        nothingLeftOver();
    }

    @Test void aViewShowsTheCompanyOfTheWindowItIsPutInto() {
        chart(sap);
        String first = window(PanelKind.COMPANY), second = own(PanelKind.COMPANY, eon);
        String analysts = takeOut(first, "ANALYSTS");
        assertEquals("Der Reiter passt nicht in dieses Fenster.", refused(new MoveTab(analysts, "ANALYSTS", second)), "it has one already");
        takeOut(second, "ANALYSTS");
        run(new MoveTab(analysts, "ANALYSTS", second));
        assertEquals("xEOAN: Profil Bilanz Prognose Dividende [Analysten] Kennzahlen", tabs(second));
        assertEquals("Der Reiter passt nicht in dieses Fenster.", refused(new MoveTab(first, "PROFILE", window(PanelKind.WARRANTS))));
    }

    @Test void onlyATabThatHasNeighboursCanBeTakenOut() {
        String chart = chart(sap), company = window(PanelKind.COMPANY), analysts = takeOut(company, "ANALYSTS"), warrants = window(PanelKind.WARRANTS);
        assertEquals("Der einzige Reiter hat schon ein eigenes Fenster.", refused(new TakeOutTab(analysts, "ANALYSTS")));
        assertEquals("Der einzige Reiter hat schon ein eigenes Fenster.", refused(new TakeOutTab(warrants, panel(warrants).tab())));
        assertEquals("Reiter nicht gefunden: ANALYSTS", refused(new TakeOutTab(company, "ANALYSTS")));
        assertEquals("Dieses Fenster hat keine Reiter.", refused(new TakeOutTab(chart, "ANALYSTS")));
        assertEquals("Fenster nicht gefunden: weg", refused(new TakeOutTab("weg", "ANALYSTS")));
        assertEquals("Fenster nicht gefunden: weg", refused(new MoveTab(company, "PROFILE", "weg")));
        assertEquals("Der Reiter „Analysten“ steht in einem anderen Fenster.", refused(new ConfigureCompany(company, CompanyTab.ANALYSTS)));
    }

    @Test void theOrderOfTheTabsIsTheUsers() {
        chart(sap);
        String company = window(PanelKind.COMPANY);
        run(new MoveTab(company, "FIGURES", company, 0));
        assertEquals("~SAP: Kennzahlen [Profil] Bilanz Prognose Dividende Analysten", tabs(company), "what is in front stays in front");
        assertEquals("Reiter „Kennzahlen“ verschoben", newest());
        run(new MoveTab(company, "PROFILE", company, 5));
        assertEquals("~SAP: Kennzahlen Bilanz Prognose Dividende Analysten [Profil]", tabs(company));
        undo();
        undo();
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Analysten Kennzahlen", tabs(company));
        run(new MoveTab(company, "BALANCE", company, 1));
        assertNull(newest(), "a tab that stays where it was is no step");

        String warrants = window(PanelKind.WARRANTS), first = panel(warrants).tab();
        tab(warrants, eon);
        tab(warrants, bmw);
        run(new MoveTab(warrants, first, warrants, 9));
        assertEquals("xEOAN [xBMW] ~SAP", tabs(warrants));
        assertEquals("Reiter „SAP SE“ verschoben", newest());
        undo();
        assertEquals("~SAP xEOAN [xBMW]", tabs(warrants));
        nothingLeftOver();
    }

    // ── A window with views is closed ──────────────────────────

    @Test void aClosedWindowGivesItsViewsToTheOneThatLacksThem() {
        chart(sap);
        String company = window(PanelKind.COMPANY), analysts = takeOut(company, "ANALYSTS"), figures = takeOut(company, "FIGURES");
        Map<String, String> before = desk();
        run(new ClosePanel(analysts));
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Analysten", tabs(company), "back where it was, and what the user looks at stays");
        assertEquals("~SAP: [Kennzahlen]", tabs(figures), "the one with the most views takes it");
        assertEquals("Analysten „SAP SE“ geschlossen", newest());
        undo();
        assertEquals(before, desk());

        // The other way round the small window becomes a whole one: no view is ever gone.
        run(new ClosePanel(analysts));
        run(new ClosePanel(company));
        assertEquals("~SAP: Profil Bilanz Prognose Dividende Analysten [Kennzahlen]", tabs(figures));
        undo();
        undo();
        assertEquals(before, desk());
        nothingLeftOver();
    }

    @Test void aWindowWithAllItsViewsTakesThemAlong() {
        chart(sap);
        String first = window(PanelKind.COMPANY), second = window(PanelKind.COMPANY), analysts = takeOut(first, "ANALYSTS");
        run(new ClosePanel(second));
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Kennzahlen", tabs(first), "its view stands in the other window");
        assertEquals("~SAP: [Analysten]", tabs(analysts));
    }

    @Test void aViewGoesFirstToTheWindowWithTheSameLink() {
        chart(sap);
        String linked = window(PanelKind.COMPANY), own = own(PanelKind.COMPANY, eon);
        takeOut(linked, "FIGURES");
        takeOut(linked, "ANALYSTS");
        String its = takeOut(own, "ANALYSTS");
        run(new ClosePanel(its));
        assertEquals("xEOAN: [Profil] Bilanz Prognose Dividende Analysten Kennzahlen", tabs(own));
    }

    @Test void ofTwoUnlinkedWindowsTheOneThatShowsTheSameShareTakesTheView() {
        chart(sap);
        String first = own(PanelKind.COMPANY, eon), second = own(PanelKind.COMPANY, bmw);
        String its = takeOut(first, "ANALYSTS"), figures = takeOut(first, "FIGURES"), others = takeOut(second, "ANALYSTS");
        assertEquals(List.of(first, figures, second), homes(its, "ANALYSTS"), "although the last one has more of them");
        assertEquals(List.of(second, first, figures), homes(others, "ANALYSTS"));
        run(new ClosePanel(its));
        assertEquals("xEOAN: [Profil] Bilanz Prognose Dividende Analysten", tabs(first));
        assertEquals("xBMW: [Profil] Bilanz Prognose Dividende Kennzahlen", tabs(second));
        assertEquals(List.of(second, figures), homes(others, "ANALYSTS"));
    }

    @Test void aSearchGoesBackToTheWindowWithTheMostOfThem() {
        chart(sap);
        String first = window(PanelKind.WARRANTS), second = window(PanelKind.WARRANTS), third = window(PanelKind.WARRANTS), last = window(PanelKind.WARRANTS);
        tab(first, eon);
        assertEquals(List.of(first, third, second), homes(last, panel(last).tab()), "else to the one in front");
        run(new FocusPanel(second));
        assertEquals(List.of(first, second, third), homes(last, panel(last).tab()));
        assertEquals(second, state().turnedTo().orElseThrow().panelId());
        run(new MinimizePanel(second, true));
        assertEquals(last, state().turnedTo().orElseThrow().panelId(), "what is on screen counts");
    }

    private List<String> homes(String panelId, String tab) {
        return state().homes(panel(panelId), tab).stream().map(PanelState::panelId).toList();
    }

    // ── The entries that lead to a view ────────────────────────

    @Test void anEntryLeadsToTheWindowThatHasItsView() {
        chart(sap);
        String company = window(PanelKind.COMPANY), analysts = takeOut(company, "ANALYSTS");
        assertEquals(analysts, run(OpenPanel.named(PanelKind.ANALYSTS)).reference());
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Kennzahlen", tabs(company), "it need not be turned");
        assertEquals(company, run(OpenPanel.named(PanelKind.FUNDAMENTAL_CHART)).reference());
        assertEquals("~SAP: Profil Bilanz Prognose Dividende [Kennzahlen]", tabs(company));
        assertEquals(company, run(OpenPanel.named(PanelKind.COMPANY)).reference(), "the window with the most views goes by the name of all");
        assertEquals(company, state().panelOfKind(PanelKind.COMPANY).orElseThrow().panelId());
        assertEquals(analysts, state().panelOfKind(PanelKind.ANALYSTS).orElseThrow().panelId());
        run(new ShowTool("analysts", true));
        assertEquals(analysts, state().frontWindow().orElseThrow().panelId());

        // A linked one is asked for, and the only window with that view has a colour: a whole new one opens.
        run(new LinkPanel(analysts, RED.id()));
        String fresh = run(OpenPanel.named(PanelKind.ANALYSTS)).reference();
        assertEquals("~SAP: Profil Bilanz Prognose Dividende [Analysten] Kennzahlen", tabs(fresh));
        assertEquals(6, panel(run(OpenPanel.fresh(PanelKind.COMPANY)).reference()).tabNames().size(), "the menu opens a whole one");
    }

    @Test void theArrangementOfTheTemplateHasOneWholeWindow() {
        saved.set(PerspectiveSet.empty());
        start(Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        String id = perspectives.ids().stream().filter(each -> perspectives.workspace(each).orElseThrow().state().panels().stream()
                .anyMatch(panel -> panel.kind() == PanelKind.COMPANY)).findFirst().orElseThrow();
        run(new ActivatePerspective(id));
        run(new PlaceWindows(id, 1400, 900, 0, true));
        pick(sap);
        String company = state().panelOfKind(PanelKind.COMPANY).orElseThrow().panelId();
        run(new MoveTab(company, "FIGURES", company, 0));
        takeOut(company, "ANALYSTS");
        Map<String, String> before = desk();
        run(new ResetPerspective(id));
        assertEquals(1, state().panels().stream().filter(panel -> panel.kind() == PanelKind.COMPANY).count());
        assertEquals("~SAP: Kennzahlen [Profil] Bilanz Prognose Dividende Analysten", tabs(company), "in the user's order");
        undo();
        assertEquals(before, desk());
    }

    // ── Tabs with a share of their own ─────────────────────────

    @Test void aTabTakesItsShareAlongAndTheOneLeftBehindKeepsItsOwn() {
        String quote = quote(), chart = chart(sap), warrants = window(PanelKind.WARRANTS);
        String fixed = tab(warrants, eon);
        assertEquals("~SAP [xEOAN]", tabs(warrants));
        String out = takeOut(warrants, fixed);
        assertEquals("[xEOAN]", tabs(out));
        assertEquals("[xSAP]", tabs(warrants), "a plain chain would show the same as the new window with the next click");
        assertEquals("EOAN", symbol(quote), "the others go by the tab as before");
        run(new FocusPanel(warrants));
        assertEquals("[xEOAN]", tabs(out));
        assertEquals("SAP", symbol(quote));
        run(new FocusPanel(chart));
        run(new FocusPanel(out));
        assertEquals("[xSAP]", tabs(warrants));
        assertEquals(fixed, panel(out).tab(), "it is still the same tab");
        nothingLeftOver();
    }

    @Test void aLinkedTabIsCrossedOutToo() {
        chart(sap);
        String quote = quote(), warrants = window(PanelKind.WARRANTS), linked = panel(warrants).tab();
        tab(warrants, eon);
        run(new ShowTab(warrants, linked));
        assertEquals("[~SAP] xEOAN", tabs(warrants));
        String out = takeOut(warrants, linked);
        assertEquals("[xSAP]", tabs(out));
        assertEquals("[xEOAN]", tabs(warrants));
        assertEquals("SAP", symbol(quote));
        nothingLeftOver();
    }

    @Test void whereBothShowTheSameEveryChainStaysAsItIs() {
        String chart = chart(sap), warrants = window(PanelKind.WARRANTS);
        String second = run(new OpenTab(warrants)).reference();
        assertEquals("~SAP [~SAP]", tabs(warrants));
        String out = takeOut(warrants, second);
        assertEquals("[~SAP]", tabs(warrants));
        assertEquals("[~SAP]", tabs(out));
        run(new AssignInstrument(chart, eon, listing(eon), null));
        assertEquals("[~EOAN]", tabs(warrants));
        assertEquals("[~EOAN]", tabs(out));

        String third = run(new OpenTab(warrants)).reference();
        run(new LinkTab(warrants, third, RED.id()));
        String red = takeOut(warrants, third);
        assertEquals("[Rot EOAN]", tabs(red));
        assertEquals("[~EOAN]", tabs(warrants), "a colour is never taken away");
        nothingLeftOver();
    }

    @Test void theOtherTabsOfTheWindowKeepWhatTheyShowed() {
        chart(sap);
        String warrants = window(PanelKind.WARRANTS), first = panel(warrants).tab(), second = tab(warrants, eon);
        run(new LinkTab(warrants, second, FOCUS_GROUP));
        String third = tab(warrants, bmw);
        assertEquals("~SAP ~EOAN [xBMW]", tabs(warrants));
        String out = takeOut(warrants, third);
        assertEquals("[xBMW]", tabs(out));
        assertEquals("xSAP [xEOAN]", tabs(warrants), "also the one behind, which had kept a share of its own");
        undo();
        assertEquals("~SAP ~EOAN [xBMW]", tabs(warrants));
        run(new ShowTab(warrants, first));
        assertEquals("[~SAP] ~EOAN xBMW", tabs(warrants));
        nothingLeftOver();
    }

    @Test void aTabGoesIntoAnotherWindowOfItsKind() {
        String quote = quote();
        chart(sap);
        String second = window(PanelKind.WARRANTS), bmws = tab(second, bmw), first = window(PanelKind.WARRANTS);
        run(new AssignInstrument(first, sap, listing(sap), null));
        String eons = tab(first, eon);
        assertEquals("xSAP [xEOAN]", tabs(first));
        assertEquals("~EOAN [xBMW]", tabs(second));
        run(new MoveTab(first, eons, second, 1));
        assertEquals("~EOAN [xEOAN] xBMW", tabs(second));
        assertEquals("[xSAP]", tabs(first));
        assertEquals("EOAN", symbol(quote));
        // Its last tab: the window closes. Both had one of the same name, of which one gets another.
        String last = panel(first).tab();
        assertTrue(panel(second).tabNames().contains(last));
        run(new MoveTab(first, last, second));
        assertEquals("~EOAN xEOAN xBMW [xSAP]", tabs(second), "no tab of its window changes because of it, not even a linked one");
        assertEquals("zu", tabs(first));
        assertEquals("SAP", symbol(quote));
        assertEquals(4, panel(second).tabNames().stream().distinct().count());
        run(new ShowTab(second, bmws));
        assertEquals("~EOAN xEOAN [xBMW] xSAP", tabs(second));
        assertEquals("Der Reiter passt nicht in dieses Fenster.", refused(new MoveTab(second, bmws, window(PanelKind.CERTIFICATES))));
        nothingLeftOver();
    }

    @Test void aLinkedTabBringsWhatItHadKeptIntoTheOtherWindow() {
        String chart = chart(sap), quote = quote(), second = own(PanelKind.WARRANTS, eon);
        run(new FocusPanel(chart));
        String first = window(PanelKind.WARRANTS), linked = panel(first).tab();
        Listing elsewhere = new Listing(new ListingId(sap.id() + ".TGT"), sap.id(), "TGT", "TGT", "EUR", null);
        run(new OpenTab(first, sap, elsewhere));
        assertEquals("~SAP [xSAP]", tabs(first));
        assertEquals(elsewhere, state().selectionOf(quote).orElseThrow().listing());
        run(new MoveTab(first, linked, second));
        assertEquals("xEOAN [~SAP]", tabs(second), "both show the same share, so the chain stays");
        assertEquals("[xSAP]", tabs(first));
        assertEquals(listing(sap), state().selectionOf(quote).orElseThrow().listing(), "the place it is traded at comes along");
        assertEquals(elsewhere, state().selectionOf(first).orElseThrow().listing());
        undo();
        assertEquals("~SAP [xSAP]", tabs(first));
        assertEquals("[xEOAN]", tabs(second));
        run(new MoveTab(first, linked, second));
        run(new AssignInstrument(chart, bmw, listing(bmw), null));
        assertEquals("xEOAN [~BMW]", tabs(second));
        nothingLeftOver();
    }

    @Test void aSearchClosesWithItsWindow() {
        chart(sap);
        String warrants = window(PanelKind.WARRANTS), out = takeOut(warrants, tab(warrants, eon));
        run(new ClosePanel(out));
        assertEquals("[xSAP]", tabs(warrants));
        undo();
        assertEquals("[xEOAN]", tabs(out));
        undo();
        assertEquals("~SAP [xEOAN]", tabs(warrants));
        assertEquals("zu", tabs(out));
        nothingLeftOver();
    }

    // ── Where the new window stands ────────────────────────────

    @Test void theNewWindowTakesFreeRoomOrAPartOfTheOneItCameFrom() {
        chart(sap);
        String company = window(PanelKind.COMPANY);
        run(new MovePanel(company, new PanelBounds(0, 0, 700, 900, 1400, 900)));
        String chart = state().panelOfKind(PanelKind.CHART).orElseThrow().panelId();
        run(new MovePanel(chart, new PanelBounds(700, 0, 700, 450, 1400, 900)));
        String analysts = takeOut(company, "ANALYSTS");
        assertEquals("700,450 700x450", place(panel(analysts).bounds()), "the free corner");
        undo();
        run(new MovePanel(chart, new PanelBounds(700, 0, 700, 900, 1400, 900)));
        String again = takeOut(company, "ANALYSTS");
        assertEquals("700,0 700x900", place(panel(chart).bounds()), "no other window gives anything");
        PanelBounds left = panel(company).bounds().in(1400, 900), right = panel(again).bounds().in(1400, 900);
        assertFalse(left.overlaps(right));
        assertEquals(700 * 900, left.width() * left.height() + right.width() * right.height(), 1);
        undo();
        assertEquals("0,0 700x900", place(panel(company).bounds()));
    }

    @Test void aWindowGivesHalfOfItsPlaceAtTheSideTheUserPointsAt() {
        String chart = chart(sap), company = window(PanelKind.COMPANY);
        run(new MovePanel(chart, new PanelBounds(0, 0, 800, 900, 1400, 900)));
        run(new MovePanel(company, new PanelBounds(800, 0, 600, 900, 1400, 900)));
        Map<Side, String> halves = Map.of(Side.LEFT, "0,0 400x900", Side.RIGHT, "400,0 400x900", Side.ABOVE, "0,0 800x450", Side.BELOW, "0,450 800x450");
        Map<String, String> before = desk();
        for (Side side : Side.values()) {
            TakeOutTab command = new TakeOutTab(company, "ANALYSTS", new WindowPlace.Beside(chart, side));
            assertEquals(halves.get(side), place(bus.placeOf(command).orElseThrow()));
            assertEquals(before, desk(), "asking changes nothing");
            String analysts = run(command).reference();
            assertEquals(halves.get(side), place(panel(analysts).bounds()));
            assertEquals("800,0 600x900", place(panel(company).bounds()));
            assertFalse(panel(chart).bounds().in(1400, 900).overlaps(panel(analysts).bounds().in(1400, 900)));
            assertEquals("Reiter „Analysten“ herausgelöst", newest());
            undo();
            assertEquals(before, desk());
        }
        // Too low for two on top of each other: it goes where there is room.
        run(new MovePanel(chart, new PanelBounds(0, 0, 800, 400, 1400, 900)));
        assertEquals("0,400 800x500", place(bus.placeOf(new TakeOutTab(company, "ANALYSTS", new WindowPlace.Beside(chart, Side.BELOW))).orElseThrow()));
        // Its own window shares its place as well.
        String analysts = run(new TakeOutTab(company, "ANALYSTS", new WindowPlace.Beside(company, Side.LEFT))).reference();
        assertEquals("800,0 300x900", place(panel(analysts).bounds()));
        assertEquals("1100,0 300x900", place(panel(company).bounds()));
    }

    @Test void besideAWindowThatIsTooSmallForTwoTheOthersMakeRoom() {
        run(new PlaceWindows("test", 1046, 695, 0, true));
        String chart = chart(sap), warrants = window(PanelKind.WARRANTS), certificates = window(PanelKind.CERTIFICATES);
        tab(warrants, eon);
        Map<String, String> before = desk();
        TakeOutTab command = new TakeOutTab(warrants, panel(warrants).frontTab(), new WindowPlace.Beside(chart, Side.RIGHT));
        PanelBounds expected = bus.placeOf(command).orElseThrow();
        String apart = run(command).reference();
        assertEquals(expected, panel(apart).bounds());
        assertTrue(panel(apart).bounds().x() >= panel(chart).bounds().right() && panel(apart).bounds().y() == panel(chart).bounds().y(), "beside the chart: " + desk());
        for (String one : List.of(chart, warrants, certificates)) {
            assertFalse(panel(one).bounds().in(1046, 695).overlaps(panel(apart).bounds().in(1046, 695)), desk().toString());
        }
        undo();
        assertEquals(before, desk());
    }

    @Test void aWindowThatFillsTheAreaIsDividedAsItStandsThere() {
        chart(sap);
        String company = window(PanelKind.COMPANY);
        run(new MaximizePanel(company, true));
        Map<String, String> before = desk();
        String analysts = run(new TakeOutTab(company, "ANALYSTS", new WindowPlace.Beside(company, Side.RIGHT))).reference();
        assertEquals("700,0 700x900", place(panel(analysts).bounds()));
        assertEquals("0,0 700x900", place(panel(company).bounds()));
        assertFalse(panel(company).maximized());
        undo();
        assertEquals(before, desk());
    }

    @Test void theNewWindowGoesToTheSideOrOutside() {
        chart(sap);
        String company = window(PanelKind.COMPANY), tools = window(PanelKind.WATCHLIST);
        run(new MoveTool(tools, "RIGHT_TOP", 0));
        List<String> slot = state().tools().order().get("RIGHT_TOP");
        assertEquals(tools, slot.getFirst());
        Map<String, String> before = desk();
        String analysts = run(new TakeOutTab(company, "ANALYSTS", new WindowPlace.Slot("RIGHT_TOP", 1))).reference();
        assertEquals(List.of(tools, analysts), state().tools().order().get("RIGHT_TOP").subList(0, 2));
        assertEquals(slot.size() + 1, state().tools().order().get("RIGHT_TOP").size());
        assertTrue(state().tools().isOpen(analysts));
        undo();
        assertEquals(before, desk(), "the watchlist is open there again");

        WindowPlacement screen = new WindowPlacement(-1500, 80, 900, 600, false);
        TakeOutTab outside = new TakeOutTab(company, "ANALYSTS", new WindowPlace.Outside(screen));
        assertTrue(bus.placeOf(outside).isEmpty());
        String other = run(outside).reference();
        assertTrue(panel(other).undocked());
        assertEquals(screen, panel(other).outside());
        run(new UndockPanel(other, false));
        assertNotNull(panel(other).bounds(), "it gets a place when it comes in");
        undo();
        assertEquals("zu", tabs(other));
        assertEquals("~SAP: [Profil] Bilanz Prognose Dividende Analysten Kennzahlen", tabs(company));
        nothingLeftOver();
    }

    @Test void aTabFromOutsideComesInWhereItIsLetGo() {
        String chart = chart(sap), company = window(PanelKind.COMPANY);
        WindowPlacement screen = new WindowPlacement(1500, 80, 900, 600, false);
        run(new UndockPanel(company, true));
        run(new PlaceOutside(company, screen));
        assertTrue(bus.placeOf(new TakeOutTab(company, "PROFILE")).isEmpty(), "of its own accord it stays with the others");
        assertTrue(panel(takeOut(company, "PROFILE")).undocked());

        TakeOutTab free = new TakeOutTab(company, "ANALYSTS", new WindowPlace.Middle());
        PanelBounds expected = bus.placeOf(free).orElseThrow();
        String analysts = run(free).reference();
        assertFalse(panel(analysts).undocked());
        assertEquals(expected, panel(analysts).bounds());

        TakeOutTab beside = new TakeOutTab(company, "DIVIDENDS", new WindowPlace.Beside(chart, Side.RIGHT));
        expected = bus.placeOf(beside).orElseThrow();
        String dividend = run(beside).reference();
        assertFalse(panel(dividend).undocked());
        assertEquals(expected, panel(dividend).bounds());
        assertTrue(panel(company).undocked());
        assertEquals(screen, panel(company).outside());
    }

    @Test void theRoomKeptForAWindowOutsideIsUsedAgainOnceItsLastTabIsBack() {
        chart(sap);
        String company = window(PanelKind.COMPANY), whole = place(panel(company).bounds()), analysts = takeOut(company, "ANALYSTS");
        String divided = place(panel(company).bounds());
        assertNotEquals(whole, divided);
        run(new UndockPanel(analysts, true));
        assertEquals(divided, place(panel(company).bounds()), "its room waits for it");
        Map<String, String> before = desk();
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals(whole, place(panel(company).bounds()));
        undo();
        assertEquals(before, desk());
        run(new UndockPanel(analysts, false));
        assertEquals(divided, place(panel(company).bounds()));
        assertFalse(panel(company).bounds().in(1400, 900).overlaps(panel(analysts).bounds().in(1400, 900)));
    }

    @Test void whoPutsATabBackFindsTheOtherWindowsAsTheyWere() {
        // So little room that all of them move together for one more.
        run(new PlaceWindows("test", 760, 787, 0, true));
        String chart = chart(sap), quote = window(PanelKind.QUOTE), calendar = window(PanelKind.EVENT_CALENDAR), company = window(PanelKind.COMPANY);
        run(new MovePanel(chart, PanelBounds.share(0, 0, 0.42, 0.62)));
        run(new MovePanel(company, PanelBounds.share(0.42, 0, 0.58, 0.62)));
        run(new MovePanel(quote, PanelBounds.share(0, 0.62, 0.4, 0.38)));
        run(new MovePanel(calendar, PanelBounds.share(0.4, 0.62, 0.6, 0.38)));
        Map<String, String> before = places(desk());
        String analysts = takeOut(company, "ANALYSTS");
        Map<String, String> apart = places(desk());
        for (String window : List.of(chart, quote, calendar)) assertNotEquals(before.get(window), apart.get(window), "it made room");
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals(before, places(desk()));
        undo();
        assertEquals(apart, places(desk()));
        run(new ClosePanel(analysts));
        assertEquals(before, places(desk()), "closed is as good as put back");

        // Two of them, one after the other.
        analysts = takeOut(company, "ANALYSTS");
        apart = places(desk());
        String figures = takeOut(company, "FIGURES");
        run(new MoveTab(figures, "FIGURES", company));
        assertEquals(apart, places(desk()));
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals(before, places(desk()));

        // One that filled the area does so again, and the window at the side is open again that had to go.
        run(new MaximizePanel(company, true));
        before = places(desk());
        run(new MoveTab(takeOut(company, "ANALYSTS"), "ANALYSTS", company));
        assertEquals(before, places(desk()));
        assertTrue(panel(company).maximized());
        run(new MaximizePanel(company, false));
        String list = window(PanelKind.WATCHLIST);
        run(new MoveTool(list, "RIGHT_TOP", 0));
        before = places(desk());
        analysts = run(new TakeOutTab(company, "ANALYSTS", new WindowPlace.Slot("RIGHT_TOP", 0))).reference();
        assertFalse(state().tools().isOpen(list));
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals(before, places(desk()));
        assertTrue(state().tools().isOpen(list));
    }

    @Test void whatTheUserHasMovedSinceStaysWhenATabGoesBack() {
        run(new PlaceWindows("test", 760, 787, 0, true));
        String chart = chart(sap), quote = window(PanelKind.QUOTE), company = window(PanelKind.COMPANY), analysts = takeOut(company, "ANALYSTS");
        PanelBounds chosen = new PanelBounds(40, 30, 500, 400, 760, 787);
        run(new MovePanel(chart, chosen));
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals(place(chosen), place(panel(chart).bounds()));

        // Filling the area is no other place; a window that does so now goes on doing it.
        run(new MovePanel(chart, new PanelBounds(0, 0, 760, 300, 760, 787)));
        String before = place(panel(quote).bounds());
        analysts = takeOut(company, "ANALYSTS");
        run(new MaximizePanel(chart, true));
        run(new ClosePanel(analysts));
        assertTrue(panel(chart).maximized());
        assertEquals(before, place(panel(quote).bounds()));
    }

    @Test void aWindowAtTheSideGivesATabToTheMiddle() {
        chart(sap);
        String company = window(PanelKind.COMPANY);
        run(new MoveTool(company, "RIGHT_TOP", 0));
        String analysts = takeOut(company, "ANALYSTS");
        assertTrue(state().inCenter(analysts));
        assertTrue(state().tools().isOpen(company));
        run(new MoveTab(analysts, "ANALYSTS", company));
        assertEquals("~SAP: Profil Bilanz Prognose Dividende [Analysten] Kennzahlen", tabs(company));
        run(new ShowTool(company, false));
        undo();
        assertEquals("~SAP: [Analysten]", tabs(analysts));
    }

    // ── A restart, and the time before the login ───────────────

    @Test void everythingIsStillThereAfterARestart() {
        chart(sap);
        String company = window(PanelKind.COMPANY), warrants = window(PanelKind.WARRANTS);
        run(new MoveTab(company, "DIVIDENDS", company, 0));
        takeOut(company, "ANALYSTS");
        takeOut(warrants, tab(warrants, eon));
        List<String> before = state().panels().stream().map(panel -> desk().get(panel.panelId())).toList();
        restart();
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(before, state().panels().stream().map(panel -> desk().get(panel.panelId())).toList());
        nothingLeftOver();
    }

    @Test void whatIsNotLookedUpYetGoesAlong() {
        chart(sap);
        String company = own(PanelKind.COMPANY, bmw);
        run(new FocusPanel(state().panelOfKind(PanelKind.CHART).orElseThrow().panelId()));
        String warrants = window(PanelKind.WARRANTS);
        tab(warrants, eon);
        assertEquals("~SAP [xEOAN]", tabs(warrants));
        assertEquals("xBMW: [Profil] Bilanz Prognose Dividende Analysten Kennzahlen", tabs(company));
        restart();
        warrants = state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId();
        company = state().panelOfKind(PanelKind.COMPANY).orElseThrow().panelId();
        assertEquals("~(SAP) [x(EOAN)]", tabs(warrants));
        String out = takeOut(warrants, panel(warrants).tab()), analysts = takeOut(company, "ANALYSTS");
        assertEquals("[x(SAP)]", tabs(warrants));
        assertEquals("[x(EOAN)]", tabs(out));
        assertEquals("x(BMW): [Analysten]", tabs(analysts));
        undo();
        undo();
        assertEquals("~(SAP) [x(EOAN)]", tabs(warrants));
        out = takeOut(warrants, panel(warrants).tab());
        analysts = takeOut(company, "ANALYSTS");
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("[xSAP]", tabs(warrants));
        assertEquals("[xEOAN]", tabs(out));
        assertEquals("xBMW: [Analysten]", tabs(analysts));
        assertEquals("xBMW: [Profil] Bilanz Prognose Dividende Kennzahlen", tabs(company));
        nothingLeftOver();
    }

    // ── Taking back ────────────────────────────────────────────

    @Test void aTabComesBackWithWhatTheUserDidSince() {
        String chart = chart(sap), quote = quote(), warrants = window(PanelKind.WARRANTS), fixed = tab(warrants, eon);
        String out = takeOut(warrants, fixed);
        assertEquals("Reiter „E.ON SE“ herausgelöst", newest());
        run(new AssignInstrument(out, bmw, listing(bmw), null));
        run(new AssignInstrument(warrants, rwe, listing(rwe), null));
        undo();
        assertEquals("xRWE [xBMW]", tabs(warrants), "a share he chose stays, and so does the chain he crossed out with it");
        assertEquals("BMW", symbol(quote));
        assertEquals("SAP", symbol(chart));
        assertNull(newest());

        // Closed on its own since, it cannot come back any more.
        String again = takeOut(warrants, fixed);
        run(new ClosePanel(again, true));
        CommandResult nothing = bus.execute(new Undo()).join();
        assertFalse(nothing.ok());
        assertEquals("[xRWE]", tabs(warrants));
        nothingLeftOver();
    }

    @Test void whatWasChosenForAllSinceStaysToo() {
        chart(sap);
        String quote = quote(), warrants = window(PanelKind.WARRANTS), linked = panel(warrants).tab(), fixed = tab(warrants, eon);
        run(new ShowTab(warrants, linked));
        String out = takeOut(warrants, fixed);
        assertEquals("[xSAP]", tabs(warrants));
        assertEquals("EOAN", symbol(quote), "its window is the one the user works in");
        undo();
        assertEquals("[~SAP] xEOAN", tabs(warrants));
        assertEquals("SAP", symbol(quote));
        takeOut(warrants, fixed);
        pick(bmw);
        undo();
        assertEquals("[~BMW] xEOAN", tabs(warrants));
        assertEquals("BMW", symbol(quote));
        nothingLeftOver();
    }

    /**
     * Hundreds of ways to use the tabs, with the login and before it: every view stands somewhere, nothing is left over, and
     * each step can be taken back.
     */
    @Test void everyStepCanBeTakenBackWhateverCameBeforeIt() {
        for (int seed = 0; seed < 6; seed++) {
            if (seed > 0) open();
            anyWay(new Random(seed), seed % 3 == 2);
            perspectives.close();
        }
    }

    private void anyWay(Random random, boolean beforeTheLogin) {
        chart(sap);
        quote();
        window(PanelKind.COMPANY);
        String warrants = window(PanelKind.WARRANTS);
        tab(warrants, eon);
        run(new LinkTab(warrants, tab(warrants, bmw), FOCUS_GROUP));
        List<Instrument> shares = List.of(sap, eon, bmw, rwe);
        List<String> done = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            if (beforeTheLogin && i == 60) restart();
            if (beforeTheLogin && i == 250) bus.connectionChanged(ConnectionState.CONNECTED);
            List<PanelState> windows = state().panels().stream().filter(panel -> !panel.tabNames().isEmpty()).toList();
            PanelState from = windows.get(random.nextInt(windows.size()));
            String id = from.panelId(), tab = from.tabNames().get(random.nextInt(from.tabNames().size()));
            List<PanelState> middle = state().panels().stream().filter(panel -> state().inCenter(panel.panelId())).toList();
            WindowPlace place = switch (random.nextInt(7)) {
                case 0 -> new WindowPlace.Free();
                case 3 -> new WindowPlace.Middle();
                case 1 -> new WindowPlace.Slot(ToolArrangement.SLOTS.get(random.nextInt(4)), 0);
                case 2 -> new WindowPlace.Outside(random.nextBoolean() ? null : new WindowPlacement(random.nextInt(3000) - 1000, random.nextInt(500), 800, 500, false));
                default -> new WindowPlace.Beside(middle.get(random.nextInt(middle.size())).panelId(), Side.values()[random.nextInt(4)]);
            };
            List<PanelState> fitting = windows.stream().filter(panel -> panel.takes(from, tab)).toList();
            String to = fitting.isEmpty() ? id : fitting.get(random.nextInt(fitting.size())).panelId();
            WorkspaceCommand command = switch (random.nextInt(14)) {
                case 0, 1, 2 -> new TakeOutTab(id, tab, place);
                case 3, 4, 5 -> new MoveTab(id, tab, to, random.nextInt(4) - 1);
                case 6 -> new MoveTab(id, tab, id, random.nextInt(4));
                case 7 -> new ClosePanel(id);
                case 8 -> from.kind().tabbed() ? new ShowTab(id, tab) : new ConfigureCompany(id, CompanyTab.valueOf(tab));
                case 9 -> new AssignInstrument(id, shares.get(random.nextInt(4)), null, null);
                case 10 -> {
                    String group = random.nextBoolean() ? FOCUS_GROUP : random.nextBoolean() ? RED.id() : null;
                    // A tab behind that gets the plain chain while another window leads keeps what it shows until the next click, and that
                    // one may be taken back: then it stays with the others.
                    yield from.kind().tabbed() ? new LinkTab(id, group == FOCUS_GROUP ? from.tab() : tab, group) : new LinkPanel(id, group);
                }
                case 11 -> new MoveTool(id, random.nextBoolean() ? ToolArrangement.CENTER : ToolArrangement.SLOTS.get(random.nextInt(4)), 0);
                case 12 -> state().inCenter(id) && random.nextBoolean() ? new MinimizePanel(id, true) : new MaximizePanel(id, random.nextBoolean());
                default -> from.kind().tabbed() ? random.nextBoolean() ? new CloseTab(id, tab) : new OpenTab(id) : new UndockPanel(id, random.nextBoolean());
            };
            if (windows.size() > 8 && command instanceof TakeOutTab) continue;
            // At least one window of either kind stays, so that there is something to do.
            if (command instanceof ClosePanel && windows.stream().filter(panel -> panel.kind() == from.kind()).count() < 2) continue;
            // The user has the window before their eyes and clicks into it.
            if (!state().inCenter(id)) run(new ShowTool(id, true));
            run(new FocusPanel(id));
            Map<String, String> before = desk();
            UndoHistory.Step newest = perspectives.history().newest().orElse(null);
            done.add(command.toString());
            if (!bus.execute(command).join().ok()) continue;
            nothingLeftOver();
            for (CompanyTab view : CompanyTab.values()) {
                assertTrue(state().panels().stream().anyMatch(panel -> panel.tabNames().contains(view.name())), () -> view + " is gone after " + done.getLast());
            }
            UndoHistory.Step step = perspectives.history().newest().orElse(null);
            if (step == null || step == newest || !(command instanceof TakeOutTab || command instanceof MoveTab || command instanceof ClosePanel)) continue;
            Map<String, String> after = desk();
            undo();
            nothingLeftOver();
            // A linked tab behind goes along with the next click, also with that into a window that comes back.
            UnaryOperator<Map<String, String>> compared = command instanceof ClosePanel ? TabMoveTest::places : UnaryOperator.identity();
            assertEquals(compared.apply(before), compared.apply(desk()), () -> "step " + done.size() + " " + done.getLast() + "\nafter it: " + after);
            if (random.nextBoolean()) {
                String made = bus.execute(command).join().reference();
                if (command instanceof TakeOutTab && random.nextBoolean()) {
                    run(random.nextBoolean() ? new ClosePanel(made) : new MoveTab(made, panel(made).frontTab(), id));
                    assertEquals(places(before), places(desk()), () -> "put back after step " + done.size() + " " + done.getLast());
                }
            }
            nothingLeftOver();
        }
        assertTrue(done.size() > 200, "only " + done.size());
    }
}
