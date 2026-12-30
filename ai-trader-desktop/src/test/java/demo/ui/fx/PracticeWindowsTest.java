package demo.ui.fx;

import com.aresstack.aitrader.application.OrderFilter;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.account.OrderText;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.research.product.ProductView;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The depot, the order ticket and the order list on a small screen, over an account with some weeks behind it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PracticeWindowsTest {
    @TempDir Path home;

    @Test void theDepotLeadsTheWindowsBesideItAndEverythingFitsASmallScreen() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            onFx(() -> {
                desk.stage().setWidth(1366);
                desk.stage().setHeight(768);
                practice.choose(practice.broker().ownAccounts().getFirst());
                return null;
            });
            desk.application().workspaces().execute(new WorkspaceCommand.ActivatePerspective("portfolio"));
            await("the depot shows its positions", () -> onFx(() -> control("portfolio-positions", TableView.class).isPresent()
                    && depot().getItems().size() == 4 && row("Demo Chemie AG") != null));

            // A click on a position marks it, the double click shows it in the windows beside the depot.
            String before = shown(desk);
            click("Demo Chemie AG", 1);
            Thread.sleep(300);
            assertEquals(before, shown(desk), "one click only marks");
            click("Demo Chemie AG", 2);
            await("the windows beside follow", () -> "DEMO-C".equals(shown(desk)));
            // While the prices run it stays marked, and nothing is taken away from the user again and again.
            Instrument software = desk.instrument("DEMO-J");
            desk.application().workspaces().execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, software));
            await("the user looks at something else", () -> "DEMO-J".equals(shown(desk)));
            Listing listing = onFx(() -> row("Demo Software SE").getItem().listing());
            desk.quote(listing, "140.00", "140.10");
            await("the new price is in the depot", () -> onFx(() -> row("Demo Software SE").getItem().marketValue().intValue() == 1400));
            assertEquals("Demo Chemie AG", onFx(() -> ((PositionValuation) depot().getSelectionModel().getSelectedItem()).displayName()));
            assertEquals("DEMO-J", shown(desk));
            click("Demo Chemie AG", 2);
            await("the same position counts again", () -> "DEMO-C".equals(shown(desk)));
            // A warrant says below the positions how it stands; a share leaves no gap.
            assertFalse(onFx(() -> depot().getScene().getRoot().lookup(".product-view").isVisible()));
            click("Demo Discount-Call 1", 1);
            await("the warrant explains itself", () -> onFx(() -> depot().getScene().getRoot().lookup(".product-view") instanceof ProductView view
                    && view.isVisible() && view.getHeight() > 60));
            // It speaks of the pieces in the practice account, not of those in the bank's depot.
            BigDecimal value = onFx(() -> row("Demo Discount-Call 1").getItem().marketValue());
            await("it is worth there what the table says", () -> onFx(() -> depot().getScene().getRoot().lookup(".product-view").lookupAll(".label").stream()
                    .anyMatch(label -> label instanceof Label words && words.getText().startsWith(OrderText.price(value) + " €"))));

            // Order ticket and order list in the narrow column beside it.
            desk.application().workspaces().execute(new WorkspaceCommand.ShowTool(PanelKind.ORDERS.id(), true));
            desk.application().workspaces().execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
            await("the ticket is there", () -> onFx(() -> control("order-send", ButtonBase.class).isPresent()
                    && control("order-ask", ButtonBase.class).filter(ask -> !ask.isDisabled()).isPresent()));
            Thread.sleep(600);
            desk.shot("practice-windows-small.png");
            onFx(() -> {
                ScrollPane window = (ScrollPane) up(control("order-send", ButtonBase.class).orElseThrow(), ScrollPane.class);
                assertTrue(window.getWidth() < 320, "a narrow column: " + window.getWidth());
                fits(window.getContent(), window);
                return null;
            });
            onFx(() -> {
                TableView<?> orders = control("own-orders-table", TableView.class).orElseThrow();
                List<Boolean> waiting = orders.getItems().stream().map(order -> OrderFilter.OPEN.matches((BrokerOrder) order)).toList();
                assertEquals(List.of(true, true, false), waiting.subList(0, 3), "what still waits comes first");
                assertEquals("WKN", orders.getVisibleLeafColumn(0).getText());
                // Whose orders these are stands above them, in full.
                ComboBox<?> whose = control("own-orders-accounts", ComboBox.class).orElseThrow();
                assertEquals(practice.broker().ownAccounts().getFirst(), whose.getValue());
                assertTrue(whose.lookupAll(".text").stream().anyMatch(text -> text instanceof Text name && name.getText().equals("Übungskonto")));
                assertTrue(orders.getVisibleLeafColumn(0).getWidth() >= 50, "the number is whole: " + orders.getVisibleLeafColumn(0).getWidth());
                assertTrue(orders.getVisibleLeafColumns().stream().anyMatch(column -> column.getText().equals("Gültigkeit")), "nothing leaves a narrow window, it is scrolled");
                return null;
            });
        }
    }

    private static String shown(DemoDesk desk) throws Exception {
        return onFx(() -> desk.application().workspaces().active().selection(WorkspaceState.DEFAULT_GROUP).map(selection -> selection.instrument().id()).orElse(""));
    }

    @SuppressWarnings("unchecked")
    private static TableView<PositionValuation> depot() {
        return (TableView<PositionValuation>) control("portfolio-positions", TableView.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static TableRow<PositionValuation> row(String name) {
        return depot().lookupAll(".table-row-cell").stream().map(node -> (TableRow<PositionValuation>) node)
                .filter(row -> !row.isEmpty() && row.getItem().displayName().equals(name)).findFirst().orElse(null);
    }

    /** What clicks with the left button do: they choose the row, then the row hears of each of them. */
    private static void click(String name, int times) throws Exception {
        await(name + " is in the depot", () -> onFx(() -> row(name) != null));
        onFx(() -> {
            TableRow<PositionValuation> row = row(name);
            depot().getSelectionModel().select(row.getIndex());
            Bounds at = row.localToScene(row.getBoundsInLocal());
            for (int count = 1; count <= times; count++) {
                Event.fireEvent(row, new MouseEvent(MouseEvent.MOUSE_CLICKED, at.getMinX() + 5, at.getMinY() + 5, 0, 0, MouseButton.PRIMARY, count,
                        false, false, false, false, true, false, false, true, false, true, null));
            }
            return null;
        });
    }

    private static Node up(Node node, Class<?> kind) {
        Node step = node;
        while (step != null && !kind.isInstance(step)) step = step.getParent();
        return step;
    }

    /** Nothing sticks out at the side, and no word of a button or label is cut. */
    private static void fits(Node node, ScrollPane window) {
        if (!node.isVisible()) return;
        double right = window.localToScene(window.getViewportBounds()).getMaxX();
        if (node instanceof ButtonBase || node instanceof ComboBoxBase<?> || node instanceof TextInputControl || node instanceof Label) {
            assertTrue(node.localToScene(node.getLayoutBounds()).getMaxX() <= right + 1, node + " ends at "
                    + node.localToScene(node.getLayoutBounds()).getMaxX() + ", the window at " + right);
        }
        if (node instanceof Labeled words && !words.getText().isEmpty()) {
            Node text = words.lookup(".text");
            if (text instanceof Text drawn && !words.isWrapText()) assertEquals(words.getText(), drawn.getText(), "cut");
        }
        if (node instanceof ComboBoxBase<?>) return;
        if (node instanceof javafx.scene.Parent parent) parent.getChildrenUnmodifiable().forEach(child -> fits(child, window));
    }
}
