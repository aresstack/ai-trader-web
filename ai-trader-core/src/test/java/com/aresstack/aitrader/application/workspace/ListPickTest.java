package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.aresstack.aitrader.application.workspace.ColourGroup.YELLOW;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP;
import static com.aresstack.aitrader.application.workspace.WorkspaceState.FOCUS_GROUP;
import static org.junit.jupiter.api.Assertions.*;

/** A double click or Enter on a row of a list: who shows it, and that there is a chart to be seen with it. */
class ListPickTest {
    private final Instrument sap = new Instrument("DE0007164600", "SAP SE", "", "", "", "716460", null, List.of("ETR"), "SAP", "Aktie");
    private final Instrument eon = new Instrument("DE000ENAG999", "E.ON SE", "", "", "", "ENAG99", null, List.of("ETR"), "EOAN", "Aktie");
    private final Instrument nowhere = new Instrument("DE000NOWHERE", "Ohne Börse", "", "", "", "NOWHER", null, List.of(), "NIX", "Aktie");
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return PerspectiveSet.empty(); }
        @Override public void save(PerspectiveSet perspectives) { }
    };
    private final MarketOverview overview = new MarketOverview(query -> List.of(sap, eon).stream().filter(instrument -> instrument.id().equals(query)).toList(),
            instrument -> List.of(listing(instrument)), null, listing -> null, List::of);
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;
    private String list;

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "ETR", "EUR", null);
    }

    @BeforeEach void start() {
        perspectives = new Perspectives(store);
        perspectives.load();
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, Runnable::run);
        run(new CreatePerspective("Leer", null));
        run(new PlaceWindows(state().perspectiveId(), 1200, 800, 0, true));
        list = run(OpenPanel.of(PanelKind.WATCHLIST)).reference();
        assertFalse(state().inCenter(list), "the list stands at the side, as usual");
    }

    @AfterEach void tearDown() {
        perspectives.close();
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

    private List<PanelState> charts() {
        return state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).toList();
    }

    private String pick(Instrument instrument) {
        return run(PickInstrument.of(list, instrument, listing(instrument))).reference();
    }

    private String window(PanelKind kind, Instrument own) {
        return run(OpenInstrumentPanel.of(kind, own, listing(own))).reference();
    }

    private String linked(PanelKind kind) {
        return run(OpenPanel.fresh(kind)).reference();
    }

    private String shown(String panelId) {
        return state().selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private String inFront() {
        return state().frontWindow().map(PanelState::panelId).orElse("-");
    }

    private void fill(String panelId) {
        run(new MaximizePanel(panelId, true));
        run(new FocusPanel(panelId));
    }

    // ── A chart to be seen ─────────────────────────────────────

    @Test void withoutALinkedChartOneOpensAndGoesOnFollowing() {
        String chart = pick(sap);
        assertTrue(panel(chart).followsFocus());
        assertEquals("SAP", shown(chart));
        assertEquals(chart, inFront());

        assertEquals(chart, pick(eon));
        assertEquals("EOAN", shown(chart));
        assertEquals(1, charts().size());
    }

    @Test void aChartWithAnInstrumentOfItsOwnIsNoneThatGoesByTheList() {
        String own = window(PanelKind.CHART, sap);
        String chart = pick(eon);
        assertNotEquals(own, chart);
        assertEquals("EOAN", shown(chart));
        assertEquals("SAP", shown(own));
    }

    @Test void whoeverOpensAnotherWindowForThePickAsksForNoChart() {
        CommandResult result = run(PickInstrument.of(list, sap, listing(sap)).with(Chart.NONE));
        assertNull(result.reference());
        assertTrue(charts().isEmpty());
        assertEquals("SAP", state().selection(DEFAULT_GROUP).orElseThrow().instrument().symbol());
    }

    @Test void aHiddenChartComesForward() {
        String chart = linked(PanelKind.CHART), own = window(PanelKind.CHART, sap);
        fill(own);
        assertEquals(chart, pick(eon));
        assertEquals(chart, inFront());
    }

    @Test void nothingMovesWhileAWindowThatGoesByTheListIsInSight() {
        String chart = linked(PanelKind.CHART), briefing = linked(PanelKind.STOCK_BRIEFING);
        fill(briefing);

        pick(sap);
        assertEquals(briefing, inFront());
        assertEquals("SAP", shown(briefing));

        run(PickInstrument.of(list, eon, listing(eon)).with(Chart.IN_FRONT));
        assertEquals(chart, inFront(), "the user asked for the chart");
        assertEquals("EOAN", shown(chart));
    }

    @Test void aChartThatIsHalfCoveredStaysWhereItIs() {
        String chart = linked(PanelKind.CHART), own = window(PanelKind.CHART, sap);
        run(new MovePanel(chart, new PanelBounds(0, 0, 800, 800, 1200, 800)));
        run(new MovePanel(own, new PanelBounds(480, 0, 720, 800, 1200, 800)));
        run(new FocusPanel(own));
        pick(eon);
        assertEquals(own, inFront());

        run(new MovePanel(own, new PanelBounds(240, 0, 960, 800, 1200, 800)));
        pick(sap);
        assertEquals(chart, inFront());
    }

    @Test void aParkedChartComesBack() {
        String chart = linked(PanelKind.CHART);
        run(new MinimizePanel(chart, true));
        assertEquals(chart, pick(sap));
        assertFalse(panel(chart).minimized());
        assertEquals(chart, inFront());
    }

    @Test void theChartOnScreenIsTheOneMeantAndNotAParkedOne() {
        String parked = linked(PanelKind.CHART), chart = linked(PanelKind.CHART), own = window(PanelKind.CHART, sap);
        run(new FocusPanel(parked));
        run(new MinimizePanel(parked, true));
        fill(own);
        assertEquals(chart, pick(eon));
        assertEquals(chart, inFront());
        assertTrue(panel(parked).minimized());
    }

    @Test void aChartAtTheSideIsShownInItsSlot() {
        String chart = linked(PanelKind.CHART), other = linked(PanelKind.QUOTE);
        String slot = state().placement(list).equals("LEFT_TOP") ? "RIGHT_TOP" : "LEFT_TOP";
        run(new MoveTool(chart, slot, 0));
        run(new MoveTool(other, slot, 0));
        assertFalse(state().onScreen(panel(chart)));

        assertEquals(chart, pick(sap));
        assertTrue(state().onScreen(panel(chart)));
        assertEquals(slot, state().placement(chart));

        String own = window(PanelKind.CHART, eon);
        pick(sap);
        assertEquals(own, inFront());
        assertEquals(2, charts().size(), "it can be seen at the side");
    }

    @Test void aChartInTheSlotOfTheListTakesNotItsPlace() {
        String chart = linked(PanelKind.CHART);
        run(new MoveTool(chart, state().placement(list), 1));
        run(new ShowTool(list, true));

        String shows = pick(sap);
        assertNotEquals(chart, shows);
        assertTrue(state().onScreen(panel(list)));
        assertEquals("SAP", shown(shows));
        assertEquals(shows, pick(eon));
    }

    @Test void aWindowOfItsOwnCountsAsSeen() {
        String chart = linked(PanelKind.CHART), own = window(PanelKind.CHART, sap);
        run(new UndockPanel(chart, true));
        fill(own);
        assertEquals(chart, pick(eon));
        assertEquals(own, inFront());
    }

    // ── Colours and lists of their own ─────────────────────────

    @Test void aColouredListOpensAChartOfItsColour() {
        String plain = linked(PanelKind.CHART);
        pick(sap);
        run(new LinkPanel(list, YELLOW.id()));

        String chart = pick(eon);

        assertEquals(YELLOW, panel(chart).colour().orElseThrow());
        assertEquals("EOAN", shown(chart));
        assertEquals("SAP", shown(plain));
        assertEquals(chart, pick(sap));
        assertEquals(2, charts().size());
    }

    @Test void anUnlinkedListOpensAChartOfItsOwnForEveryValue() {
        String plain = linked(PanelKind.CHART);
        pick(sap);
        run(new LinkPanel(list, null));

        String chart = pick(eon);

        assertFalse(panel(chart).linked());
        assertEquals("EOAN", shown(chart));
        assertEquals("SAP", shown(plain));
        assertEquals("SAP", state().selection(DEFAULT_GROUP).orElseThrow().instrument().symbol(), "the order ticket stays as well");

        fill(plain);
        assertEquals(chart, pick(eon), "there is one with this value already");
        assertEquals(chart, inFront());
        assertEquals("SAP", shown(plain), "a chart that the program brings forward leads nobody");
        assertNotEquals(chart, pick(sap));
    }

    @Test void aCompanyNamedInTheNewsGoesWhereTheirChainLeads() {
        String plain = linked(PanelKind.CHART), news = linked(PanelKind.NEWS);
        run(PickInstrument.of(news, sap, listing(sap)));
        assertEquals("SAP", shown(plain));

        run(new LinkPanel(news, YELLOW.id()));
        String yellow = run(PickInstrument.of(news, eon, listing(eon))).reference();
        assertEquals(YELLOW, panel(yellow).colour().orElseThrow());
        assertEquals("EOAN", shown(yellow));
        assertEquals("EOAN", shown(plain), "it goes by the window the user is in, whatever its colour");
    }

    @Test void theNewsOfOneShareKeepItAndACompanyNamedInThemGetsItsChart() {
        String news = window(PanelKind.NEWS, sap);
        assertFalse(panel(news).linked());

        String chart = run(PickInstrument.of(news, eon, listing(eon))).reference();

        assertFalse(panel(chart).linked());
        assertEquals("EOAN", shown(chart));
        assertEquals("SAP", shown(news));
        assertEquals(chart, run(PickInstrument.byId(news, eon.id())).reference(), "there is one with this value already");
        assertNull(run(PickInstrument.of(news, eon, listing(eon)).with(Chart.NONE)).reference());
        assertEquals("SAP", shown(news));
    }

    @Test void theChartComesForwardFromBehindTheNewsTheValueWasPickedIn() {
        String chart = linked(PanelKind.CHART), news = run(new OpenPanel(PanelKind.NEWS, FOCUS_GROUP, null, false)).reference();
        assertTrue(state().inCenter(news));
        fill(news);
        assertEquals(chart, run(PickInstrument.of(news, eon, listing(eon))).reference());
        assertEquals(chart, inFront());
    }

    @Test void aViewInsideAWindowPicksForIt() {
        String overview = run(OpenPanel.of(PanelKind.INDICES)).reference();
        run(new LinkPanel(overview, YELLOW.id()));
        String chart = run(PickInstrument.byId(overview + ":screener", sap.id())).reference();
        assertEquals(YELLOW, panel(chart).colour().orElseThrow());
        assertEquals("SAP", shown(chart));
    }

    @Test void aPickOutsideOfAnyWindowIsMeantForEverybody() {
        run(new LinkPanel(list, YELLOW.id()));
        String chart = run(PickInstrument.of(null, sap, listing(sap))).reference();
        assertTrue(panel(chart).followsFocus());
        assertEquals("SAP", shown(chart));
    }

    // ── What cannot be shown, and two at a time ────────────────

    @Test void whatHasNoVenueOpensNoChart() {
        CommandResult result = bus.execute(PickInstrument.of(list, nowhere, null)).join();
        assertFalse(result.ok());
        assertTrue(charts().isEmpty());
    }

    @Test void twoPicksAtATimeOpenOneChart() {
        ExecutorService threads = Executors.newFixedThreadPool(4);
        try {
            WorkspaceCommandBus busy = new WorkspaceCommandBus(perspectives, overview, null, null, null, threads);
            for (int round = 0; round < 40; round++) {
                CompletableFuture<?>[] picks = new CompletableFuture<?>[4];
                for (int i = 0; i < picks.length; i++) {
                    Instrument instrument = i % 2 == 0 ? sap : eon;
                    picks[i] = busy.execute(PickInstrument.of(list, instrument, listing(instrument)));
                }
                CompletableFuture.allOf(picks).join();
                assertEquals(1, charts().size());
                busy.execute(new ClosePanel(charts().getFirst().panelId())).join();
            }
        } finally {
            threads.shutdownNow();
        }
    }
}
