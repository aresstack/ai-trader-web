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
        assertEquals(10, handled);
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
