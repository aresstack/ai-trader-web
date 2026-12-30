package demo.ui.fx;

import com.aresstack.aitrader.application.exchanges.VenueOffer;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A warrant in the running program: the window says without any calculation where the purchase costs least, one click takes
 * chart and order there, a second one fills in the order. Nothing is ever sent.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class VenuesInTheProgramTest {
    @TempDir Path home;

    @Test void oneClickLeadsToWhereTheWarrantCostsLeast() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            Instrument warrant = desk.context().overview().search("Demo Discount-Call 1").getFirst();
            desk.application().workspaces().execute(new WorkspaceCommand.CreatePerspective("Einzelwert", PerspectiveTemplates.VENUES_ID)).get(60, TimeUnit.SECONDS);
            FxWorkspace workspace = onFx(() -> desk.application().workspaces().active());
            workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, warrant, null)).get(60, TimeUnit.SECONDS);
            await("the issuer is the cheapest", () -> onFx(() -> venue().equals("Demo Emittent") && amount().endsWith("€")));
            assertEquals("Am günstigsten bei", onFx(() -> control("venue-answer-lead", Label.class).orElseThrow().getText()));
            String facts = onFx(() -> control("venue-answer-facts", Label.class).orElseThrow().getText());
            assertTrue(facts.contains("Stück zu ") && facts.contains("gebührenfrei") && facts.contains("günstiger als bei Demo Stuttgart"), facts);
            assertTrue(facts.contains("Spanne "), facts);
            assertEquals(List.of("Demo Emittent", "Demo Stuttgart"), onFx(() -> table().getItems().stream().map(row -> row.listing().venue()).toList()));

            // 500 pieces instead of the usual amount.
            choose("venue-unit", "Stück");
            enter("venue-amount", "500");
            await("the answer for 500 pieces", () -> onFx(() -> control("venue-answer-facts", Label.class).orElseThrow().getText().startsWith("500 Stück")));

            // Nobody counts what the issuer sells; at the exchange somebody does.
            assertEquals("–", onFx(() -> cell("volume", 0)));
            assertTrue(onFx(() -> cell("volume", 1)).matches("[0-9.]+"), () -> cell("volume", 1));

            // An advisor who has opened no window says the same about the same order.
            String told = desk.call("venue_compare", Map.of("security", "DEMO01"));
            assertTrue(told.contains("Kauf von 500 Stück (so viel hat der Nutzer in den Kursfenstern eingestellt)."), told);
            assertTrue(told.contains("\nAm günstigsten bei Demo Emittent (Direkthandel): " + onFx(VenuesInTheProgramTest::amount) + ". 500 Stück zu "), told);
            assertTrue(told.contains("\n- Demo Stuttgart: "), told);
            // A sale is about the pieces in the depot.
            String sale = desk.call("venue_compare", Map.of("security", "DEMO01", "side", "sell"));
            assertTrue(sale.contains("Verkauf von 1.000 Stück (so viel hat der Nutzer im Depot).") && sale.contains("\nAm meisten bringt "), sale);

            // A click on a row takes the venue over, for the chart as well as for the order.
            ListingId stuttgart = onFx(() -> table().getItems().get(1).listing().id());
            onFx(() -> {
                click(1);
                return null;
            });
            await("the common selection is at Stuttgart", () -> stuttgart.equals(chosen(workspace)));
            // The name in the answer leads to the best one.
            press("venue-answer-venue");
            await("the common selection is at the issuer", () -> !stuttgart.equals(chosen(workspace)));

            // The button beside the amount fills in the order: venue, pieces and the ask as the limit.
            int bankOrders = desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size();
            int practiceOrders = practice.broker().practiceOrders(practice.account()).size();
            String limit = onFx(() -> table().getItems().getFirst().quote().ask().orElseThrow().price().stripTrailingZeros().toPlainString().replace('.', ','));
            press("venue-answer-order");
            await("the order window opens", () -> onFx(() -> control("order-quantity", TextField.class).isPresent()));
            Thread.sleep(500);
            desk.shot("venues-program-order.png");
            assertEquals("500", onFx(() -> control("order-quantity", TextField.class).orElseThrow().getText()));
            assertEquals(limit, onFx(() -> control("order-limit", TextField.class).orElseThrow().getText()));
            assertTrue(onFx(() -> workspace.state().panelOfKind(com.aresstack.aitrader.application.workspace.PanelKind.ORDER).isPresent()), PerspectiveTemplates.ORDER);
            assertEquals(bankOrders, desk.application().demoBroker().accountDataPort().orders(new AccountId("DEMO-DEPOT-1")).size(), "nothing went to the bank");
            assertEquals(practiceOrders, practice.broker().practiceOrders(practice.account()).size(), "nor to the practice account");
        }
        // The question is the same after a restart.
        try (DemoDesk again = DemoDesk.open(home)) {
            await("the amount is still there", () -> onFx(() -> control("venue-amount", TextField.class).filter(field -> field.getText().equals("500")).isPresent()));
            assertEquals("Stück", onFx(() -> control("venue-unit", MenuButton.class).orElseThrow().getText()));
        }
    }

    private static ListingId chosen(FxWorkspace workspace) {
        return workspace.selection(WorkspaceState.DEFAULT_GROUP).map(selection -> selection.listing() == null ? null : selection.listing().id()).orElse(null);
    }

    private static String venue() {
        return control("venue-answer-venue", ButtonBase.class).map(ButtonBase::getText).orElse("");
    }

    private static String amount() {
        return control("venue-answer-amount", Label.class).map(Label::getText).orElse("");
    }

    @SuppressWarnings("unchecked")
    private static TableView<VenueOffer> table() {
        return control("exchange-comparison", TableView.class).orElseThrow();
    }

    private static String cell(String column, int row) {
        return (String) table().getColumns().stream().filter(found -> column.equals(found.getId())).findFirst().orElseThrow().getCellData(row);
    }

    private static void choose(String menu, String label) throws Exception {
        onFx(() -> {
            control(menu, MenuButton.class).orElseThrow().getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    private static void enter(String field, String text) throws Exception {
        onFx(() -> {
            control(field, TextField.class).orElseThrow().setText(text);
            return null;
        });
    }

    private static void click(int row) {
        table().getSelectionModel().select(row);
        TableRow<?> clicked = table().lookupAll(".table-row-cell").stream().map(node -> (TableRow<?>) node).filter(node -> node.getIndex() == row).findFirst().orElseThrow();
        clicked.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
    }
}
