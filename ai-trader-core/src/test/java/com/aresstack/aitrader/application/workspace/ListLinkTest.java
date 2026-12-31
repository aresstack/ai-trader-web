package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.workspace.ColourGroup.BLUE;
import static com.aresstack.aitrader.application.workspace.ColourGroup.RED;
import static com.aresstack.aitrader.application.workspace.ColourGroup.YELLOW;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.FOCUS_GROUP;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The chain of a window with a list: it says for whom a pick in the list is meant, and with whom the window shares
 * the place and the line of business its list is narrowed to.
 */
class ListLinkTest {
    private static final Place JAPAN = Place.country("JP", "Japan");
    private static final Place INDIA = Place.country("IN", "Indien");
    private static final Branch CHIPS = Branch.of(Sector.TECHNOLOGY, "Halbleiter");

    private final Instrument sap = new Instrument("DE0007164600", "SAP SE", "", "", "", "716460", null, List.of("ETR"), "SAP", "Aktie");
    private final Instrument eon = new Instrument("DE000ENAG999", "E.ON SE", "", "", "", "ENAG99", null, List.of("ETR"), "EOAN", "Aktie");
    private final Instrument bmw = new Instrument("DE0005190003", "BMW AG", "", "", "", "519000", null, List.of("ETR"), "BMW", "Aktie");
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return saved.get(); }
        @Override public void save(PerspectiveSet perspectives) { saved.set(perspectives); }
    };
    private Perspectives perspectives;
    private MarketOverview overview;
    private WorkspaceCommandBus bus;

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "ETR", "EUR", null);
    }

    @BeforeEach void start() {
        if (perspectives != null) perspectives.close();
        perspectives = new Perspectives(store);
        perspectives.load();
        overview = new MarketOverview(query -> List.of(sap, eon, bmw).stream().filter(instrument -> instrument.id().equals(query)).toList(),
                instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, Runnable::run);
    }

    @AfterEach void tearDown() {
        perspectives.close();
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

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private PanelState panel(String panelId) {
        return state().panel(panelId).orElseThrow();
    }

    private String window(PanelKind kind) {
        return state().panelOfKind(kind).map(PanelState::panelId).orElseGet(() -> run(OpenPanel.of(kind)).reference());
    }

    private String anotherWatchlist() {
        return run(new OpenPanel(PanelKind.WATCHLIST, null, null, false)).reference();
    }

    private String linkedChart() {
        return run(new OpenPanel(PanelKind.CHART, null, null, false)).reference();
    }

    private void pick(String listId, Instrument instrument) {
        run(SelectInstrument.of(null, instrument, listing(instrument)).from(listId));
    }

    private void link(String panelId, ColourGroup colour) {
        run(new LinkPanel(panelId, colour == null ? null : colour.id()));
    }

    private String shown(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private String narrowed(String panelId) {
        return state().scopeOf(panel(panelId)).name();
    }

    private String picked() {
        return state().selection(DEFAULT_GROUP).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    // ── Picks ──────────────────────────────────────────────────

    @Test void everyListIsLinkedFromTheStart() {
        for (PanelState panel : state().panels()) {
            if (panel.kind().linkable()) assertTrue(panel.followsFocus(), panel.kind() + " " + panel.group());
        }
        assertTrue(panel(anotherWatchlist()).followsFocus());
        assertTrue(panel(window(PanelKind.INDICES)).followsFocus());
        assertFalse(PanelKind.WHITEBOARD.linkable(), "a window without a list has nothing to share");
    }

    @Test void aPickInALinkedListIsMeantForEverybody() {
        String chart = linkedChart();
        pick(window(PanelKind.WATCHLIST), sap);
        assertEquals("SAP", shown(chart));
        assertEquals("SAP", picked(), "the order ticket goes by the last pick");
    }

    @Test void aPickInAColouredListReachesThisColourOnly() {
        String list = window(PanelKind.WATCHLIST), other = anotherWatchlist(), plain = linkedChart(), yellow = linkedChart();
        link(yellow, YELLOW);
        link(list, YELLOW);
        pick(other, sap);

        pick(list, eon);

        assertEquals("EOAN", shown(yellow));
        assertEquals("SAP", shown(plain));
        assertEquals("SAP", picked(), "the order ticket does not change behind the user's back");
    }

    @Test void theOthersFollowAColouredChartWithTheFocusAlsoWhenAListChangesIt() {
        String list = window(PanelKind.WATCHLIST), plain = linkedChart(), yellow = linkedChart();
        pick(list, sap);
        link(yellow, YELLOW);
        link(list, YELLOW);
        run(new FocusPanel(yellow));

        pick(list, eon);

        assertEquals("EOAN", shown(yellow));
        assertEquals("EOAN", shown(plain));
    }

    @Test void everyListHasItsOwnColour() {
        String first = window(PanelKind.WATCHLIST), second = anotherWatchlist();
        String yellow = linkedChart(), red = linkedChart();
        link(first, YELLOW);
        link(yellow, YELLOW);
        link(second, RED);
        link(red, RED);

        pick(first, sap);
        pick(second, eon);
        pick(first, bmw);

        assertEquals("BMW", shown(yellow));
        assertEquals("EOAN", shown(red));
    }

    @Test void aPickInAnUnlinkedListChangesNoOtherWindow() {
        String list = window(PanelKind.WATCHLIST), chart = linkedChart();
        pick(list, sap);
        link(list, null);

        pick(list, eon);

        assertEquals("SAP", shown(chart));
        assertEquals("SAP", picked());
        assertEquals("EOAN", state().selection(PanelState.ownGroup(list)).orElseThrow().instrument().symbol());
    }

    @Test void aChoiceOutsideOfAListIsMeantForEverybody() {
        String list = window(PanelKind.WATCHLIST), chart = linkedChart();
        link(list, YELLOW);
        run(SelectInstrument.of(null, sap, listing(sap)));
        assertEquals("SAP", shown(chart));
        assertEquals("SAP", picked());
    }

    @Test void aTabOfAWindowPicksForItsWindow() {
        String overview = window(PanelKind.INDICES), plain = linkedChart(), yellow = linkedChart();
        link(overview, YELLOW);
        link(yellow, YELLOW);
        pick(window(PanelKind.WATCHLIST), bmw);
        pick(overview + ":screener", sap);
        assertEquals("SAP", shown(yellow));
        assertEquals("BMW", shown(plain));
    }

    // ── Place and line of business ─────────────────────────────

    @Test void aPlaceNarrowsTheLinkedListsAndNoInstrument() {
        String chart = linkedChart(), overview = window(PanelKind.INDICES);
        pick(window(PanelKind.WATCHLIST), sap);

        run(new ShowPlace(overview, JAPAN));

        assertEquals("Japan", narrowed(overview));
        assertEquals("SAP", shown(chart), "a chart goes by its instrument alone");
        assertEquals("", narrowed(chart));
    }

    @Test void theNewsAreNarrowedLikeAListAndShowOneInstrumentAllTheSame() {
        String news = window(PanelKind.NEWS);
        pick(window(PanelKind.WATCHLIST), sap);
        run(new ShowPlace(window(PanelKind.INDICES), JAPAN));
        run(new ShowBranch(news, CHIPS));
        assertEquals("Japan, Halbleiter", narrowed(news));
        assertEquals("Japan, Halbleiter", narrowed(window(PanelKind.INDICES)));
        assertEquals("SAP", shown(news));
    }

    /** They may show their share all the while, and nobody sees the place behind it. */
    @Test void aClickIntoNewsOfTheirOwnNarrowsNobody() {
        String news = window(PanelKind.NEWS);
        link(news, null);
        run(new ShowPlace(news, JAPAN));
        assertEquals("Japan", state().scope(FOCUS_GROUP).name(), "a choice in them does");
        run(new ShowPlace(null, INDIA));
        run(new FocusPanel(news));
        assertEquals("Indien", state().scope(FOCUS_GROUP).name());
        assertEquals("Japan", narrowed(news));
    }

    @Test void placeAndLineOfBusinessHoldTogether() {
        String overview = window(PanelKind.INDICES);
        run(new ShowPlace(overview, JAPAN));
        run(new ShowBranch(overview, CHIPS));
        assertEquals("Japan, Halbleiter", narrowed(overview));
        run(new ShowPlace(overview, null));
        assertEquals("Halbleiter", narrowed(overview));
        run(new ShowBranch(overview, null));
        assertEquals("", narrowed(overview));
        assertTrue(state().scopes().isEmpty(), "what narrows nothing is not kept");
    }

    @Test void aChoiceOutsideOfAWindowHoldsForTheLinkedOnes() {
        String overview = window(PanelKind.INDICES);
        run(new ShowPlace(null, JAPAN));
        assertEquals("Japan", narrowed(overview));
        assertFalse(bus.execute(new ShowPlace("chart-99", JAPAN)).join().ok());
    }

    @Test void aListWithAColourLeadsThePlainOnesWhileItIsWorkedIn() {
        String overview = window(PanelKind.INDICES);
        link(overview, YELLOW);

        run(new ShowPlace(overview, JAPAN));
        assertEquals("Japan", state().scope(YELLOW.id()).name());
        assertEquals("Japan", state().scope(FOCUS_GROUP).name(), "the plain ones follow the window with the focus");

        run(new ShowPlace(overview, null));
        assertEquals("", state().scope(FOCUS_GROUP).name(), "and they follow it back");
    }

    @Test void clearingAColourLeavesThePlainOnesWhatTheyHaveFromElsewhere() {
        String overview = window(PanelKind.INDICES);
        link(overview, YELLOW);
        run(new ShowPlace(overview, JAPAN));
        run(new ShowPlace(null, INDIA));

        run(new ShowPlace(overview, null));

        assertEquals("", narrowed(overview));
        assertEquals("Indien", state().scope(FOCUS_GROUP).name());
    }

    @Test void turningToAnUnlinkedListIsEnoughForThePlainOnesToFollow() {
        String overview = window(PanelKind.INDICES);
        run(new ShowPlace(overview, JAPAN));
        link(overview, null);
        assertEquals("Japan", narrowed(overview), "an unlinked list keeps what it shows");
        run(new ShowPlace(null, INDIA));
        assertEquals("Japan", narrowed(overview));
        assertEquals("Indien", state().scope(FOCUS_GROUP).name());

        run(new FocusPanel(overview));

        assertEquals("Japan", state().scope(FOCUS_GROUP).name());
    }

    @Test void aListThatShowsEverythingLeavesTheOthersAsTheyAre() {
        String overview = window(PanelKind.INDICES);
        link(overview, YELLOW);
        run(new ShowPlace(null, JAPAN));
        run(new FocusPanel(overview));
        assertEquals("Japan", state().scope(FOCUS_GROUP).name());
    }

    @Test void theFirstListOfAColourBringsItsPlaceAndTheNextOnesTakeIt() {
        String overview = window(PanelKind.INDICES);
        run(new ShowPlace(overview, JAPAN));
        link(overview, YELLOW);
        assertEquals("Japan", narrowed(overview));

        String home = state().perspectiveId();
        run(new CreatePerspective("Zweite", null));
        String other = window(PanelKind.INDICES);
        run(new ShowPlace(null, INDIA));
        link(other, YELLOW);
        assertEquals("Japan", narrowed(other), "a colour means the same everywhere");

        run(new ShowPlace(other, INDIA));
        run(new ActivatePerspective(home));
        assertEquals("Indien", narrowed(overview));
    }

    @Test void aColourNobodyWearsStartsWithEverything() {
        String overview = window(PanelKind.INDICES);
        link(overview, YELLOW);
        run(new ShowPlace(overview, JAPAN));
        link(overview, null);
        assertEquals(MarketScope.ALL, bus.scopeOf(YELLOW, null), "the menu names no place for a free colour");
        run(new ShowPlace(overview, null));
        link(overview, YELLOW);
        assertEquals("", narrowed(overview));
    }

    @Test void theMenuNamesThePlaceOfAColour() {
        String overview = window(PanelKind.INDICES);
        link(overview, BLUE);
        run(new ShowBranch(overview, CHIPS));
        assertEquals("Halbleiter", bus.scopeOf(BLUE, null).name());
        assertEquals("", bus.scopeOf(BLUE, overview).name(), "the only one that wears it does not count");
        assertEquals("", bus.scopeOf(RED, null).name());
    }

    @Test void thePlaceComesAlongIntoAnotherPerspective() {
        String overview = window(PanelKind.INDICES), home = state().perspectiveId();
        run(new ShowPlace(overview, JAPAN));
        run(new CreatePerspective("Zweite", null));
        String other = window(PanelKind.INDICES);
        assertEquals("Japan", narrowed(other));
        run(new ShowPlace(other, null));
        run(new ActivatePerspective(home));
        assertEquals("", narrowed(overview));
    }

    @Test void whatIsNarrowedApartStaysThere() {
        String overview = window(PanelKind.INDICES), home = state().perspectiveId();
        run(new ShowPlace(overview, JAPAN));
        run(new CreatePerspective("Lektion", null, true));
        String lesson = window(PanelKind.INDICES);
        assertEquals("", narrowed(lesson));
        run(new ShowPlace(lesson, INDIA));
        run(new ActivatePerspective(home));
        assertEquals("Japan", narrowed(overview));
    }

    @Test void everyChoiceIsReportedAlsoTheSameOnceMore() {
        String overview = window(PanelKind.INDICES);
        List<WorkspaceEvent.ScopeChanged> heard = new ArrayList<>();
        bus.workspace().observe(event -> {
            if (event instanceof WorkspaceEvent.ScopeChanged changed) heard.add(changed);
        });
        run(new ShowPlace(overview, JAPAN));
        run(new ShowPlace(overview, JAPAN));
        assertEquals(List.of("Japan", "Japan"), heard.stream().map(event -> event.scope().name()).toList());
        assertEquals(overview, heard.getFirst().sourcePanelId());
        assertEquals(FOCUS_GROUP, heard.getFirst().group());
    }

    // ── Start ──────────────────────────────────────────────────

    @Test void linksAndPlacesSurviveARestart() {
        String overview = window(PanelKind.INDICES), list = window(PanelKind.WATCHLIST), second = anotherWatchlist();
        run(new ShowPlace(overview, JAPAN));
        run(new ShowBranch(overview, CHIPS));
        link(list, YELLOW);
        link(second, null);

        restart();

        assertEquals("Japan, Halbleiter", narrowed(window(PanelKind.INDICES)));
        List<PanelState> lists = state().panels().stream().filter(panel -> panel.kind() == PanelKind.WATCHLIST).toList();
        assertEquals(1, lists.stream().filter(panel -> panel.colour().filter(YELLOW::equals).isPresent()).count());
        assertEquals(1, lists.stream().filter(panel -> !panel.linked()).count());
    }

    @Test void thePlaceOfAnUnlinkedListAndOfAColourSurviveARestart() {
        String overview = window(PanelKind.INDICES);
        run(new ShowPlace(overview, JAPAN));
        link(overview, null);
        run(new ShowPlace(null, INDIA));
        restart();
        assertFalse(panel(window(PanelKind.INDICES)).linked());
        assertEquals("Japan", narrowed(window(PanelKind.INDICES)));
        assertEquals("Indien", state().scope(FOCUS_GROUP).name());

        link(window(PanelKind.INDICES), RED);
        restart();
        assertEquals("Japan", narrowed(window(PanelKind.INDICES)));
        assertEquals("Japan", state().scope(RED.id()).name());
    }

    @Test void filesFromBeforeKnowNoLinkOfListsAndLinkThem() {
        saved.set(new PerspectiveSet(List.of(new WorkspaceConfiguration("alt", "Alt", ToolArrangement.empty(), List.of(
                new PanelConfiguration(PanelKind.WATCHLIST, null, null, 0, 0),
                new PanelConfiguration(PanelKind.ORDERS, "A", null, 1, 0),
                new PanelConfiguration(PanelKind.WHITEBOARD, null, null, 2, 0)), Map.of())), "alt"));
        start();
        // A template that came with an update is the one to look at in this start.
        run(new ActivatePerspective("alt"));
        assertTrue(panel(window(PanelKind.WATCHLIST)).followsFocus());
        assertTrue(panel(window(PanelKind.ORDERS)).followsFocus());
        assertFalse(panel(window(PanelKind.WHITEBOARD)).linked());
    }

    @Test void twoChoicesAtATimeAreBothKept() throws Exception {
        String overview = window(PanelKind.INDICES);
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            WorkspaceCommandBus many = new WorkspaceCommandBus(perspectives, this.overview, null, null, null, threads);
            for (int round = 0; round < 200; round++) {
                many.execute(new ShowPlace(overview, null)).join();
                many.execute(new ShowBranch(overview, null)).join();
                var place = many.execute(new ShowPlace(overview, JAPAN));
                var branch = many.execute(new ShowBranch(overview, CHIPS));
                place.join();
                branch.join();
                assertEquals("Japan, Halbleiter", narrowed(overview), "round " + round);
            }
        }
    }
}
