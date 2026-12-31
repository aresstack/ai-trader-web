package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.EmptyState;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The trade plan as a window with a chain, in the whole program: the plan goes by the title, and the title by a plan the user opens. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LinkedPlanTest {
    private static final String IDEA = "Erholt sich nach dem Rückgang", DRAFT = "Noch nicht zu Ende gedacht";

    @TempDir Path home;

    @Test void aPlanOpenedInItsMenuTakesTitleAndLinkedWindowsAlong() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument first = desk.instrument("DEMO-A"), second = desk.instrument("DEMO-B");
            String chart = window(desk, PanelKind.CHART);
            pick(desk, first);
            String plan = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.TRADE_PLAN));
            await("the plan is about what the others show", () -> about(first) && heading(plan).contains(first.name()));
            assertTrue(panel(desk, plan).followsFocus(), "it opens linked");
            write("plan-idea", IDEA);
            press("plan-save");
            await("it is kept", () -> onFx(() -> view().plan().isPresent()));

            pick(desk, second);
            await("the next one in a list", () -> about(second) && heading(plan).contains(second.name()));
            write("plan-idea", DRAFT);
            openPlanOf(first);
            await("the plan opened, its title and the chart", () -> about(first) && shows(desk, plan, first) && shows(desk, chart, first));
            assertEquals(IDEA, text("plan-idea"));
            assertTrue(panel(desk, plan).followsFocus());
            assertEquals(1, desk.context().trading().plans().plans().size());

            pick(desk, second);
            await("what was not saved yet is still there", () -> about(second) && DRAFT.equals(text("plan-idea")));

            // Crossed out it keeps its share, and a plan opened in it changes that one alone.
            desk.run(new WorkspaceCommand.LinkPanel(plan, null));
            pick(desk, first);
            Thread.sleep(700);
            assertTrue(about(second) && shows(desk, plan, second) && shows(desk, chart, first));
            openPlanOf(first);
            await("the plan of the first share", () -> about(first) && shows(desk, plan, first));
            pick(desk, second);
            Thread.sleep(700);
            assertTrue(about(first) && shows(desk, plan, first) && !panel(desk, plan).linked());
        }
    }

    /** One click in the list of products decides what the plan buys, the second one shows it in the other windows. */
    @Test void aWarrantInTheTitleIsTheOneThePlanBuys() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument share = desk.instrument("DEMO-A"), turbo = desk.instrument("DEMO-TL1");
            String chart = window(desk, PanelKind.CHART);
            pick(desk, share);
            String plan = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.TRADE_PLAN));
            await("the plan of the share", () -> about(share) && found());
            PlanBasis read = basis();

            pick(desk, turbo);
            await("the title names both", () -> heading(plan).contains(turbo.name()) && heading(plan).contains(share.name()));
            await("the plan buys it", () -> InstrumentRef.of(turbo).sameInstrument(bought()));
            assertSame(read, basis(), "the prices of its share are not read once more");

            PlanProductsPane.Line other = onFx(() -> products().getItems().stream()
                    .filter(line -> line.product().real() && !line.product().product().sameInstrument(InstrumentRef.of(turbo))).findFirst().orElseThrow());
            click(other, 1);
            await("the plan buys the other one", () -> other.product().product().sameInstrument(bought()));
            Thread.sleep(700);
            assertTrue(shows(desk, plan, turbo) && shows(desk, chart, turbo), "nobody else hears of it");

            click(other, 2);
            await("title and chart", () -> names(desk, plan, other) && names(desk, chart, other));
            assertTrue(other.product().product().sameInstrument(bought()));
            assertSame(read, basis());
            Thread.sleep(400);
            desk.shot("linked-plan.png");

            pick(desk, share);
            await("the share itself", () -> shows(desk, plan, share));
            Thread.sleep(700);
            assertTrue(other.product().product().sameInstrument(bought()) && read == basis(), "the plan is about it already");
        }
    }

    /** Every perspective has a trade plan of its own, and the one out of sight neither hears what is asked for nor answers it. */
    @Test void aPlanAskedForReachesTheWindowInFront() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument first = desk.instrument("DEMO-A"), second = desk.instrument("DEMO-B");
            pick(desk, first);
            String plan = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.TRADE_PLAN));
            await("the plan of the first share", () -> about(first) && found());
            write("plan-idea", IDEA);
            press("plan-save");
            await("it is kept", () -> onFx(() -> view().plan().isPresent()));
            PlanId kept = desk.context().trading().plans().plans().getFirst().id();
            TradePlanView before = onFx(LinkedPlanTest::view);

            desk.run(new WorkspaceCommand.ActivatePerspective(PerspectiveTemplates.PLANNING_ID));
            pick(desk, first);
            await("the window of this perspective", () -> onFx(() -> control("trade-plan", TradePlanView.class).filter(shown -> shown != before).isPresent()) && about(first));
            String here = window(desk, PanelKind.TRADE_PLAN), chart = window(desk, PanelKind.CHART);
            menu(desk, second, "Handelsplan");
            await("a plan for the second share, with the chart", () -> about(second) && shows(desk, here, second) && shows(desk, chart, second));
            assertTrue(onFx(() -> before.plan().filter(shown -> shown.id().equals(kept)).isPresent()), "the other one has kept its plan");

            // As from the notice of an alarm.
            onFx(() -> {
                TradingActions.opening(desk.context(), kept).run();
                return null;
            });
            await("the plan kept, here", () -> about(first) && onFx(() -> view().plan().isPresent()) && shows(desk, here, first) && shows(desk, chart, first));

            desk.run(new WorkspaceCommand.ActivatePerspective(DemoDesk.DESK));
            await("the first window again", () -> onFx(() -> control("trade-plan", TradePlanView.class).filter(shown -> shown == before).isPresent()));
            assertTrue(about(first) && shows(desk, plan, first));

            // Closed, it opens with the plan asked for, whatever the others show.
            desk.run(new WorkspaceCommand.ClosePanel(plan));
            pick(desk, second);
            onFx(() -> {
                TradingActions.opening(desk.context(), kept).run();
                return null;
            });
            await("the plan kept", () -> onFx(() -> control("trade-plan", TradePlanView.class).isPresent()) && about(first));
            String opened = window(desk, PanelKind.TRADE_PLAN);
            await("in its title as well", () -> shows(desk, opened, first) && shows(desk, window(desk, PanelKind.CHART), first));
            assertFalse(heading(opened).contains(second.name()));
        }
    }

    /** The title knows the share from the last time, and the plan comes by itself as soon as there are prices for it. */
    @Test void beforeTheLoginThePlanWaitsForTheShareInItsTitle() throws Exception {
        Instrument share = DemoMarket.UNDERLYING;
        try (DemoDesk desk = DemoDesk.signedOut(home)) {
            String plan = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.TRADE_PLAN));
            await("it says what is missing", () -> onFx(() -> control("plan-empty", EmptyState.class).map(EmptyState::text).orElse("")).equals("Kurse für den Plan gibt es, sobald du angemeldet bist."));
            assertTrue(heading(plan).contains(share.name()), () -> heading(plan));
            desk.login();
            await("the plan of the share", () -> about(share) && found() && shows(desk, plan, share));
        }
    }

    // ---- what the user does ----

    private static void pick(DemoDesk desk, Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, null));
    }

    private static void menu(DemoDesk desk, Instrument share, String entry) throws Exception {
        onFx(() -> {
            desk.services().find(InstrumentActions.class).orElseThrow()
                    .items(new InstrumentActions.Target(share, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot())).stream()
                    .filter(offered -> entry.equals(offered.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** From the menu at the top left of the window, which lists the plans of other shares by their name. */
    private static void openPlanOf(Instrument share) throws Exception {
        onFx(() -> {
            view().planEntries().stream().filter(entry -> entry.getText() != null && entry.getText().startsWith(share.name() + ", ")).findFirst().map(MenuItem.class::cast).orElseThrow().fire();
            return null;
        });
    }

    private static void write(String field, String text) throws Exception {
        onFx(() -> {
            control(field, TextField.class).orElseThrow().setText(text);
            return null;
        });
    }

    private static void click(PlanProductsPane.Line line, int times) throws Exception {
        onFx(() -> {
            TableView<PlanProductsPane.Line> table = products();
            TableRow<?> row = table.lookupAll(".table-row-cell").stream().map(node -> (TableRow<?>) node)
                    .filter(shown -> shown.getItem() instanceof PlanProductsPane.Line own && own.product().same(line.product())).findFirst().orElseThrow();
            table.getSelectionModel().clearAndSelect(row.getIndex());
            for (int count = 1; count <= times; count++) {
                row.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, count, false, false, false, false, true, false, false, true, false, true, null));
            }
            return null;
        });
    }

    // ---- what is on screen ----

    private static TradePlanView view() {
        return control("trade-plan", TradePlanView.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static TableView<PlanProductsPane.Line> products() {
        return (TableView<PlanProductsPane.Line>) control("plan-products", TableView.class).orElseThrow();
    }

    private static boolean settled(TradePlanView view) {
        return !view.lookup("#plan-busy").isVisible() && !view.lookup("#plan-empty").isVisible();
    }

    private static boolean about(Instrument share) throws Exception {
        return onFx(() -> control("trade-plan", TradePlanView.class).filter(LinkedPlanTest::settled).filter(view -> view.editor().basis().share().sameAs(share)).isPresent());
    }

    /** Whether the search for products is over and has found some. */
    private static boolean found() throws Exception {
        return onFx(() -> control("plan-search-busy", Node.class).isEmpty() && products().getItems().stream().filter(line -> line.product().real()).count() > 1);
    }

    private static PlanBasis basis() throws Exception {
        return onFx(() -> view().editor().basis());
    }

    private static InstrumentRef bought() throws Exception {
        return onFx(() -> view().editor().named().orElse(InstrumentRef.ofWkn("NONE", "nothing")));
    }

    private static String text(String field) throws Exception {
        return onFx(() -> control(field, TextField.class).map(TextField::getText).orElse(""));
    }

    private static String window(DemoDesk desk, PanelKind kind) {
        return desk.workspace().state().panelOfKind(kind).orElseThrow().panelId();
    }

    private static PanelState panel(DemoDesk desk, String window) {
        return desk.workspace().state().panel(window).orElseThrow();
    }

    private static boolean shows(DemoDesk desk, String window, Instrument instrument) {
        return desk.workspace().state().selectionOf(window).map(selection -> selection.instrument().sameAs(instrument)).orElse(false);
    }

    private static boolean names(DemoDesk desk, String window, PlanProductsPane.Line line) {
        return desk.workspace().state().selectionOf(window).map(selection -> InstrumentRef.of(selection.instrument()).sameInstrument(line.product().product())).orElse(false);
    }

    private static String heading(String window) {
        return Stagehand.get().read(window, 1, 1, "").lines().findFirst().orElse("");
    }
}
