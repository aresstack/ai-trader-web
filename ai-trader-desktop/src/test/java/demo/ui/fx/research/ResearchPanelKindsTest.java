package demo.ui.fx.research;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import demo.ui.fx.shell.PerspectiveView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every research kind has an icon and a default place; registered overview kinds become tabs in order. */
class ResearchPanelKindsTest {
    @Test void everyKindHasAnIconAndAPlace() {
        int handled = 0;
        for (PanelKind kind : PanelKind.values()) {
            if (!ResearchPanels.handles(kind)) continue;
            handled++;
            assertFalse(PerspectiveView.icon(kind).isBlank(), kind.name());
            assertNotNull(PerspectiveTemplates.defaultPlacement(kind), kind.name());
        }
        // At least so many, not exactly: a new window must not turn this red, it is checked above like the others.
        assertTrue(handled >= 19, handled + " kinds");
    }

    /** A window that is still being built is offered nowhere, so nobody opens an empty one. */
    @Test void aSlotIsOfferedOnceItsFeatureHasRegisteredAView() {
        var services = new com.aresstack.aitrader.application.research.ResearchServices();
        ResearchViews views = new ResearchViews();
        services.provide(ResearchViews.class, views);
        var context = new demo.ui.fx.workspace.DesktopContext(null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, services);
        assertFalse(ResearchPanels.offered(context, PanelKind.TODAY));
        assertTrue(ResearchPanels.offered(context, PanelKind.CHART));
        assertTrue(ResearchPanels.offered(context, PanelKind.SCREENER));
        views.panel(PanelKind.TODAY, (state, desk, workspace) -> null);
        assertTrue(ResearchPanels.offered(context, PanelKind.TODAY));
        assertFalse(ResearchPanels.offered(context, PanelKind.SCHOOL));
    }

    @Test void onlyRegisteredOverviewKindsBecomeTabsInFixedOrder() {
        ResearchViews views = new ResearchViews();
        assertTrue(views.overviewTabs().isEmpty());
        views.panel(PanelKind.EVENT_CALENDAR, (state, context, workspace) -> null);
        views.panel(PanelKind.SCREENER, (state, context, workspace) -> null);
        views.panel(PanelKind.ETF_SCREENER, (state, context, workspace) -> null);
        assertEquals(java.util.List.of(PanelKind.SCREENER, PanelKind.EVENT_CALENDAR), views.overviewTabs());
    }

    @Test void sectionsAreSortedAndReplaceableById() {
        ResearchViews views = new ResearchViews();
        views.section("sector", "Branchenumfeld", 300, (context, workspace) -> null);
        views.section("news", "Nachrichten", 100, (context, workspace) -> null);
        views.section("news", "Meldungen", 100, (context, workspace) -> null);
        assertEquals(java.util.List.of("Meldungen", "Branchenumfeld"),
                views.sections().stream().map(ResearchViews.SectionEntry::title).toList());
    }
}
