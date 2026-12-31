package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.WatchlistPlace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** What one click takes away, the next one brings back as it was. */
class UndoTest {
    private final Instrument alpha = new Instrument("ALPHA", "Demo Alpha AG", "", "", "", "DEMO01", null, List.of("ETR"));
    private final Instrument beta = new Instrument("BETA", "Demo Beta SE", "", "", "", "DEMO02", null, List.of("ETR"));
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final AtomicReference<List<Watchlist>> lists = new AtomicReference<>(List.of(list("tech", "Tech", "A", "B", "C", "D", "E"), list("banks", "Banken", "F")));
    private final Watchlists watchlists = new Watchlists(new WatchlistStore() {
        @Override public List<Watchlist> load() { return lists.get(); }
        @Override public void save(List<Watchlist> all) { lists.set(List.copyOf(all)); }
    });
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;

    @BeforeEach void open() {
        perspectives = new Perspectives(new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        });
        perspectives.load(new WorkspaceConfiguration.SelectionReference("ALPHA", "Demo Alpha AG", null));
        bus = new WorkspaceCommandBus(perspectives, new MarketOverview(
                query -> List.of(alpha, beta).stream().filter(one -> one.id().equals(query)).toList(),
                instrument -> List.of(new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "Xetra", "EUR", null)),
                null, listing -> null, List::of), null, watchlists, null, Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
        for (String id : perspectives.ids()) run(new PlaceWindows(id, 1200, 800, 0, true));
        run(new ActivatePerspective("trading"));
    }

    @AfterEach void close() {
        perspectives.close();
    }

    private static Watchlist list(String id, String name, String... entries) {
        return new Watchlist(id, name, List.of(entries).stream().map(UndoTest::entry).toList());
    }

    private static WatchlistEntry entry(String name) {
        return new WatchlistEntry("Demo " + name, new Listing(new ListingId(name + ".ETR"), name, "ETR", "Xetra", "EUR", null), "", "", "");
    }

    private CommandResult run(WorkspaceCommand command) {
        return bus.execute(command).join();
    }

    private WorkspaceState state() {
        return bus.workspace().state();
    }

    private String id(PanelKind kind) {
        return state().panelOfKind(kind).orElseThrow().panelId();
    }

    private String newest() {
        return perspectives.history().newest().map(UndoHistory.Step::what).orElse(null);
    }

    /** Every window of the middle with its place in the area of 1200 x 800. */
    private Map<String, List<Long>> places() {
        Map<String, List<Long>> places = new TreeMap<>();
        for (PanelState panel : state().panels()) {
            if (!state().inCenter(panel.panelId()) || panel.minimized()) continue;
            assertNotNull(panel.bounds(), panel.panelId() + " has no place");
            PanelBounds place = panel.bounds().in(1200, 800);
            places.put(panel.panelId(), List.of(Math.round(place.x()), Math.round(place.y()), Math.round(place.width()), Math.round(place.height())));
        }
        return places;
    }

    private void assertNoOverlap() {
        List<PanelBounds> places = state().panels().stream().filter(panel -> state().inCenter(panel.panelId()) && !panel.minimized())
                .map(panel -> panel.bounds().in(1200, 800)).toList();
        for (int i = 0; i < places.size(); i++) {
            for (int j = 0; j < i; j++) assertFalse(places.get(i).overlaps(places.get(j)), places.toString());
        }
    }

    private String names(String listId) {
        return watchlists.find(listId).orElseThrow().entries().stream().map(entry -> entry.listing().instrumentId()).collect(Collectors.joining());
    }

    // ── Windows ────────────────────────────────────────────────

    @Test void aClosedWindowComesBackAsItWasAndTheOthersMakeRoomForIt() {
        String chart = run(OpenInstrumentPanel.of(PanelKind.CHART, beta, null)).reference();
        run(new ConfigureChart(chart, null, ChartRange.ONE_YEAR, null, null, null));
        WorkspaceState before = state();
        Map<String, List<Long>> places = places();

        run(new ClosePanel(chart));
        assertTrue(state().panel(chart).isEmpty());
        Map<String, List<Long>> neighbours = new TreeMap<>(places);
        neighbours.remove(chart);
        assertNotEquals(neighbours, places(), "a neighbour took over the room");
        assertEquals("Chart „Demo Beta SE“ geschlossen", newest());

        assertTrue(run(new Undo()).ok());
        assertEquals(places, places());
        assertEquals(before.panels(), state().panels());
        assertEquals("BETA", state().selectionOf(chart).orElseThrow().instrument().id());
        assertEquals(ChartRange.ONE_YEAR, ((ChartSettings) state().panel(chart).orElseThrow().settings()).range());
        assertEquals("BETA", bus.focusSelection(state()).orElseThrow().instrument().id(), "it is the window worked in");
        assertEquals(null, newest());
    }

    @Test void whatWasMovedMeanwhileStaysAndTheWindowFindsAnotherPlace() {
        String depth = id(PanelKind.DEPTH), venues = id(PanelKind.EXCHANGES);
        run(new ClosePanel(depth));
        run(new MovePanel(venues, new PanelBounds(400, 480, 800, 320)));
        List<Long> moved = places().get(venues);

        run(new Undo());
        assertEquals(moved, places().get(venues));
        assertTrue(state().panel(depth).isPresent());
        assertNoOverlap();
    }

    @Test void theRoomKeptForAWindowThatIsNotSeenGoesToTheOthersWhenItIsClosed() {
        String chart = run(OpenInstrumentPanel.of(PanelKind.CHART, beta, null)).reference();
        run(new ClosePanel(chart));
        Map<String, List<Long>> without = places();
        run(new Undo());
        Map<String, List<Long>> places = places();
        for (WorkspaceCommand away : List.of(new MinimizePanel(chart, true), new UndockPanel(chart, true))) {
            run(away);
            WorkspaceState before = state();
            run(new ClosePanel(chart));
            assertEquals(without, places(), "as if it had stood there until now");
            run(new Undo());
            assertEquals(before.panels(), state().panels(), "it is back where it was, and its room is kept for it again");
            run(away instanceof MinimizePanel ? new FocusPanel(chart) : new UndockPanel(chart, false));
            assertEquals(places, places());
        }
    }

    @Test void aWindowThatIsNotSeenFindsAnotherPlaceOnceItsOwnIsTaken() {
        for (boolean minimized : new boolean[]{true, false}) {
            String chart = run(OpenInstrumentPanel.of(PanelKind.CHART, beta, null)).reference();
            String quote = run(new OpenPanel(PanelKind.QUOTE, null, null, false)).reference(), venues = id(PanelKind.EXCHANGES);
            run(minimized ? new MinimizePanel(chart, true) : new UndockPanel(chart, true));
            run(new ClosePanel(chart));
            UndoHistory.Step closed = perspectives.history().newest().orElseThrow();
            run(new ClosePanel(quote));
            run(new MaximizePanel(venues, true));
            List<PanelState> others = state().panels();
            assertTrue(closed.back().getAsBoolean());
            assertEquals(others, state().panels().stream().filter(panel -> !panel.panelId().equals(chart)).toList(), "it is in nobody's way");
            run(new MaximizePanel(venues, false));
            run(minimized ? new FocusPanel(chart) : new UndockPanel(chart, false));
            // The program asks for a place as soon as it sees a window without one.
            run(new PlaceWindows("trading", 1200, 800, 0, true));
            assertTrue(places().containsKey(chart));
            assertNoOverlap();
            run(new ClosePanel(chart));
        }
    }

    @Test void aSideWindowReturnsToItsSlotAndOpens() {
        String order = id(PanelKind.ORDER);
        ToolArrangement tools = state().tools();
        run(new ClosePanel(order));
        assertTrue(state().tools().slotOf(order).isEmpty());
        run(new Undo());
        assertEquals(tools, state().tools());
        assertTrue(state().tools().isOpen(order));
    }

    @Test void theWayBackLeadsToThePerspectiveItHappenedIn() {
        run(new ClosePanel(id(PanelKind.EXCHANGES)));
        run(new ActivatePerspective("market"));
        run(new Undo());
        assertEquals("trading", perspectives.activeId());
        assertTrue(state().panelOfKind(PanelKind.EXCHANGES).isPresent());
    }

    @Test void severalStepsGoBackOneAfterTheOther() {
        Map<String, List<Long>> places = places();
        String venues = id(PanelKind.EXCHANGES), depth = id(PanelKind.DEPTH);
        run(new ClosePanel(venues));
        run(new ClosePanel(depth));
        run(new Undo());
        assertTrue(state().panel(depth).isPresent());
        assertTrue(state().panel(venues).isEmpty());
        run(new Undo());
        assertEquals(places, places());
        CommandResult nothing = run(new Undo());
        assertFalse(nothing.ok());
        assertEquals("Es gibt nichts mehr, was sich rückgängig machen lässt.", nothing.message());
    }

    // ── All windows at once ────────────────────────────────────

    @Test void anArrangementIsTakenBack() {
        String chart = id(PanelKind.CHART);
        run(new MovePanel(chart, new PanelBounds(30, 40, 700, 300)));
        run(new MaximizePanel(chart, true));
        List<PanelState> before = state().panels();
        run(new ArrangeWindows(WindowPlaces.Arrangement.GRID));
        assertNoOverlap();
        assertEquals("Fenster neu angeordnet", newest());

        run(new Undo());
        assertEquals(before, state().panels());
    }

    @Test void windowsClosedAndOpenedSinceTheArrangementAreRespected() {
        String venues = id(PanelKind.EXCHANGES), depth = id(PanelKind.DEPTH);
        Map<String, List<Long>> places = places();
        run(new ArrangeWindows(WindowPlaces.Arrangement.COLUMNS));
        UndoHistory.Step arrangement = perspectives.history().newest().orElseThrow();
        String quote = run(new OpenPanel(PanelKind.QUOTE, null, null, false)).reference();
        run(new ClosePanel(venues));
        assertTrue(arrangement.back().getAsBoolean());

        assertTrue(state().panel(venues).isEmpty(), "closed since then");
        assertEquals(places.get(depth), places().get(depth));
        assertTrue(places().containsKey(quote), "opened since then");
        assertNoOverlap();
    }

    @Test void nothingToArrangeIsNoStep() {
        run(new ArrangeWindows(WindowPlaces.Arrangement.GRID));
        perspectives.history().undo();
        run(new ActivatePerspective("world"));
        run(new ArrangeWindows(WindowPlaces.Arrangement.GRID));
        assertNull(newest(), "the globe alone fills the middle anyway");
    }

    @Test void aPerspectiveGoesBackToTheArrangementItCameWith() {
        Map<String, List<Long>> places = places();
        String chart = id(PanelKind.CHART);
        run(new SelectInstrument("A", beta, null, null, null));
        run(new FocusPanel(chart));
        run(new ConfigureChart(chart, null, ChartRange.ONE_YEAR, null, null, null));
        run(new MovePanel(chart, new PanelBounds(100, 100, 600, 400)));
        run(new ClosePanel(id(PanelKind.DEPTH)));
        run(OpenPanel.of(PanelKind.WHITEBOARD));
        run(new ShowTool(PerspectiveTemplates.ORDER, false));
        WorkspaceState before = state();

        assertTrue(run(new ResetPerspective("trading")).ok());
        assertEquals(places.size(), places().size());
        assertEquals(places.values().stream().sorted(java.util.Comparator.comparing(Object::toString)).toList(),
                places().values().stream().sorted(java.util.Comparator.comparing(Object::toString)).toList());
        assertTrue(state().panel(chart).isPresent(), "the chart is the same window");
        assertEquals(ChartRange.ONE_YEAR, ((ChartSettings) state().panel(chart).orElseThrow().settings()).range());
        assertTrue(state().panelOfKind(PanelKind.WHITEBOARD).isEmpty());
        assertTrue(state().isToolOpen(PanelKind.ORDER));
        for (PanelKind kind : List.of(PanelKind.CHART, PanelKind.EXCHANGES, PanelKind.DEPTH, PanelKind.ORDER, PanelKind.NEWS)) {
            assertEquals("BETA", state().selectionOf(id(kind)).orElseThrow().instrument().id(), kind + " shows what was shown before");
        }
        assertEquals("Anordnung von „Trading“ zurückgesetzt", newest());

        run(new Undo());
        assertEquals(before.panels(), state().panels());
        assertEquals(before.tools(), state().tools());
    }

    @Test void anUnlinkedWindowGetsItsOwnInstrumentBackWithTheOldArrangement() {
        String venues = id(PanelKind.EXCHANGES);
        run(new LinkPanel(venues, null));
        run(new AssignInstrument(venues, beta, null, null));
        run(new ResetPerspective("trading"));
        run(new Undo());
        assertFalse(state().panel(venues).orElseThrow().linked());
        assertEquals("BETA", state().selectionOf(venues).orElseThrow().instrument().id());
    }

    @Test void onlyPerspectivesFromATemplateHaveAnArrangementToGoBackTo() {
        String copy = run(new DuplicatePerspective("trading")).reference();
        CommandResult refused = run(new ResetPerspective(copy));
        assertFalse(refused.ok());
        assertEquals("Nur eine mitgelieferte Perspektive hat eine Anordnung, zu der sie zurückkehren kann.", refused.message());

        String second = run(new CreatePerspective("Mein Trading", "trading")).reference();
        assertEquals("trading-2", second);
        run(new ClosePanel(id(PanelKind.CHART)));
        assertTrue(run(new ResetPerspective(second)).ok());
        assertTrue(state().panelOfKind(PanelKind.CHART).isPresent());
        assertEquals("Mein Trading", state().name());
    }

    // ── Perspectives ───────────────────────────────────────────

    @Test void aClosedPerspectiveComesBackAtItsPlace() {
        List<String> order = perspectives.ids();
        List<PanelState> panels = state().panels();
        run(new ClosePerspective("trading"));
        assertFalse(perspectives.ids().contains("trading"));
        assertEquals("Perspektive „Trading“ geschlossen", newest());

        run(new Undo());
        assertEquals(order, perspectives.ids());
        assertEquals("trading", perspectives.activeId());
        assertEquals(panels, state().panels());
        assertEquals("ALPHA", state().selectionOf(id(PanelKind.CHART)).orElseThrow().instrument().id());
    }

    @Test void thePerspectiveOfALessonDoesNotComeBack() {
        run(new ClosePanel(id(PanelKind.DEPTH)));
        String before = newest();
        String lesson = run(new CreatePerspective("Trading-Schule", null, true)).reference();
        run(new ClosePerspective(lesson));
        assertEquals(before, newest(), "the user's own last step goes back next");
        run(new Undo());
        assertFalse(perspectives.ids().contains(lesson));
        assertTrue(state().panelOfKind(PanelKind.DEPTH).isPresent());
    }

    @Test void aWindowThatOnlyStoodThereToShowSomethingIsNoStep() {
        String chart = run(OpenInstrumentPanel.of(PanelKind.CHART, beta, null)).reference();
        String before = newest();
        run(new ClosePanel(chart, true));
        assertTrue(state().panel(chart).isEmpty());
        assertEquals(before, newest());
    }

    @Test void aPerspectiveOpenedAnewMeanwhileStaysBesideTheOldOne() {
        run(new ClosePanel(id(PanelKind.DEPTH)));
        run(new ClosePerspective("trading"));
        assertEquals("trading", run(new CreatePerspective("Trading", "trading")).reference());
        run(new Undo());
        assertEquals("trading-2", perspectives.activeId());
        assertTrue(state().panelOfKind(PanelKind.DEPTH).isEmpty(), "the old one, without the window closed in it");
        assertEquals("ALPHA", state().selectionOf(id(PanelKind.CHART)).orElseThrow().instrument().id());
    }

    @Test void aConnectionLostMeanwhileIsKnownToTheReturningPerspective() {
        run(new ClosePerspective("trading"));
        bus.connectionChanged(ConnectionState.DISCONNECTED);
        run(new Undo());
        assertEquals(ConnectionState.DISCONNECTED, state().connection());
    }

    // ── Watchlists ─────────────────────────────────────────────

    @Test void valuesRemovedTogetherComeBackTogetherInTheirOldOrder() {
        for (String name : List.of("B", "D", "C")) run(new RemoveFromWatchlist("tech", name + ".ETR"));
        assertEquals("AE", names("tech"));
        assertEquals("3 Werte aus „Tech“ entfernt", newest());
        run(new Undo());
        assertEquals("ABCDE", names("tech"));
        assertNull(newest());
    }

    @Test void whatWasAddedMeanwhileStaysInTheList() {
        run(new RemoveFromWatchlist("tech", "A.ETR"));
        assertEquals("„Demo A“ aus „Tech“ entfernt", newest());
        watchlists.add("tech", entry("X"));
        run(new Undo());
        assertEquals("ABCDEX", names("tech"));
    }

    @Test void valuesOfDifferentListsAreDifferentSteps() {
        run(new RemoveFromWatchlist("tech", "A.ETR"));
        run(new RemoveFromWatchlist("banks", "F.ETR"));
        run(new Undo());
        assertEquals("F", names("banks"));
        assertEquals("BCDE", names("tech"));
    }

    private void move(String from, String to, WatchlistPlace place, String... names) {
        run(new MoveWatchlistEntries(from, to, List.of(names).stream().map(name -> name + ".ETR").toList(), place));
    }

    @Test void valuesMovedToAnotherListComeBackToTheirPlace() {
        watchlists.add("banks", entry("D"));
        move("tech", "banks", null, "B", "D");
        assertEquals("ACE", names("tech"));
        assertEquals("FDB", names("banks"));
        assertEquals("2 Werte nach „Banken“ verschoben", newest());
        run(new Undo());
        assertEquals("ABCDE", names("tech"));
        assertEquals("FD", names("banks"), "what had been there before stays");
    }

    @Test void aValueThatWasMovedToWhereItStoodAlreadyReturnsOnBothLists() {
        watchlists.add("banks", entry("B"));
        assertEquals("FB", names("banks"));
        move("tech", "banks", new WatchlistPlace("", new ListingId("F.ETR")), "A", "B");
        assertEquals("CDE", names("tech"));
        assertEquals("ABF", names("banks"));
        run(new Undo());
        assertEquals("ABCDE", names("tech"));
        assertEquals("FB", names("banks"));
    }

    @Test void aValueComesBackOutOfAGroup() {
        move("tech", "tech", WatchlistPlace.in("Chips"), "C");
        assertEquals("CABDE", names("tech"));
        assertEquals("„Demo C“ in die Gruppe „Chips“ verschoben", newest());
        move("tech", "tech", new WatchlistPlace("", new ListingId("B.ETR")), "E");
        assertEquals("CAEBD", names("tech"));
        assertEquals("„Demo E“ in der Reihenfolge verschoben", newest());
        run(new Undo());
        assertEquals("CABDE", names("tech"));
        move("tech", "tech", WatchlistPlace.END, "C");
        assertEquals("„Demo C“ aus der Gruppe genommen", newest());
        run(new Undo());
        run(new Undo());
        assertEquals("ABCDE", names("tech"));
        assertTrue(watchlists.find("tech").orElseThrow().groups().isEmpty());
    }

    @Test void manyValuesAddedAtOnceLeaveTogether() {
        run(new AddManyToWatchlist("tech", null, List.of(entry("X").withGroup("Chips"), entry("B"), entry("Y"), entry("Z").withGroup("Chips"))));
        assertEquals("XZABCDEY", names("tech"), "each at the end of its group, and what is there already stays where it is");
        assertEquals("3 Werte zu „Tech“ hinzugefügt", newest());
        watchlists.add("tech", entry("V"));
        run(new Undo());
        assertEquals("ABCDEV", names("tech"));
        run(new AddManyToWatchlist("tech", null, List.of(entry("A"), entry("B"))));
        assertNull(newest(), "nothing has changed");
    }

    @Test void aListMadeForManyValuesGoesWithThem() {
        run(new AddManyToWatchlist("chips", "Chips", List.of(entry("X"), entry("Y"))));
        assertEquals("XY", names("chips"));
        assertEquals("„Chips“ mit 2 Werten angelegt", newest());
        run(new Undo());
        assertTrue(watchlists.find("chips").isEmpty());
        // Once the user has put something of his own on it the list stays.
        run(new AddManyToWatchlist("chips", "Chips", List.of(entry("X"), entry("Y"))));
        watchlists.add("chips", entry("Z"));
        run(new Undo());
        assertEquals("Z", names("chips"));
    }

    @Test void whatIsPutWhereItStoodIsNoStep() {
        move("tech", "tech", new WatchlistPlace("", new ListingId("C.ETR")), "B");
        assertEquals("ABCDE", names("tech"));
        assertNull(newest());
    }

    @Test void aDeletedListComesBackAtItsPlace() {
        run(new DeleteWatchlist("tech"));
        assertEquals("Watchlist „Tech“ gelöscht", newest());
        assertEquals(List.of("banks"), watchlists.all().stream().map(Watchlist::id).toList());
        run(new Undo());
        assertEquals(List.of("tech", "banks"), watchlists.all().stream().map(Watchlist::id).toList());
        assertEquals("ABCDE", names("tech"));
    }

    @Test void theOnlyListComesBackAloneAgain() {
        run(new DeleteWatchlist("banks"));
        run(new DeleteWatchlist("tech"));
        assertEquals(1, watchlists.all().size(), "there is always one");
        run(new Undo());
        assertEquals(List.of("tech"), watchlists.all().stream().map(Watchlist::id).toList());
    }

    // ── The history itself ─────────────────────────────────────

    @Test void aStepThatCannotGoBackAnyMoreIsPassedOver() {
        UndoHistory history = new UndoHistory();
        List<String> told = new java.util.ArrayList<>();
        history.observe(change -> told.add((change.undone() ? "back " : "done ") + change.step().what()));
        history.add(new UndoHistory.Step("first", () -> true));
        history.add(new UndoHistory.Step("second", () -> false));
        assertEquals("first", history.undo().orElseThrow().what());
        assertEquals(List.of("done first", "done second", "back second", "back first"), told);
        assertTrue(history.undo().isEmpty());
    }

    @Test void onlySoManyStepsAreRemembered() {
        UndoHistory history = new UndoHistory();
        for (int i = 0; i < 100; i++) history.add(new UndoHistory.Step("step " + i, () -> true));
        int count = 0;
        while (history.undo().isPresent()) count++;
        assertEquals(30, count);
    }
}
