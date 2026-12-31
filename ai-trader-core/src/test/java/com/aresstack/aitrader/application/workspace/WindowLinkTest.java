package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsPeriod;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.workspace.ColourGroup.BLUE;
import static com.aresstack.aitrader.application.workspace.ColourGroup.RED;
import static com.aresstack.aitrader.application.workspace.ColourGroup.YELLOW;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The chain in the title of a window: without a colour the window follows the one with the focus, with a colour
 * it shows what the colour shows, crossed out it has an instrument of its own.
 */
class WindowLinkTest {
    /** No template is new to the user, so what he had open last is in front. */
    private static final List<String> INTRODUCED = PerspectiveTemplates.all().stream().map(WorkspaceConfiguration::id).toList();

    private final Instrument sap = new Instrument("DE0007164600", "SAP SE", "", "", "", "716460", null, List.of("ETR"), "SAP", "Aktie");
    private final Instrument eon = new Instrument("DE000ENAG999", "E.ON SE", "", "", "", "ENAG99", null, List.of("ETR", "FRA"), "EOAN", "Aktie");
    private final Instrument bmw = new Instrument("DE0005190003", "BMW AG", "", "", "", "519000", null, List.of("ETR"), "BMW", "Aktie");
    private final Listing sapEtr = listing(sap, "ETR");
    private final Listing eonEtr = listing(eon, "ETR");
    private final Listing eonFra = listing(eon, "FRA");
    private final Listing bmwEtr = listing(bmw, "ETR");
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return saved.get(); }
        @Override public void save(PerspectiveSet perspectives) { saved.set(perspectives); }
    };
    private Perspectives perspectives;
    private MarketOverview overview;
    private WorkspaceCommandBus bus;

    private static Listing listing(Instrument instrument, String venue) {
        return new Listing(new ListingId(instrument.id() + "." + venue), instrument.id(), venue, venue, "EUR", null);
    }

    @AfterEach void tearDown() {
        if (perspectives != null) perspectives.close();
    }

    /** With the application's rules for venues, which take Frankfurt for a share and Xetra for a chart of it. */
    private void startWithVenueRules() {
        start(Runnable::run);
        SelectionPolicyStore none = new SelectionPolicyStore() {
            @Override public Optional<SelectionPolicy> load() { return Optional.empty(); }
            @Override public void save(SelectionPolicy policy) { }
        };
        Defaults rules = new Defaults(none, SelectionPolicy.defaults("FRA").withChartVenuePreselection(true, List.of("ETR")));
        bus = new WorkspaceCommandBus(perspectives, overview, rules, null, null, Runnable::run).withDefaults(rules);
        bus.connectionChanged(ConnectionState.CONNECTED);
    }

    private void start(Executor executor) {
        if (perspectives != null) perspectives.close();
        perspectives = new Perspectives(store);
        perspectives.load();
        overview = new MarketOverview(query -> List.of(sap, eon, bmw).stream()
                .filter(instrument -> instrument.id().equals(query) || instrument.wkn().equals(query)).toList(),
                instrument -> instrument.sameAs(eon) ? List.of(eonEtr, eonFra) : List.of(instrument.sameAs(sap) ? sapEtr : bmwEtr),
                null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, executor);
    }

    private void start() {
        start(Runnable::run);
    }

    private void restart() {
        perspectives.saveNow();
        start();
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = bus.execute(command).join();
        assertTrue(result.ok(), result.message());
        return result;
    }

    private String chart(Instrument instrument, Listing listing) {
        return run(OpenInstrumentPanel.of(PanelKind.CHART, instrument, listing)).reference();
    }

    /** The window of the kind at the side, shown in its slot. */
    private String side(PanelKind kind) {
        String id = state().panels().stream().filter(panel -> panel.kind() == kind && !state().inCenter(panel.panelId()))
                .findFirst().orElseThrow().panelId();
        run(new ShowTool(id, true));
        return id;
    }

    private String of(PanelKind kind) {
        return state().panelOfKind(kind).orElseThrow().panelId();
    }

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private PanelState panel(String panelId) {
        return state().panel(panelId).orElseThrow();
    }

    /** Symbol of what the window shows; "-" for nothing. */
    private String shown(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private void click(String panelId) {
        run(new FocusPanel(panelId));
    }

    // ── The chain without a colour ─────────────────────────────

    @Test void theWindowWithTheFocusLeadsWhereverItIs() {
        start();
        String chart = chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        String company = of(PanelKind.COMPANY);
        assertEquals("SAP", shown(news));

        run(AssignInstrument.of(news, eon, eonFra));
        assertEquals("EOAN", shown(company), "a side window with an instrument of its own leads like a chart");
        assertEquals("SAP", shown(chart));
        click(chart);
        assertEquals("SAP", shown(company));
        click(news);
        assertEquals("EOAN", shown(company));
        assertEquals(news, bus.leadingWindow(state()).orElseThrow().panelId());

        run(new ShowTool(news, false));
        assertEquals("SAP", shown(company), "a hidden window does not lead; the one before takes over");
    }

    @Test void aLinkedWindowNeverLeads() {
        start();
        String chart = chart(sap, sapEtr);
        String other = chart(eon, eonEtr);
        String company = side(PanelKind.COMPANY);
        click(chart);
        click(company);
        assertEquals("SAP", shown(company), "the click into the follower changes nothing");
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        click(chart);
        assertTrue(bus.leadingWindow(state()).isEmpty());
        click(other);
        assertEquals("EOAN", shown(chart), "the chart follows the other one now");
        assertEquals("EOAN", shown(company));
        assertEquals(other, bus.leadingWindow(state()).orElseThrow().panelId());
    }

    @Test void linkingTheWindowInFrontChangesNoInstrument() {
        start();
        String behind = chart(eon, eonEtr);
        String chart = chart(sap, sapEtr);
        String company = side(PanelKind.COMPANY);
        run(SelectInstrument.of("A", bmw, bmwEtr));
        click(chart);
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        assertEquals("SAP", shown(chart), "neither what lies behind it nor what was picked before");
        assertEquals("SAP", shown(company));
        click(company);
        click(chart);
        run(new MovePanel(chart, new PanelBounds(10, 10, 400, 300)));
        run(new MinimizePanel(chart, true));
        run(new MinimizePanel(chart, false));
        assertEquals("SAP", shown(chart), "it stays until the user turns to something else");

        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(chart), "a list");
        click(behind);
        assertEquals("EOAN", shown(chart), "or a window with an instrument of its own");
        assertEquals("EOAN", shown(company));
    }

    @Test void aWindowLinkedWithoutTheFocusShowsWhatTheOthersShow() {
        start();
        String chart = chart(sap, sapEtr);
        String other = chart(eon, eonEtr);
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        assertEquals("EOAN", shown(chart));
        assertEquals(other, bus.leadingWindow(state()).orElseThrow().panelId(), "the one with the focus leads as before");
        run(SelectInstrument.of("A", bmw, bmwEtr));
        String third = chart(sap, sapEtr);
        run(SelectInstrument.of("A", bmw, bmwEtr));
        run(new LinkPanel(third, WorkspaceState.FOCUS_GROUP));
        assertEquals("BMW", shown(third), "what was picked in a list, too");
    }

    @Test void aColouredWindowThatIsLinkedKeepsItsInstrument() {
        start();
        String behind = chart(eon, eonEtr);
        String chart = chart(sap, sapEtr);
        run(new LinkPanel(chart, YELLOW.id()));
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        assertEquals("SAP", shown(chart));
        click(behind);
        assertEquals("EOAN", shown(chart));
    }

    @Test void aWindowThatIsUnlinkedLeadsFromThenOn() {
        start();
        String chart = chart(sap, sapEtr);
        String company = side(PanelKind.COMPANY);
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(chart));
        click(chart);
        run(new LinkPanel(chart, null));
        assertEquals("SAP", shown(chart), "its own instrument again");
        assertEquals("SAP", shown(company), "the user is working with it, whatever was picked before");
    }

    @Test void theWindowsOfWarrantsFollowAChartOfItsOwnAndAList() {
        start();
        String chart = chart(sap, sapEtr);
        String warrants = run(OpenPanel.fresh(PanelKind.WARRANTS)).reference();
        String certificates = run(OpenPanel.fresh(PanelKind.CERTIFICATES)).reference();
        assertEquals("SAP", shown(warrants));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(warrants));
        assertEquals("SAP", shown(chart), "crossed out, the chart does not follow");
        click(chart);
        assertEquals("SAP", shown(warrants), "but it leads as soon as the user clicks into it");
        assertEquals("SAP", shown(certificates));
    }

    @Test void whenTheLeadingWindowGoesTheOneBeforeTakesOver() {
        start();
        String first = chart(sap, sapEtr);
        String second = chart(eon, eonEtr);
        String third = chart(bmw, bmwEtr);
        String company = of(PanelKind.COMPANY);
        click(second);
        click(third);
        assertEquals("BMW", shown(company));
        run(new ClosePanel(third));
        assertEquals("EOAN", shown(company));
        run(new MinimizePanel(second, true));
        assertEquals("SAP", shown(company));
        run(new MinimizePanel(second, false));
        assertEquals("EOAN", shown(company), "a window brought back has the focus");
        run(new ClosePanel(second));
        run(new ClosePanel(first));
        assertEquals("SAP", shown(company), "without any window to follow the last instrument stays");
    }

    @Test void anInstrumentPickedInAListLeadsUntilTheUserTurnsToAWindow() {
        start();
        String company = side(PanelKind.COMPANY);
        run(SelectInstrument.of("A", sap, sapEtr));
        assertEquals("SAP", shown(company));
        String chart = chart(eon, eonEtr);
        assertEquals("EOAN", shown(company));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(company), "as if the user had turned to a window with it");
        assertEquals("EOAN", shown(chart), "a window with an instrument of its own keeps it");
        assertTrue(bus.leadingWindow(state()).isEmpty());
        click(company);
        assertEquals("BMW", shown(company), "a linked window does not lead");
        run(new MovePanel(chart, new PanelBounds(10, 10, 400, 300)));
        assertEquals("BMW", shown(company), "pushing a window aside is not turning to its instrument");
        click(chart);
        assertEquals("EOAN", shown(company));
        assertEquals(chart, bus.leadingWindow(state()).orElseThrow().panelId());
    }

    @Test void anotherVenueInTheOrderTicketReachesTheLinkedWindowsOnlyWhileTheyShowThatInstrument() {
        start();
        String company = side(PanelKind.COMPANY);
        run(SelectInstrument.of("A", eon, eonEtr));
        run(new SelectListing("A", eonFra, null, null));
        assertEquals(eonFra, state().selectionOf(company).orElseThrow().listing());
        chart(sap, sapEtr);
        run(new SelectListing("A", eonEtr, null, null));
        assertEquals("SAP", shown(company), "the chart leads");
    }

    @Test void aVenueChosenInALinkedWindowStaysUntilTheLeaderChanges() {
        start();
        String chart = chart(eon, eonEtr);
        String company = side(PanelKind.COMPANY);
        run(new SelectListing(WorkspaceState.FOCUS_GROUP, eonFra, null, company));
        click(company);
        click(chart);
        assertEquals(eonFra, state().selectionOf(company).orElseThrow().listing());
        assertEquals(eonEtr, state().selectionOf(chart).orElseThrow().listing(), "the leader is not changed by a follower");
        run(AssignInstrument.of(chart, sap, sapEtr));
        assertEquals(sapEtr, state().selectionOf(company).orElseThrow().listing());
    }

    // ── The crossed-out chain ──────────────────────────────────

    @Test void anotherInstrumentUnlinksTheWindowAndIsRemembered() {
        start();
        String chart = chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        assertTrue(panel(news).followsFocus());
        run(AssignInstrument.of(news, eon, eonFra));
        assertFalse(panel(news).linked(), "choosing an instrument takes the window out of the link");

        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        click(chart);
        assertEquals("SAP", shown(news));
        run(new LinkPanel(news, null));
        assertEquals(eonFra, state().selectionOf(news).orElseThrow().listing(), "back to the last one of its own");

        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        run(AssignInstrument.of(news, bmw, bmwEtr));
        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        run(new LinkPanel(news, null));
        assertEquals("BMW", shown(news), "the newer choice replaces the older one");
    }

    /** News that matter to everybody, everything or a topic: a security for this very window means that one's news. */
    @Test void newsOfSomethingElseTurnToTheSecurityTheWindowIsGiven() {
        start();
        chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        NewsSettings matters = new NewsSettings(Scope.IMPORTANT, "", NewsPeriod.TODAY, Set.of("Demo Presse"), Set.of());
        NewsSettings own = new NewsSettings(Scope.THIS, "", NewsPeriod.TODAY, Set.of("Demo Presse"), Set.of());
        run(new ConfigureNews(news, matters));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(news));
        assertEquals(matters, panel(news).settings(), "what is picked for all windows does not change what this one was set to");
        assertFalse(bus.execute(new AssignInstrument(news, null, null, "GIBTSNICHT")).join().ok());
        assertEquals(matters, panel(news).settings());

        run(AssignInstrument.of(news, eon, eonFra));
        assertEquals("EOAN", shown(news));
        assertEquals(own, panel(news).settings(), "through the same filters");

        run(new ConfigureNews(news, NewsSettings.following("")));
        run(AssignInstrument.of(news, sap, sapEtr));
        assertEquals(new NewsSettings(Scope.THIS), panel(news).settings(), "a window with a security of its own");

        String other = run(OpenPanel.fresh(PanelKind.NEWS)).reference();
        for (String window : List.of(news, other)) {
            run(new LinkPanel(window, YELLOW.id()));
            run(new ConfigureNews(window, matters));
        }
        run(AssignInstrument.of(news, bmw, bmwEtr));
        assertEquals(List.of("BMW", "BMW"), List.of(shown(news), shown(other)));
        assertEquals(List.of(own, matters), List.of(panel(news).settings(), panel(other).settings()), "the other window of the colour was not asked");
    }

    /** Their title names no security, so a click into them says nothing about the one they keep for later. */
    @Test void newsOfSomethingElseLeadNoOtherWindow() {
        start();
        String chart = chart(sap, sapEtr), news = side(PanelKind.NEWS), company = of(PanelKind.COMPANY);
        run(AssignInstrument.of(news, eon, eonFra));
        assertEquals("EOAN", shown(company));
        run(new ConfigureNews(news, new NewsSettings(Scope.IMPORTANT)));
        assertTrue(bus.leadingWindow(state()).isEmpty());
        assertEquals("EOAN", shown(company), "it stays, although the chart with SAP lies behind");

        click(chart);
        click(news);
        assertEquals("SAP", shown(company));
        assertEquals(chart, bus.leadingWindow(state()).orElseThrow().panelId());
        assertEquals(sapEtr, bus.focusSelection(state()).orElseThrow().listing());
        run(new LinkPanel(news, BLUE.id()));
        run(new LinkPanel(news, null));
        assertEquals("SAP", shown(company), "neither does its chain");

        run(SelectInstrument.of("A", bmw, bmwEtr));
        run(new ConfigureNews(news, new NewsSettings(Scope.THIS)));
        assertEquals("EOAN", shown(news));
        assertEquals("EOAN", shown(company), "back to its security it leads like any other window");
        assertEquals(eonFra, bus.focusSelection(state()).orElseThrow().listing());
    }

    /** The trade plan does it when the user opens another plan in it: nobody named an instrument there. */
    @Test void aWindowThatTurnsToAnInstrumentKeepsItsChain() {
        start();
        String company = side(PanelKind.COMPANY);
        String plan = run(OpenPanel.of(PanelKind.TRADE_PLAN)).reference();
        run(SelectInstrument.of("A", sap, sapEtr));
        run(new TurnToInstrument(plan, eon, eonFra));
        assertTrue(panel(plan).followsFocus());
        assertEquals(eonFra, state().selectionOf(plan).orElseThrow().listing());
        assertEquals("EOAN", shown(company), "a linked one takes the others along");
        run(SelectInstrument.of("A", sap, sapEtr));
        assertEquals("SAP", shown(plan), "and goes along with the next pick again");

        run(new LinkPanel(plan, null));
        run(new TurnToInstrument(plan, bmw, null));
        assertFalse(panel(plan).linked());
        assertEquals("BMW", shown(plan));
        run(SelectInstrument.of("A", sap, sapEtr));
        assertEquals(List.of("BMW", "SAP"), List.of(shown(plan), shown(company)));

        String chart = chart(sap, sapEtr);
        run(new LinkPanel(chart, YELLOW.id()));
        run(new LinkPanel(plan, YELLOW.id()));
        assertEquals("SAP", shown(plan));
        run(new TurnToInstrument(plan, eon, null));
        assertEquals(YELLOW, panel(plan).colour().orElseThrow());
        assertEquals(List.of("EOAN", "EOAN"), List.of(shown(plan), shown(chart)), "the whole colour turns");

        run(new TurnToInstrument(null, bmw, null));
        assertEquals(List.of("BMW", "EOAN", "EOAN"), List.of(shown(company), shown(plan), shown(chart)), "from outside of a window it is for the linked ones");
        assertFalse(bus.execute(new TurnToInstrument("gone", sap, null)).join().ok());
    }

    @Test void unlinkingCanAlsoKeepWhatIsShown() {
        start();
        String chart = chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        String company = of(PanelKind.COMPANY);
        run(new LinkPanel(company, null));
        assertEquals("SAP", shown(company), "a window that never had an instrument of its own keeps the one it shows");
        run(AssignInstrument.of(news, eon, eonFra));
        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        click(chart);
        run(new LinkPanel(news, null, true));
        assertEquals("SAP", shown(news));
        assertFalse(panel(news).linked());
    }

    @Test void aChoiceThatFailsLeavesTheWindowLinked() {
        start();
        String chart = chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        run(AssignInstrument.of(news, eon, eonFra));
        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        click(chart);
        assertFalse(bus.execute(new AssignInstrument(news, null, null, "GIBTSNICHT")).join().ok());
        assertTrue(panel(news).followsFocus());
        assertEquals("SAP", shown(news));
        run(new LinkPanel(news, null));
        assertEquals("EOAN", shown(news), "and what it remembers stays, too");
    }

    @Test void everyFreshWindowFollowsUntilTheUserNamesAnInstrumentInIt() {
        start();
        run(SelectInstrument.of("A", bmw, bmwEtr));
        String chart = chart(sap, sapEtr);
        assertFalse(panel(chart).linked(), "a chart opened for an instrument keeps it");
        for (PanelKind kind : List.of(PanelKind.CHART, PanelKind.DEPTH, PanelKind.DEPTH, PanelKind.COMPANY)) {
            String fresh = run(OpenPanel.fresh(kind)).reference();
            assertTrue(panel(fresh).followsFocus(), "linked is where every window starts, " + kind + " as well");
            assertEquals("SAP", shown(fresh), "it has the focus now, but the last window with an instrument of its own still leads");
            run(AssignInstrument.of(fresh, eon, eonFra));
            assertFalse(panel(fresh).linked(), "unlinked by the instrument it was given");
            assertEquals("EOAN", shown(fresh));
            assertEquals("SAP", shown(chart));
            run(new ClosePanel(fresh));
        }
    }

    @Test void aWindowNamedInTheMenuIsTheOneThatIsOpenWhileItFollowsTheFocus() {
        start();
        String chart = chart(sap, sapEtr);
        String depth = run(OpenPanel.named(PanelKind.DEPTH)).reference();
        assertTrue(panel(depth).followsFocus());
        assertEquals(depth, run(OpenPanel.named(PanelKind.DEPTH)).reference(), "a second one would show the same");
        run(AssignInstrument.of(depth, eon, eonFra));
        click(chart);
        String second = run(OpenPanel.named(PanelKind.DEPTH)).reference();
        assertFalse(depth.equals(second), "the one with an instrument of its own shows something else than the user is at");
        assertEquals("SAP", shown(second));
        assertEquals(second, run(OpenPanel.named(PanelKind.DEPTH)).reference());
        assertFalse(second.equals(run(OpenPanel.fresh(PanelKind.DEPTH)).reference()), "\"weiteres Fenster\"");

        String company = of(PanelKind.COMPANY);
        assertEquals(company, run(OpenPanel.named(PanelKind.ANALYSTS)).reference(), "a tab opens in its window");
        assertFalse(run(OpenPanel.named(PanelKind.CHART)).reference().equals(run(OpenPanel.named(PanelKind.CHART)).reference()), "a chart is always a further one");
    }

    @Test void aChartFollowsAnotherWindowWhenItIsLinked() {
        start();
        String chart = chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        run(AssignInstrument.of(news, eon, eonFra));
        run(new LinkPanel(chart, WorkspaceState.FOCUS_GROUP));
        click(news);
        assertEquals("EOAN", shown(chart), "the other way round works, too");
        run(new LinkPanel(chart, null));
        assertEquals("SAP", shown(chart));
    }

    // ── The coloured chain ─────────────────────────────────────

    @Test void aColourShowsOneInstrumentWhateverHasTheFocus() {
        start();
        String chart = chart(sap, sapEtr);
        String other = chart(bmw, bmwEtr);
        String news = side(PanelKind.NEWS);
        run(new LinkPanel(chart, YELLOW.id()));
        assertEquals("SAP", shown(chart), "the first window gives the colour its instrument");
        assertEquals(YELLOW, panel(chart).colour().orElseThrow());
        run(new LinkPanel(news, YELLOW.id()));
        click(other);
        assertEquals("SAP", shown(news), "a colour does not follow the focus");

        run(AssignInstrument.of(news, eon, eonFra));
        assertEquals("EOAN", shown(chart), "another instrument in one window changes the whole colour");
        assertEquals(YELLOW, panel(news).colour().orElseThrow());
        click(chart);
        assertEquals("EOAN", shown(of(PanelKind.COMPANY)), "a window with a colour leads the linked ones like any other");

        run(new LinkPanel(chart, null));
        assertEquals("SAP", shown(chart), "without the colour the chart has its own instrument back");
        assertEquals("EOAN", shown(news));
    }

    @Test void aColourWithoutWindowsIsFree() {
        start();
        String first = chart(sap, sapEtr);
        run(new LinkPanel(first, RED.id()));
        assertEquals("SAP SE", bus.instrumentOf(RED, null).orElseThrow().name());
        assertTrue(bus.instrumentOf(RED, first).isEmpty(), "for its only window the colour is as good as free");
        run(new ClosePanel(first));
        assertTrue(bus.instrumentOf(RED, null).isEmpty());
        String second = chart(eon, eonEtr);
        run(new LinkPanel(second, RED.id()));
        assertEquals("EOAN", shown(second), "what the colour showed long ago does not come back");
    }

    @Test void aColourIsTheSameInEveryPerspective() {
        start();
        String here = chart(sap, sapEtr);
        run(new LinkPanel(here, BLUE.id()));
        String first = perspectives.activeId();
        String second = run(new CreatePerspective("Zweite", null)).reference();
        String there = chart(eon, eonEtr);
        assertEquals("SAP SE", bus.instrumentOf(BLUE, there).orElseThrow().name());
        run(new LinkPanel(there, BLUE.id()));
        assertEquals("SAP", shown(there), "the colour is taken, in the other perspective");

        run(AssignInstrument.of(there, bmw, bmwEtr));
        WorkspaceState left = perspectives.workspace(first).orElseThrow().state();
        assertEquals("BMW", left.selectionOf(here).orElseThrow().instrument().symbol(), "it changes there as well");
        run(new ActivatePerspective(first));
        run(new ClosePerspective(second));
        assertEquals("BMW", shown(here));
        assertTrue(bus.instrumentOf(BLUE, here).isEmpty(), "no other window has the colour any more");
    }

    @Test void whatIsShownApartStaysThere() {
        start();
        String mine = perspectives.activeId();
        String linked = run(OpenPanel.fresh(PanelKind.CHART)).reference();
        run(SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, sap, sapEtr));
        String lesson = run(new CreatePerspective("Lektion", null, true)).reference();
        assertEquals("SAP", shown(of(PanelKind.COMPANY)), "it starts with what the user works with");
        String there = chart(eon, eonEtr);
        run(new ActivatePerspective(mine));
        assertEquals("SAP", shown(linked), "the user's own windows stay as they were");

        String here = chart(bmw, bmwEtr);
        run(new LinkPanel(here, YELLOW.id()));
        run(new ActivatePerspective(lesson));
        assertTrue(bus.instrumentOf(YELLOW, there).isEmpty(), "every colour is free there");
        run(new LinkPanel(there, YELLOW.id()));
        run(AssignInstrument.of(there, sap, sapEtr));
        run(new ActivatePerspective(mine));
        assertEquals("BMW", shown(here));
        run(AssignInstrument.of(here, eon, eonEtr));
        run(new ActivatePerspective(lesson));
        assertEquals("SAP", shown(there));
        run(new ActivatePerspective(mine));
        run(new ClosePerspective(lesson));
        assertEquals("EOAN", shown(here));
    }

    // ── Closed and brought back ────────────────────────────────

    @Test void aWindowBroughtBackHasTheLinkItHad() {
        start();
        String own = chart(sap, sapEtr);
        String linked = run(OpenPanel.fresh(PanelKind.CHART)).reference();
        click(own);
        run(new ClosePanel(linked));
        run(AssignInstrument.of(own, eon, eonEtr));
        run(new Undo());
        assertTrue(panel(linked).followsFocus());
        assertEquals("EOAN", shown(linked), "it follows, so it shows what the others show by now");
        run(new ClosePanel(own));
        assertEquals("EOAN", shown(linked));
        run(new Undo());
        assertFalse(panel(own).linked());
        run(AssignInstrument.of(own, bmw, bmwEtr));
        assertEquals("BMW", shown(linked), "the one brought back leads again");
    }

    @Test void whatIsBroughtBackShowsWhatItsColourShowsByNow() {
        start();
        String first = perspectives.activeId();
        String here = chart(sap, sapEtr);
        run(new LinkPanel(here, YELLOW.id()));
        String second = run(new CreatePerspective("Zweite", null)).reference();
        String there = chart(bmw, bmwEtr);
        run(new LinkPanel(there, YELLOW.id()));

        run(new ActivatePerspective(first));
        run(new ClosePanel(here));
        run(new ActivatePerspective(second));
        run(AssignInstrument.of(there, eon, eonEtr));
        run(new Undo());
        assertEquals(first, perspectives.activeId());
        assertEquals("EOAN", shown(here), "a window");

        run(new ClosePerspective(first));
        run(new ActivatePerspective(second));
        run(AssignInstrument.of(there, bmw, bmwEtr));
        run(new Undo());
        assertEquals(first, perspectives.activeId());
        assertEquals("BMW", shown(here), "a whole perspective");
    }

    // ── Perspectives, restart, older files ─────────────────────

    @Test void theInstrumentComesAlongWhereNoWindowLeads() {
        start();
        String first = perspectives.activeId();
        String chart = chart(sap, sapEtr);
        String second = run(new CreatePerspective("Zweite", null)).reference();
        assertEquals("SAP", shown(of(PanelKind.COMPANY)), "the new perspective starts with the instrument at hand");
        assertEquals("SAP", bus.focusSelection(state()).orElseThrow().instrument().symbol());

        String other = chart(eon, eonEtr);
        run(new ActivatePerspective(first));
        assertEquals("SAP", shown(of(PanelKind.COMPANY)), "here the chart leads, as before");
        run(new ActivatePerspective(second));
        assertEquals("EOAN", shown(of(PanelKind.COMPANY)), "and here the other one");

        run(new ClosePanel(other));
        run(new ActivatePerspective(first));
        run(new ActivatePerspective(second));
        assertEquals("SAP", shown(of(PanelKind.COMPANY)), "nothing leads here any more, so what was in focus comes along");
        run(new ActivatePerspective(first));
        run(AssignInstrument.of(chart, bmw, bmwEtr));
        run(new ActivatePerspective(second));
        assertEquals("BMW", shown(of(PanelKind.COMPANY)));
        String fresh = run(OpenPanel.fresh(PanelKind.CHART)).reference();
        assertEquals("BMW", shown(fresh), "a new window starts with it, too");
    }

    @Test void linksAndOwnInstrumentsSurviveARestart() {
        start();
        String chart = chart(sap, sapEtr);
        run(new LinkPanel(chart, YELLOW.id()));
        String news = side(PanelKind.NEWS);
        run(AssignInstrument.of(news, eon, eonFra));
        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        String company = of(PanelKind.COMPANY);
        run(AssignInstrument.of(company, bmw, bmwEtr));

        restart();
        chart = of(PanelKind.CHART);
        SelectionReference waiting = perspectives.pendingSelection(perspectives.activeId(), YELLOW.id()).orElseThrow();
        assertEquals("SAP", waiting.symbol(), "the title has its code before the login");
        assertEquals("716460", waiting.instrument().wkn());
        assertEquals("DE0007164600", waiting.instrument().isin());
        assertEquals("SAP SE", bus.instrumentOf(YELLOW, null).orElseThrow().name());

        // The window goes back to its own instrument before the login, and finds it afterwards.
        news = of(PanelKind.NEWS);
        assertTrue(panel(news).followsFocus());
        run(new LinkPanel(news, null));
        assertTrue(perspectives.pendingSelection(perspectives.activeId(), PanelState.ownGroup(news)).isPresent());
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals(eonFra, state().selectionOf(news).orElseThrow().listing());
        assertEquals("SAP", shown(chart));
        assertEquals(YELLOW, panel(chart).colour().orElseThrow());
        assertEquals("BMW", shown(of(PanelKind.COMPANY)));
        assertFalse(panel(of(PanelKind.COMPANY)).linked());
    }

    @Test void aRememberedInstrumentIsKeptWithoutBeingLookedUp() {
        start();
        chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        run(AssignInstrument.of(news, eon, eonFra));
        run(new LinkPanel(news, WorkspaceState.FOCUS_GROUP));
        restart();
        bus.connectionChanged(ConnectionState.CONNECTED);
        String own = PanelState.ownGroup(of(PanelKind.NEWS));
        assertTrue(state().selection(own).isEmpty(), "nothing is loaded for a window that shows something else");
        restart();
        bus.connectionChanged(ConnectionState.CONNECTED);
        run(new LinkPanel(of(PanelKind.NEWS), null));
        assertEquals("EOAN", shown(of(PanelKind.NEWS)));
        assertTrue(perspectives.pendingSelections(perspectives.activeId()).isEmpty());
    }

    @Test void linkingBeforeTheLoginHandsTheWaitingInstrumentOver() {
        start();
        chart(sap, sapEtr);
        restart();
        run(new LinkPanel(of(PanelKind.CHART), YELLOW.id()));
        String quote = run(new OpenPanel(PanelKind.QUOTE, YELLOW.id(), null, false)).reference();
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("SAP", shown(of(PanelKind.CHART)));
        assertEquals("SAP", shown(quote));
        run(new LinkPanel(quote, null));
        assertEquals("SAP", shown(quote));
    }

    @Test void afterAStartTheLinkedWindowsShowWhatTheyShowedBefore() {
        start();
        String sapChart = chart(sap, sapEtr);
        chart(eon, eonEtr);
        click(sapChart);
        assertEquals("SAP", shown(of(PanelKind.COMPANY)));
        restart();
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("SAP", shown(of(PanelKind.COMPANY)), "not that of the topmost chart");
        List<PanelState> charts = state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).toList();
        click(charts.get(1).panelId());
        assertEquals("EOAN", shown(of(PanelKind.COMPANY)));
    }

    @Test void filesFromBeforeTheColoursKeepTheirLinks() {
        SelectionReference sapStored = new SelectionReference(sap.id(), "SAP SE", sapEtr.id().value());
        SelectionReference eonStored = new SelectionReference(eon.id(), "E.ON SE", eonFra.id().value());
        SelectionReference bmwStored = new SelectionReference(bmw.id(), "BMW AG", bmwEtr.id().value());
        WorkspaceConfiguration old = new WorkspaceConfiguration("alt", "Alt", null, List.of(
                new PanelConfiguration(PanelKind.CHART, "A", null, 0, 0),
                new PanelConfiguration(PanelKind.QUOTE, "A", null, 1, 0),
                new PanelConfiguration(PanelKind.CHART, "B", null, 2, 0),
                new PanelConfiguration(PanelKind.DEPTH, "C", null, 3, 0),
                new PanelConfiguration(PanelKind.ORDER, "A", null, 0, 0, null, false, "RIGHT_TOP", true),
                new PanelConfiguration(PanelKind.COMPANY, "A", null, 0, 0, null, false, "RIGHT_BOTTOM", false),
                new PanelConfiguration(PanelKind.NEWS, null, null, 0, 0, null, false, "RIGHT_BOTTOM", true)),
                Map.of("A", sapStored, "B", eonStored, "C", bmwStored));
        saved.set(new PerspectiveSet(List.of(old), "alt", INTRODUCED));
        start();
        bus.connectionChanged(ConnectionState.CONNECTED);
        List<PanelState> charts = state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).toList();
        assertFalse(charts.get(0).linked(), "beside other charts the one of the main group keeps its instrument as its own");
        assertEquals("SAP", shown(charts.get(0).panelId()));
        assertEquals(YELLOW, charts.get(1).colour().orElseThrow());
        assertEquals("EOAN", shown(charts.get(1).panelId()));
        assertEquals(RED, panel(of(PanelKind.DEPTH)).colour().orElseThrow());
        assertEquals("BMW", shown(of(PanelKind.DEPTH)));
        for (PanelKind kind : List.of(PanelKind.QUOTE, PanelKind.COMPANY, PanelKind.NEWS, PanelKind.ORDER)) {
            assertTrue(panel(of(kind)).followsFocus(), kind.name());
            assertNotEquals("-", shown(of(kind)), kind.name());
        }
    }

    @Test void theChartOfATemplateIsLinkedLikeTheRest() {
        SelectionReference sapStored = new SelectionReference(sap.id(), "SAP SE", sapEtr.id().value());
        WorkspaceConfiguration template = PerspectiveTemplates.byId("portfolio").orElseThrow();
        saved.set(new PerspectiveSet(List.of(new WorkspaceConfiguration(template.id(), template.name(), template.tools(), template.panels(),
                Map.of("A", sapStored))), template.id(), INTRODUCED));
        start();
        bus.connectionChanged(ConnectionState.CONNECTED);
        String chart = of(PanelKind.CHART), news = of(PanelKind.NEWS);
        assertTrue(panel(chart).followsFocus());
        assertEquals("SAP", shown(chart));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(chart), "the holding chosen in the depot");
        assertEquals("BMW", shown(news));
        run(AssignInstrument.of(chart, eon, eonFra));
        assertEquals("EOAN", shown(news), "unlinked, the chart leads");
        run(new ResetPerspective(template.id()));
        assertTrue(panel(chart).followsFocus(), "back in the arrangement it came with, it is linked again");
        assertEquals("EOAN", shown(chart));
        assertEquals("EOAN", shown(of(PanelKind.NEWS)));
        run(SelectInstrument.of("A", bmw, bmwEtr));
        assertEquals("BMW", shown(chart));
    }

    @Test void aCopyOfAPerspectiveKeepsWhatIsStillWaiting() {
        start();
        chart(sap, sapEtr);
        String news = side(PanelKind.NEWS);
        run(AssignInstrument.of(news, eon, eonFra));
        restart();
        run(new DuplicatePerspective(perspectives.activeId()));
        bus.connectionChanged(ConnectionState.CONNECTED);
        assertEquals("SAP", shown(of(PanelKind.CHART)));
        assertEquals("EOAN", shown(of(PanelKind.NEWS)));
    }

    // ── The venue ──────────────────────────────────────────────

    private String venue(String panelId) {
        return state().selectionOf(panelId).orElseThrow().listing().exchangeId();
    }

    @Test void aChartTakesTheVenueThatSuitsChartsAndKeepsIt() {
        startWithVenueRules();
        String quote = run(OpenInstrumentPanel.of(PanelKind.QUOTE, eon, null)).reference();
        assertEquals("FRA", venue(quote), "the usual venue of a share");
        String chart = chart(eon, eonFra);
        assertEquals("ETR", venue(chart), "a watchlist only knows the usual venue; that is no wish for the chart");
        String beside = run(OpenPanel.fresh(PanelKind.CHART)).reference();
        assertEquals("ETR", venue(beside), "a linked chart shows the same venue as the one it follows");
        run(AssignInstrument.of(beside, eon, null));
        assertEquals("ETR", venue(beside));

        perspectives.saveNow();
        startWithVenueRules();
        List<PanelState> charts = state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).toList();
        assertEquals(2, charts.size());
        for (PanelState panel : charts) assertEquals("ETR", venue(panel.panelId()), "also after a restart");
    }

    @Test void aVenueTheUserAskedForStays() {
        startWithVenueRules();
        String chart = run(OpenInstrumentPanel.at(PanelKind.CHART, eon, eonFra)).reference();
        assertEquals("FRA", venue(chart));
        String beside = run(OpenPanel.fresh(PanelKind.CHART)).reference();
        assertTrue(state().selectionOf(beside).orElseThrow().venueChosen(), "a linked chart learns that the venue was asked for");
        run(new SelectListing(PanelState.ownGroup(chart), eonEtr, null, chart));
        assertEquals("ETR", venue(beside));
        run(new SelectListing(PanelState.ownGroup(chart), eonFra, null, chart));
        assertEquals("FRA", venue(beside));

        perspectives.saveNow();
        startWithVenueRules();
        for (PanelState panel : state().panels()) if (panel.kind() == PanelKind.CHART) {
            assertEquals("FRA", venue(panel.panelId()));
            assertTrue(state().selectionOf(panel.panelId()).orElseThrow().venueChosen());
        }
    }

    // ── Many commands at a time ────────────────────────────────

    @Test void manyClicksAtATimeEndWithTheFollowersOnTheLeader() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(6);
        try {
            start(executor);
            List<String> charts = List.of(chart(sap, sapEtr), chart(eon, eonEtr), chart(bmw, bmwEtr));
            List<CompletableFuture<CommandResult>> running = new ArrayList<>();
            for (int i = 0; i < 600; i++) {
                String window = charts.get(i % 3);
                running.add(bus.execute(i % 7 == 0 ? new LinkPanel(window, i % 2 == 0 ? YELLOW.id() : null) : new FocusPanel(window)));
            }
            CompletableFuture.allOf(running.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
            click(charts.get(1));
            WorkspaceState state = state();
            assertEquals(state.selectionOf(charts.get(1)), state.selection(WorkspaceState.FOCUS_GROUP));
        } finally {
            executor.shutdownNow();
        }
    }
}
