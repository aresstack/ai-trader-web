package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.ui.TabRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The tabs of the search windows in windows of their own: each goes there as it is and is a search of its own beside the others. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FinderTabsApartTest extends FinderProgram {
    private static final String OTHER = "DEMO-QNDL";

    @Test void twoSearchesOnOneShareStandBesideEachOther() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        type(panel, "finder-target", "+15 %");
        type(panel, "finder-term", "3 Monate");
        String chosen = choose(panel, 2);
        Object rises = in(panel, ProductFinderView::shown);
        String first = shown(panel).tab(), second = desk.run(new WorkspaceCommand.OpenTab(panel, desk.instrument(SHARE), null));
        await("the next tab", () -> is(panel, view -> second.equals(shown(panel).tab()) && view.share() != null));
        type(panel, "finder-target", "-10 %");
        found(panel);
        String falling = choose(panel, 1);
        Object falls = in(panel, ProductFinderView::shown);

        // The one in front goes, with all that was said and chosen in it; the other one is there again.
        String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, second));
        opened.add(apart);
        assertEquals(List.of(second), shown(apart).tabs().stream().map(PanelTab::id).toList());
        for (int look = 0; look < 2; look++) {
            assertSame(falls, in(apart, ProductFinderView::shown), "nothing is asked again");
            assertSame(rises, in(panel, ProductFinderView::shown));
            assertTrue(text(apart, "finder-target").endsWith("(−10 %)"), text(apart, "finder-target"));
            assertEquals(falling, chosen(apart));
            assertTrue(text(panel, "finder-target").endsWith("(+15 %)"), text(panel, "finder-target"));
            assertEquals("in 3 Monaten", text(panel, "finder-term"));
            assertEquals(chosen, chosen(panel));
            Thread.sleep(700);
        }
        assertTrue(is(apart, ProductFinderView::settled) && is(panel, ProductFinderView::settled));

        // Each goes on by itself.
        type(panel, "finder-target", "+20 %");
        found(panel);
        assertTrue(text(apart, "finder-target").endsWith("(−10 %)"), text(apart, "finder-target"));
        onFx(() -> {
            view(apart).bar().pick(Kinds.offered(FinderKind.WARRANTS).getLast());
            return null;
        });
        found(apart);
        assertNotEquals(kinds(apart), kinds(panel));
        assertTrue(text(panel, "finder-target").endsWith("(+20 %)"), text(panel, "finder-target"));

        // Behind the other one again, and in front again.
        desk.run(new WorkspaceCommand.MoveTab(apart, second, panel));
        assertNull(onFx(() -> desk.workspace().state().panel(apart).orElse(null)), "the empty window has closed");
        assertEquals(List.of(first, second), shown(panel).tabs().stream().map(PanelTab::id).toList());
        assertEquals(second, shown(panel).tab());
        assertTrue(text(panel, "finder-target").endsWith("(−10 %)"), text(panel, "finder-target"));
        desk.run(new WorkspaceCommand.ShowTab(panel, first));
        assertTrue(text(panel, "finder-target").endsWith("(+20 %)"), text(panel, "finder-target"));
    }

    @Test void theFormGoesAlongWithItsRows() throws Exception {
        String panel = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        desk.run(new WorkspaceCommand.OpenTab(panel, desk.instrument(SHARE), null));
        String second = shown(panel).tab();
        onFx(() -> {
            ((ViewBox) desk.stage().getScene().getRoot().lookup("#finder-shows")).setValue(ViewBox.View.LIST);
            return null;
        });
        try {
            await("the form", () -> onFx(() -> filled(panel)));
            CriteriaView form = onFx(() -> criteria(panel));
            Object before = onFx(form::shown);
            onFx(() -> {
                TypeBox type = (TypeBox) form.lookup("#criteria-type");
                type.setValue(type.getItems().stream().filter(each -> each.label().contains("Bonus")).findFirst().orElseThrow());
                return null;
            });
            await("something else is looked for", () -> onFx(() -> filled(panel) && form.shown() != before));
            Object rows = onFx(form::shown);
            String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, second));
            opened.add(apart);
            assertSame(form, onFx(() -> criteria(apart)), "the form itself");
            assertSame(rows, onFx(() -> criteria(apart).shown()), "with the rows that were there");
            assertNotSame(form, onFx(() -> criteria(panel)));
            Thread.sleep(700);
            assertSame(rows, onFx(() -> criteria(apart).shown()), "nobody has been asked again");
            desk.run(new WorkspaceCommand.Undo());
            await("back in its window", () -> shown(panel).tabs().size() == 2);
            assertSame(form, onFx(() -> criteria(panel)));
        } finally {
            suggestions(true);
        }
    }

    @Test void theWindowForTheOtherKindGoesByTheOneUsedLast() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        String apart = desk.run(new WorkspaceCommand.OpenTab(panel, desk.instrument(SHARE), null));
        apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, apart));
        opened.add(apart);
        String certificates = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        found(certificates);
        type(panel, "finder-target", "+12 %");
        found(panel);
        assertEquals(opinion(panel), opinion(certificates), "one sentence for both kinds");
        type(apart, "finder-target", "-8 %");
        found(apart);
        assertEquals(View.FALLS, opinion(certificates).view());
        assertEquals(View.RISES, opinion(panel).view());
        type(certificates, "finder-target", "+5 %");
        found(certificates);
        assertEquals(opinion(certificates), opinion(apart), "it goes along with the one it has last spoken with");
        assertTrue(text(panel, "finder-target").endsWith("(+12 %)"), text(panel, "finder-target"));

        // Alone again it speaks of the same as the window for the other kind.
        desk.run(new WorkspaceCommand.ClosePanel(apart));
        type(certificates, "finder-target", "+7 %");
        found(certificates);
        assertEquals(opinion(certificates), opinion(panel));
    }

    // ── What is on screen ──────────────────────────────────────

    private static PanelState shown(String panel) {
        return desk.workspace().state().panel(panel).orElseThrow();
    }

    private static Opinion opinion(String panel) throws Exception {
        return in(panel, ProductFinderView::opinion);
    }

    private static String kinds(String panel) throws Exception {
        return in(panel, view -> ((KindBox) view.lookup("#finder-kinds")).getValue().id());
    }

    /** The user picks a product in the list. */
    private static String choose(String panel, int row) throws Exception {
        String key = found(panel).stream().filter(ProductRow::buyable).skip(row).findFirst().orElseThrow().key();
        onFx(() -> view(panel).table().choose(key));
        return key;
    }

    private static String chosen(String panel) throws Exception {
        return in(panel, view -> view.table().selectedRow().orElseThrow().key());
    }

    private static CriteriaView criteria(String panel) {
        return (CriteriaView) ((TabRow) desk.stage().getScene().getRoot().lookup("#finder-tabs-" + panel)).getParent().getParent().lookup(".criteria");
    }

    private static boolean filled(String panel) {
        CriteriaView criteria = criteria(panel);
        return criteria != null && !criteria.isBusy() && criteria.shown() != null;
    }
}
