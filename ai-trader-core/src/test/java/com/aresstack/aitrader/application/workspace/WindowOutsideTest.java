package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.aresstack.aitrader.application.workspace.WorkspaceState.FOCUS_GROUP;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A window beside the main window, e.g. on a second screen: it is there whichever perspective is shown, so it works in
 * every one of them, goes along with the linked windows on screen and stands where it stood after a restart.
 */
class WindowOutsideTest {
    private static final WindowPlacement LEFT_SCREEN = new WindowPlacement(-1800, 60, 900, 700, false);

    private final Instrument sap = share("DE0007164600", "SAP"), eon = share("DE000ENAG999", "EOAN"), bmw = share("DE0005190003", "BMW");
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;

    private static Instrument share(String isin, String symbol) {
        return new Instrument(isin, symbol + " AG", "", "", "", isin.substring(5, 11), null, List.of("ETR"), symbol, "Aktie");
    }

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".ETR"), instrument.id(), "ETR", "Xetra", "EUR", null);
    }

    @BeforeEach void start() {
        if (perspectives != null) perspectives.close();
        perspectives = new Perspectives(new WorkspaceStore() {
            @Override public PerspectiveSet load() { return saved.get(); }
            @Override public void save(PerspectiveSet set) { saved.set(set); }
        });
        perspectives.load();
        MarketOverview overview = new MarketOverview(query -> List.of(sap, eon, bmw).stream().filter(share -> share.id().equals(query)).toList(),
                share -> List.of(listing(share)), null, listing -> null, List::of);
        bus = new WorkspaceCommandBus(perspectives, overview, null, null, null, Runnable::run);
        bus.connectionChanged(ConnectionState.CONNECTED);
    }

    @AfterEach void stop() {
        perspectives.close();
    }

    private CommandResult run(WorkspaceCommand command) {
        CommandResult result = bus.execute(command).join();
        assertTrue(result.ok(), result.message());
        return result;
    }

    private WorkspaceState state() {
        return perspectives.active().state();
    }

    /** The window in whichever perspective it is. */
    private WorkspaceState home(String panelId) {
        return perspectives.ids().stream().map(id -> perspectives.workspace(id).orElseThrow().state())
                .filter(state -> state.panel(panelId).isPresent()).findFirst().orElseThrow();
    }

    private PanelState panel(String panelId) {
        return home(panelId).panel(panelId).orElseThrow();
    }

    private String shown(String panelId) {
        return home(panelId).selectionOf(panelId).map(selection -> selection.instrument().symbol()).orElse("-");
    }

    private String window(PanelKind kind) {
        return run(new OpenPanel(kind, FOCUS_GROUP, null, false)).reference();
    }

    private String chart(Instrument share) {
        return run(OpenInstrumentPanel.of(PanelKind.CHART, share, listing(share))).reference();
    }

    private String outside(String panelId) {
        run(new UndockPanel(panelId, true));
        run(new PlaceOutside(panelId, LEFT_SCREEN));
        return panelId;
    }

    private String another() {
        return run(new CreatePerspective("Zweite", null)).reference();
    }

    private void pick(Instrument share) {
        run(SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share, listing(share)));
    }

    private long charts() {
        return state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count();
    }

    @Test void afterARestartItStandsWhereItStood() {
        String company = outside(window(PanelKind.COMPANY)), inside = window(PanelKind.QUOTE);
        run(new UndockPanel(inside, true));
        run(new PlaceOutside(inside, new WindowPlacement(2000, 0, 500, 400, true)));
        run(new UndockPanel(inside, false));
        perspectives.saveNow();
        start();
        PanelState again = state().panels().stream().filter(PanelState::undocked).reduce((one, other) -> fail("two")).orElseThrow();
        assertEquals(panel(again.panelId()).kind(), PanelKind.COMPANY);
        assertNotEquals(company, again.panelId());
        assertEquals(LEFT_SCREEN, again.outside());
        assertEquals(new WindowPlacement(2000, 0, 500, 400, true), state().panels().stream().filter(panel -> panel.kind() == PanelKind.QUOTE && state().inCenter(panel.panelId()))
                .findFirst().orElseThrow().outside(), "a window that came in again knows its place outside, too");
    }

    @Test void itWorksWhileAnotherPerspectiveIsShown() {
        String company = outside(window(PanelKind.COMPANY)), second = another();
        run(new FocusPanel(company));
        run(new ConfigureCompany(company, CompanyTab.ANALYSTS));
        assertEquals("ANALYSTS", panel(company).frontTab());
        String balance = run(new TakeOutTab(company, "BALANCE")).reference();
        assertTrue(panel(balance).undocked(), "beside the other one, not in a perspective nobody sees");
        run(AssignInstrument.of(company, bmw, listing(bmw)));
        assertEquals("BMW", shown(company));
        assertEquals(second, perspectives.activeId());
        run(new Undo());
        assertTrue(panel(company).tabNames().contains("BALANCE"));
        assertFalse(bus.execute(new FocusPanel(balance)).join().ok(), "it is gone, in every perspective");
    }

    @Test void theLinkedWindowsOnScreenGoTogether() {
        String company = outside(window(PanelKind.COMPANY)), behind = window(PanelKind.QUOTE), second = another(), there = window(PanelKind.QUOTE);
        pick(sap);
        assertEquals("SAP SAP", shown(there) + " " + shown(company));
        pick(eon);
        assertEquals("EOAN EOAN", shown(there) + " " + shown(company));

        // A list beside the main window speaks to the windows in it as well.
        String list = outside(window(PanelKind.WATCHLIST));
        run(new ActivatePerspective(PerspectiveTemplates.TODAY_ID));
        assertNotEquals(second, perspectives.activeId());
        run(PickInstrument.of(list, bmw, listing(bmw)).with(PickInstrument.Chart.NONE));
        assertEquals("BMW BMW", shown(there) + " " + shown(company));
        assertEquals("BMW", shown(behind));
        assertEquals("BMW", state().selection(FOCUS_GROUP).orElseThrow().instrument().symbol());

        MarketScope.Place place = MarketScope.Place.country("DE", "Deutschland");
        run(new ShowPlace(list, place));
        assertEquals(place, state().scope(FOCUS_GROUP).place());
    }

    @Test void itLeadsLikeAnyOtherWindow() {
        String outside = outside(chart(sap));
        another();
        String leading = chart(eon), linked = window(PanelKind.COMPANY);
        assertEquals("EOAN", shown(linked));
        run(new FocusPanel(outside));
        assertEquals("SAP", shown(linked), "the user has turned to the window on the other screen");
        run(new FocusPanel(linked));
        assertEquals("SAP", shown(linked));
        run(new FocusPanel(leading));
        assertEquals("EOAN", shown(linked));
        run(AssignInstrument.of(outside, bmw, listing(bmw)));
        assertEquals("BMW", shown(linked));
        assertEquals("EOAN", shown(leading));
    }

    @Test void aPickOpensAChartOnlyWhereNoneIsOnScreen() {
        String chart = outside(window(PanelKind.CHART)), list = outside(window(PanelKind.WATCHLIST));
        another();
        long before = charts();
        assertEquals(chart, run(PickInstrument.of(null, sap, listing(sap))).reference(), "the chart on the other screen shows it");
        assertEquals("SAP", shown(chart));
        assertEquals(chart, run(PickInstrument.of(list, eon, listing(eon))).reference());
        assertEquals("EOAN", shown(chart));
        assertEquals(before, charts());

        run(new ClosePanel(chart));
        String opened = run(PickInstrument.of(list, bmw, listing(bmw))).reference();
        assertTrue(state().panel(opened).isPresent(), "a new one opens where the user sees it");
        assertEquals("BMW", shown(opened));
    }

    @Test void itComesInWithItsPerspective() {
        String first = perspectives.activeId(), company = outside(window(PanelKind.COMPANY)), second = another();
        run(new UndockPanel(company, false));
        assertEquals(first, perspectives.activeId(), "the user sees where it went");
        assertFalse(panel(company).undocked());

        outside(company);
        run(new ActivatePerspective(second));
        run(new MoveTool(company, "RIGHT_TOP", 0));
        assertEquals(first, perspectives.activeId());
        assertFalse(panel(company).undocked());
        run(new MoveTool(company, ToolArrangement.CENTER, 0));
        assertFalse(panel(company).undocked(), "taken from the side into the middle it stays in the main window");
    }

    @Test void aClosedOneComesBackToItsPlace() {
        String company = outside(window(PanelKind.COMPANY));
        run(new ClosePanel(company));
        run(new Undo());
        assertEquals(LEFT_SCREEN, panel(company).undocked() ? panel(company).outside() : null);

        // Its only tab goes into another window and back.
        String home = window(PanelKind.COMPANY), analysts = run(new TakeOutTab(home, "ANALYSTS", new WindowPlace.Outside(LEFT_SCREEN))).reference();
        run(new MoveTab(analysts, "ANALYSTS", home));
        assertTrue(state().panel(analysts).isEmpty());
        run(new Undo());
        assertEquals(LEFT_SCREEN, panel(analysts).undocked() ? panel(analysts).outside() : null);
    }

    @Test void aLessonStaysApart() {
        String company = outside(window(PanelKind.COMPANY));
        pick(sap);
        String lesson = run(new CreatePerspective("Lektion", null, true)).reference(), there = window(PanelKind.QUOTE);
        pick(eon);
        assertEquals("EOAN SAP", shown(there) + " " + shown(company));
        run(AssignInstrument.of(company, bmw, listing(bmw)));
        assertEquals("EOAN", shown(there));
        run(new ClosePerspective(lesson));
        assertEquals("BMW", shown(company));
    }

    @Test void whatIsInTheBackgroundChangesNothingOnScreen() {
        String hidden = window(PanelKind.ORDER);
        pick(sap);
        another();
        String there = window(PanelKind.QUOTE);
        pick(eon);
        // A window nobody sees turns to a security by itself, e.g. to that of an order begun.
        run(new TurnToInstrument(hidden, bmw, listing(bmw)));
        assertEquals("BMW", shown(hidden));
        assertEquals("EOAN", shown(there));
    }
}
