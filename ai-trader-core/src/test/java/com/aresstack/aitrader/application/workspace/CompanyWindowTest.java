package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.CompanySettings;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.*;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** One window "Unternehmen" with tabs: what were windows of their own leads to a tab of it, also in stored layouts. */
class CompanyWindowTest {
    private final Instrument bank = new Instrument("DEMO1", "Demo Bank", "", "", "", "DEMO01", null, List.of("ETR"));
    private final Listing xetra = new Listing(new ListingId("DEMO1.ETR"), "DEMO1", "ETR", "Xetra", "EUR", null);
    private final AtomicReference<PerspectiveSet> saved = new AtomicReference<>(PerspectiveSet.empty());
    private final WorkspaceStore store = new WorkspaceStore() {
        @Override public PerspectiveSet load() { return saved.get(); }
        @Override public void save(PerspectiveSet set) { saved.set(set); }
    };
    private Perspectives perspectives;

    @AfterEach void close() {
        if (perspectives != null) perspectives.close();
    }

    private WorkspaceCommandBus bus() {
        perspectives = new Perspectives(store);
        perspectives.load();
        MarketOverview overview = new MarketOverview(query -> List.of(bank), instrument -> List.of(xetra), null, listing -> null, List::of);
        return new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), null, null, Runnable::run);
    }

    private static String done(WorkspaceCommandBus bus, WorkspaceCommand command) throws Exception {
        CommandResult result = bus.execute(command).get();
        assertTrue(result.ok(), result.message());
        return result.reference();
    }

    private static CompanyTab tab(WorkspaceCommandBus bus, String panelId) {
        return assertInstanceOf(CompanySettings.class, bus.workspace().state().panel(panelId).orElseThrow().settings()).tab();
    }

    private static List<PanelState> windows(WorkspaceCommandBus bus) {
        return bus.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.COMPANY).toList();
    }

    @Test void anEntryOpensTheWindowOnItsTab() throws Exception {
        WorkspaceCommandBus bus = bus();
        done(bus, SelectInstrument.of("A", bank, xetra));
        // The window waits closed at the side; the entry shows it there, on the tab it names.
        String side = done(bus, OpenPanel.of(PanelKind.ANALYSTS));
        assertEquals(List.of(side), windows(bus).stream().map(PanelState::panelId).toList(), "no second window");
        assertTrue(bus.workspace().state().tools().isOpen(side));
        assertEquals(CompanyTab.ANALYSTS, tab(bus, side));

        String fresh = done(bus, OpenPanel.fresh(PanelKind.FUNDAMENTAL_CHART));
        assertNotEquals(side, fresh, "the menu opens another one");
        assertEquals(PanelKind.COMPANY, bus.workspace().state().panel(fresh).orElseThrow().kind());
        assertEquals(CompanyTab.FIGURES, tab(bus, fresh));
        assertEquals(CompanyTab.ANALYSTS, tab(bus, side), "every window keeps its own tab");
        assertEquals(xetra, bus.workspace().state().selectionOf(fresh).orElseThrow().listing(), "with the instrument in focus");

        String other = done(bus, OpenInstrumentPanel.of(PanelKind.ANALYSTS, bank, xetra));
        assertEquals(CompanyTab.ANALYSTS, tab(bus, other));
        assertEquals(CompanyTab.PROFILE, tab(bus, done(bus, OpenPanel.fresh(PanelKind.COMPANY))), "the window itself begins with the company");
    }

    @Test void anEntryPrefersTheWindowThatStandsOnItsTab() throws Exception {
        WorkspaceCommandBus bus = bus();
        done(bus, SelectInstrument.of("A", bank, xetra));
        String side = windows(bus).get(0).panelId();
        String analysts = done(bus, OpenPanel.fresh(PanelKind.ANALYSTS));
        assertEquals(analysts, done(bus, OpenPanel.of(PanelKind.ANALYSTS)));
        assertEquals(CompanyTab.PROFILE, tab(bus, side), "the other one is not turned");
        assertEquals(analysts, bus.workspace().state().panelOfKind(PanelKind.ANALYSTS).orElseThrow().panelId());
        assertEquals(side, bus.workspace().state().panelOfKind(PanelKind.COMPANY).orElseThrow().panelId());

        // Nobody stands on the figures: the first one is turned there.
        assertTrue(bus.execute(new ShowTool("fundamental_chart", true)).get().ok());
        assertEquals(CompanyTab.FIGURES, tab(bus, side));
        assertTrue(bus.workspace().state().tools().isOpen(side));
        // The window by its own name comes as it stands, and putting it away turns nothing.
        assertTrue(bus.execute(new ShowTool("company", true)).get().ok());
        assertEquals(CompanyTab.FIGURES, tab(bus, side));
        assertTrue(bus.execute(new ShowTool("fundamental_chart", false)).get().ok());
        assertFalse(bus.workspace().state().tools().isOpen(side));
    }

    @Test void theUsersTabIsStoredWithTheWindow() throws Exception {
        WorkspaceCommandBus bus = bus();
        done(bus, SelectInstrument.of("A", bank, xetra));
        String window = done(bus, OpenPanel.fresh(PanelKind.COMPANY));
        done(bus, new ConfigureCompany(window, CompanyTab.DIVIDENDS));
        assertEquals(CompanyTab.DIVIDENDS, tab(bus, window));
        assertFalse(bus.execute(new ConfigureCompany("ghost", CompanyTab.BALANCE)).get().ok());
        done(bus, new ShowQuarters(window, true));
        done(bus, new ConfigureCompany(window, CompanyTab.BALANCE));
        done(bus, new ConfigureCompany(window, CompanyTab.DIVIDENDS));
        assertEquals(new CompanySettings(CompanyTab.DIVIDENDS, true), bus.workspace().state().panel(window).orElseThrow().settings(), "another tab changes nothing but the tab");
        String chart = done(bus, OpenPanel.fresh(PanelKind.CHART));
        done(bus, new ConfigureCompany(chart, CompanyTab.BALANCE));
        assertInstanceOf(PanelSettings.ChartSettings.class, bus.workspace().state().panel(chart).orElseThrow().settings(), "only the company window has tabs");

        perspectives.saveNow();
        perspectives.close();
        WorkspaceCommandBus again = bus();
        assertEquals(List.of(CompanyTab.PROFILE, CompanyTab.DIVIDENDS), windows(again).stream().map(panel -> tab(again, panel.panelId())).toList());
    }

    // ── Stored by earlier versions ─────────────────────────────

    private static PanelConfiguration side(PanelKind kind, String group, String slot, boolean open) {
        return new PanelConfiguration(kind, group, PanelSettings.NoSettings.INSTANCE, 0, 0, null, false, slot, open, false,
                PanelConfiguration.PINNED.equals(group) ? new SelectionReference("DEMO1", "Demo Bank", "DEMO1.ETR") : null);
    }

    /** The company windows of a perspective stored with these ones: where they are, whether open, and their tab. */
    private List<String> restored(PanelConfiguration... panels) {
        List<PanelConfiguration> all = new ArrayList<>(List.of(side(PanelKind.WATCHLIST, null, "LEFT_TOP", true)));
        all.addAll(List.of(panels));
        WorkspaceConfiguration former = new WorkspaceConfiguration("own", "Eigene", ToolArrangement.empty(), all, Map.of());
        // The user knows all built-in perspectives already, so none of them comes to the front.
        List<String> known = new ArrayList<>(List.of(FormerLayouts.DONE));
        PerspectiveTemplates.all().forEach(template -> known.add(template.id()));
        saved.set(new PerspectiveSet(List.of(former), "own", known));
        if (perspectives != null) perspectives.close();
        WorkspaceCommandBus bus = bus();
        WorkspaceState state = bus.workspace().state();
        assertTrue(state.panels().stream().allMatch(panel -> panel.kind() == panel.kind().window()), "no window of a former kind is left");
        return windows(bus).stream().map(panel -> state.placement(panel.panelId()) + (state.tools().isOpen(panel.panelId()) ? " open " : " ")
                + tab(bus, panel.panelId())).toList();
    }

    @Test void formerSideWindowsBecomeOneWindowOnTheTabThatWasSeen() {
        PanelConfiguration company = side(PanelKind.COMPANY, "A", "RIGHT_BOTTOM", false), analysts = side(PanelKind.ANALYSTS, "A", "RIGHT_BOTTOM", false);
        assertEquals(List.of("RIGHT_BOTTOM PROFILE"), restored(company, analysts), "both were closed");
        assertEquals(List.of("RIGHT_BOTTOM open ANALYSTS"), restored(company, side(PanelKind.ANALYSTS, "A", "RIGHT_BOTTOM", true)));
        assertEquals(List.of("RIGHT_BOTTOM open PROFILE"), restored(side(PanelKind.COMPANY, "FOKUS", "RIGHT_BOTTOM", true), analysts));
        assertEquals(List.of("LEFT_BOTTOM ANALYSTS"), restored(side(PanelKind.ANALYSTS, null, "LEFT_BOTTOM", false)), "the user had closed the other one for good");
        assertEquals(List.of("LEFT_BOTTOM open FIGURES", "RIGHT_BOTTOM open ANALYSTS"), restored(company,
                side(PanelKind.FUNDAMENTAL_CHART, "A", "LEFT_BOTTOM", true), side(PanelKind.ANALYSTS, "A", "RIGHT_BOTTOM", true)), "both were seen side by side");
    }

    @Test void formerWindowsOfTheMiddleAndPinnedOnesStayWhereTheyAre() {
        PanelConfiguration chart = new PanelConfiguration(PanelKind.FUNDAMENTAL_CHART, null, PanelSettings.NoSettings.INSTANCE, 0, 0, PanelBounds.share(0, 0, 0.5, 1),
                false, null, false, false, new SelectionReference("DEMO1", "Demo Bank", "DEMO1.ETR"));
        assertEquals(List.of("CENTER FIGURES", "RIGHT_BOTTOM PROFILE", "RIGHT_BOTTOM open ANALYSTS"), restored(chart,
                side(PanelKind.COMPANY, "A", "RIGHT_BOTTOM", false), side(PanelKind.ANALYSTS, PanelConfiguration.PINNED, "RIGHT_BOTTOM", true)));
        PanelState middle = perspectives.active().state().panels().stream().filter(panel -> panel.shows(PanelKind.FUNDAMENTAL_CHART)).findFirst().orElseThrow();
        assertEquals(PanelBounds.share(0, 0, 0.5, 1), middle.bounds());
        assertEquals("DEMO1", perspectives.pendingSelection("own", middle.selectionGroup()).orElseThrow().instrumentId(), "its security comes along");
    }

    @Test void twoWindowsOfTodayStayTwo() {
        PanelConfiguration first = new PanelConfiguration(PanelKind.COMPANY, "FOKUS", new CompanySettings(CompanyTab.BALANCE), 0, 0, null, false, "RIGHT_BOTTOM", true);
        PanelConfiguration second = new PanelConfiguration(PanelKind.COMPANY, "FOKUS", new CompanySettings(CompanyTab.ANALYSTS), 0, 0, null, false, "RIGHT_BOTTOM", false);
        assertEquals(List.of("RIGHT_BOTTOM open BALANCE", "RIGHT_BOTTOM ANALYSTS"), restored(first, second));
    }

    @Test void aTemplateThatNamesTheAnalystsOpensTheWindowOnTheirTab() {
        PanelConfiguration window = PerspectiveTemplates.panels(Set.of(PanelKind.ANALYSTS), List.of()).stream()
                .filter(panel -> panel.kind() == PanelKind.COMPANY).findFirst().orElseThrow();
        assertTrue(window.open());
        assertEquals(new CompanySettings(CompanyTab.ANALYSTS), window.settings());
        for (WorkspaceConfiguration template : PerspectiveTemplates.all()) {
            assertTrue(template.panels().stream().allMatch(panel -> panel.kind() == panel.kind().window()), template.id());
        }
    }

    @Test void entriesAndTabsKnowEachOther() {
        for (PanelKind entry : List.of(PanelKind.ANALYSTS, PanelKind.FUNDAMENTAL_CHART)) {
            assertEquals(entry, CompanyTab.of(entry).orElseThrow().entry());
            assertEquals(PanelKind.COMPANY, entry.window());
            assertTrue(entry.inMenu(), "the entry stays in the menu");
        }
        assertEquals(PanelKind.COMPANY, CompanyTab.FORECAST.entry());
        PanelState window = new PanelState("company-1", PanelKind.COMPANY, null, new CompanySettings(CompanyTab.ANALYSTS), 0, 0, false);
        assertEquals(PanelKind.ANALYSTS, window.entry(), "help is about the tab in front");
        assertEquals(PanelKind.COMPANY, window.withSettings(new CompanySettings(CompanyTab.BALANCE)).entry());
        assertEquals(PanelKind.NEWS, new PanelState("news-1", PanelKind.NEWS, null, null, 0, 0, false).entry());
        for (PanelKind kind : PanelKind.values()) assertEquals(kind != kind.window(), CompanyTab.of(kind).isPresent(), kind.name());
    }
}
