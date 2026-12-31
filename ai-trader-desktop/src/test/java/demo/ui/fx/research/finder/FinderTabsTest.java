package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TabRow;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The tabs of the search windows: each is a search of its own, with its share, its sentence and its criteria. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FinderTabsTest extends FinderProgram {
    private static final String OTHER = "DEMO-QNDL";

    @Test void aTabStaysAsItIsWhileTheNextOneGoesOn() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        type(panel, "finder-target", "+15 %");
        type(panel, "finder-term", "3 Monate");
        String product = found(panel).stream().filter(ProductRow::buyable).skip(2).findFirst().orElseThrow().key();
        onFx(() -> view(panel).table().choose(product));
        assertEquals("[x Arvenix Systems]", row(panel), "opened for this share, so it keeps it");

        click(panel, "#tab-new");
        await("the next one is linked and in front", () -> row(panel).equals("x Arvenix Systems [~ Arvenix Systems]"));
        assertTrue(text(panel, "finder-target").endsWith("(+15 %)"), "it begins where the user is: " + text(panel, "finder-target"));
        type(panel, "finder-target", "-10 %");
        found(panel);
        assertEquals(View.FALLS, in(panel, ProductFinderView::opinion).view());

        // Back to the first one: everything is there again before the next picture is painted.
        String front = shown(panel).tabs().getFirst().id();
        desk.run(new WorkspaceCommand.ShowTab(panel, front));
        await("it is in front", () -> row(panel).equals("[x Arvenix Systems] ~ Arvenix Systems"));
        assertTrue(text(panel, "finder-target").endsWith("(+15 %)"), text(panel, "finder-target"));
        assertEquals("in 3 Monaten", text(panel, "finder-term"));
        assertEquals(product, in(panel, view -> view.table().selectedRow().orElseThrow().key()), "with the product the user has chosen");
        assertTrue(is(panel, ProductFinderView::settled), "nothing is asked again");

        // Another share chosen elsewhere reaches the linked one, although it is behind.
        pick(OTHER);
        await("only that one goes along", () -> row(panel).equals("[x Arvenix Systems] ~ " + desk.instrument(OTHER).name()));
        assertEquals(desk.instrument(SHARE).name(), in(panel, view -> view.share().name()));
        click(panel, "#tab-" + shown(panel).tabs().get(1).id());
        await("its own share", () -> is(panel, view -> view.share() != null && view.share().sameAs(share(OTHER))));
        found(panel);
        assertEquals("Optionsscheine – " + desk.instrument(OTHER).name(), in(panel, view -> view.titleProperty().getValue()));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                return null;
            });
            desk.shot("finder-tabs-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
        }
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    @Test void theChainInTheTitleAndTheOneOfTheTabAreTheSame() throws Exception {
        String panel = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        found(panel);
        String first = shown(panel).tab();
        click(panel, "#tab-link-" + first);
        await("linked again, and nothing else has changed", () -> row(panel).equals("[~ Arvenix Systems]") && shown(panel).followsFocus());
        pick(OTHER);
        await("now it goes along", () -> is(panel, view -> view.share().sameAs(share(OTHER))));
        found(panel);
        click(panel, "#tab-link-" + first);
        await("held", () -> row(panel).startsWith("[x "));
        pick(SHARE);
        Thread.sleep(500);
        assertTrue(is(panel, view -> view.share().sameAs(share(OTHER))), "it stays whatever is chosen elsewhere");
        assertEquals(1, shown(panel).tabs().size(), "no tab opens by itself");
    }

    @Test void everyTabHasCriteriaOfItsOwn() throws Exception {
        String panel = open(PanelKind.CERTIFICATES, desk.instrument(SHARE));
        found(panel);
        turnTo(ViewBox.View.LIST);
        await("the form", () -> onFx(() -> filled(panel)));
        CriteriaView first = onFx(() -> criteria(panel));
        String kind = onFx(() -> type(panel).getValue().label());
        click(panel, "#tab-new");
        await("the next tab begins with a form of its own", () -> onFx(() -> filled(panel) && criteria(panel) != first));
        assertEquals(kind, onFx(() -> type(panel).getValue().label()), "and with what the user looked for");
        onFx(() -> {
            type(panel).setValue(type(panel).getItems().stream().filter(type -> type.label().contains("Bonus")).findFirst().orElseThrow());
            return null;
        });
        await("something else in the second", () -> onFx(() -> filled(panel) && type(panel).getValue().label().contains("Bonus")));
        click(panel, "#tab-" + shown(panel).tabs().getFirst().id());
        await("the first form as it was", () -> onFx(() -> criteria(panel) == first));
        assertEquals(kind, onFx(() -> type(panel).getValue().label()));

        // The one behind may show the search while this one shows the form.
        turnTo(ViewBox.View.SUGGESTIONS);
        await("the search", () -> onFx(() -> view(panel) != null && view(panel).getScene() != null));
        click(panel, "#tab-" + shown(panel).tabs().getLast().id());
        await("still the form there", () -> onFx(() -> criteria(panel) != null));
        turnTo(ViewBox.View.SUGGESTIONS);
        await("the search again", () -> onFx(() -> view(panel) != null));
    }

    @Test void aSearchOpenedElsewhereGetsATabOfItsOwn() throws Exception {
        String panel = open(PanelKind.WARRANTS, desk.instrument(SHARE));
        found(panel);
        type(panel, "finder-target", "+15 %");
        found(panel);
        List<String> windows = panels();
        Request request = Request.usual(desk.instrument(SHARE), View.FALLS).of(ProductFamily.WARRANT).within(new Limits(LocalDate.parse("2026-09-18"), null, null));
        for (int i = 0; i < 2; i++) {
            onFx(() -> {
                desk.services().find(FinderDesk.class).orElseThrow().open(request);
                return null;
            });
            await("a second tab in the same window", () -> row(panel).equals("x Arvenix Systems [x Arvenix Systems]"));
            found(panel);
            assertEquals(View.FALLS, in(panel, ProductFinderView::opinion).view());
            assertEquals("nach 18.09.26", in(panel, view -> ((ButtonBase) view.lookup("#finder-errand")).getText()));
        }
        assertEquals(windows, panels(), "no further window");

        click(panel, "#tab-" + shown(panel).tabs().getFirst().id());
        await("the first one", () -> row(panel).startsWith("[x "));
        assertTrue(text(panel, "finder-target").endsWith("(+15 %)"), "is as the user has left it: " + text(panel, "finder-target"));
        assertFalse(is(panel, view -> view.lookup("#finder-errand").isVisible()));

        // Asked for again while another tab is in front: the tab that was opened for it comes back.
        onFx(() -> {
            desk.services().find(FinderDesk.class).orElseThrow().open(request);
            return null;
        });
        await("the same tab again", () -> row(panel).equals("x Arvenix Systems [x Arvenix Systems]"));
        found(panel);
        assertEquals("nach 18.09.26", in(panel, view -> ((ButtonBase) view.lookup("#finder-errand")).getText()));

        click(panel, "#tab-close-" + shown(panel).tab());
        await("closed; its neighbour with its own search", () -> row(panel).equals("[x Arvenix Systems]"));
        assertTrue(text(panel, "finder-target").endsWith("(+15 %)"));
        assertNull(onFx(() -> visible(panel, "#tab-close-" + shown(panel).tab())), "the last one cannot be closed");
    }

    /** "Such mir einen Put auf …": the advisor names some, and opens the window with the same question. */
    @Test void theAdvisorSearchesAndShowsIt() throws Exception {
        Map<String, Object> asked = Map.of("security", desk.instrument(OTHER).wkn(), "kind", "Put", "target", "-12 %", "until", "3 Monate", "show", true);
        String told = desk.call("product_find", asked);
        assertTrue(told.contains("(−12 %)") && told.contains("\n1. Put "), told);
        await("the window", () -> onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WARRANTS).isPresent()));
        String panel = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.WARRANTS).orElseThrow().panelId());
        opened.add(panel);
        List<ProductRow> lines = found(panel);
        assertEquals(View.FALLS, in(panel, ProductFinderView::opinion).view());
        assertTrue(text(panel, "finder-target").endsWith("(−12 %)"), text(panel, "finder-target"));
        String first = lines.getFirst().product().product().wkn(), second = lines.stream().filter(ProductRow::buyable).skip(1).findFirst().orElseThrow().product().product().wkn();
        assertTrue(told.contains("\n1. ") && told.contains("WKN " + first), "the same as in the window: " + told);

        String compared = desk.call("product_compare", Map.of("securities", first + ", " + second, "target", "-12 %", "until", "3 Monate", "show", true));
        assertTrue(compared.contains("WKN " + first) && compared.contains("WKN " + second), compared);
        await("side by side", () -> onFx(() -> desk.workspace().state().panelOfKind(PanelKind.PRODUCT_COMPARISON).isPresent()));
        opened.add(onFx(() -> desk.workspace().state().panelOfKind(PanelKind.PRODUCT_COMPARISON).orElseThrow().panelId()));
        assertEquals(List.of(first, second).stream().sorted().toList(), onFx(() -> desk.services().find(FinderDesk.class).orElseThrow().held(desk.instrument(OTHER)).stream()
                .map(held -> held.product().product().wkn()).sorted().toList()));
        onFx(() -> {
            FinderDesk shared = desk.services().find(FinderDesk.class).orElseThrow();
            List.of(first, second).forEach(wkn -> shared.held(desk.instrument(OTHER)).stream().filter(held -> held.product().product().wkn().equals(wkn)).map(FinderDesk.Held::key).toList()
                    .forEach(key -> shared.letGo(desk.instrument(OTHER), key)));
            return null;
        });
    }

    // ── What is on screen ──────────────────────────────────────

    /** The tabs from left to right, the one in front in brackets; "~" goes by the other windows, "x" keeps its own share. */
    private static String row(String panel) throws Exception {
        return onFx(() -> {
            TabRow row = tabs(panel);
            return row.tabs().stream().map(tab -> {
                PanelTab known = desk.workspace().state().panel(panel).orElseThrow().tab(tab.id()).orElseThrow();
                String text = (known.linked() ? "~ " : "x ") + tab.name();
                return tab.id().equals(row.front()) ? "[" + text + "]" : text;
            }).collect(Collectors.joining(" "));
        });
    }

    private static TabRow tabs(String panel) {
        return (TabRow) desk.stage().getScene().getRoot().lookup("#finder-tabs-" + panel);
    }

    private static CriteriaView criteria(String panel) {
        return (CriteriaView) tabs(panel).getParent().getParent().lookup(".criteria");
    }

    /** Whether the tab in front shows the form with the hits below it. */
    private static boolean filled(String panel) {
        CriteriaView criteria = criteria(panel);
        return criteria != null && !criteria.isBusy() && criteria.shown() != null;
    }

    private static TypeBox type(String panel) {
        return (TypeBox) criteria(panel).lookup("#criteria-type");
    }

    private static PanelState shown(String panel) {
        return desk.workspace().state().panel(panel).orElseThrow();
    }

    private static Instrument share(String id) {
        try {
            return desk.instrument(id);
        } catch (Exception unknown) {
            throw new AssertionError(unknown);
        }
    }

    private static List<String> panels() {
        return desk.workspace().state().panels().stream().map(PanelState::panelId).toList();
    }

    private static void pick(String id) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, desk.instrument(id)));
    }

    private static Node visible(String panel, String selector) {
        Node node = tabs(panel).lookup(selector);
        return node == null || !node.isVisible() ? null : node;
    }

    /** A tab, its chain, its cross or the plus. */
    private static void click(String panel, String selector) throws Exception {
        onFx(() -> {
            Node node = tabs(panel).lookup(selector);
            assertNotNull(node, selector);
            (node instanceof ButtonBase button ? button : (ButtonBase) node.lookup(".pill")).fire();
            return null;
        });
    }

    private static void turnTo(ViewBox.View view) throws Exception {
        onFx(() -> {
            ((ViewBox) desk.stage().getScene().getRoot().lookup("#finder-shows")).setValue(view);
            return null;
        });
    }
}
