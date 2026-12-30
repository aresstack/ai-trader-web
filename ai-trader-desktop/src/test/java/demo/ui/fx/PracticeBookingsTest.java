package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.ui.TableColumns;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The books of a practice account: whatever is switched on can be reached, and what happens now is in them at once. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PracticeBookingsTest {
    @TempDir Path home;

    @Test void noColumnIsLostAndANewLineComesByItself() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            AccountId account = practice.broker().ownAccounts().getFirst();
            onFx(() -> {
                practice.choose(account);
                return null;
            });
            desk.run(new WorkspaceCommand.ShowTool(PerspectiveTemplates.PORTFOLIO, true));
            press("portfolio-options");
            await("the menu of the account", () -> onFx(() -> entry("Buchungen…").isPresent()));
            onFx(() -> {
                entry("Buchungen…").orElseThrow().fire();
                return null;
            });
            int before = practice.broker().bookings(account).size();
            await("the books are open", () -> onFx(() -> control("practice-bookings", TableView.class).isPresent() && line("DEMO-C") != null));
            onFx(() -> {
                assertEquals(before, books().getItems().size());
                assertEquals(List.of("Zeit", "Vorgang", "WKN", "Stück", "Kurs", "Gebühr", "Betrag", "Ergebnis", "Bemerkung"), titles());
                // The number is short, the tooltip says whose it is; the right click offers what it offers everywhere.
                assertTrue(line("DEMO-C").getTooltip().getText().contains("Demo Chemie AG"), line("DEMO-C").getTooltip().getText());
                Event.fireEvent(line("DEMO-C"), new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, 300, 300, false, null));
                MenuItem buy = menus().flatMap(menu -> menu.getItems().stream()).filter(item -> "practice-buy".equals(item.getId())).findFirst().orElseThrow();
                buy.getParentPopup().hide();
                return null;
            });

            // Name and number in full as well: nothing leaves, the table is scrolled, and the moment of the booking stands still.
            onFx(() -> {
                TableColumns.on(books()).choose(true, column("Name"), column("ISIN"));
                return null;
            });
            await("the table is scrolled sideways", () -> onFx(() -> titles().size() == 11 && sideways().isVisible()));
            await("the last column is in sight, the first one still is", () -> onFx(() -> {
                sideways().setValue(sideways().getMax());
                double left = books().localToScene(books().getInsets().getLeft(), 0).getX();
                double right = books().localToScene(books().getWidth() - books().getInsets().getRight(), 0).getX();
                TableCell<?, ?> moment = cell("Zeit"), remark = cell("Bemerkung");
                return moment != null && remark != null && Math.abs(moment.localToScene(0, 0).getX() - left) < 2
                        && remark.localToScene(remark.getWidth(), 0).getX() < right + 2;
            }));
            onFx(() -> {
                UiPreview.write(books().getScene().getRoot(), "practice-bookings-wide.png");
                books().getSelectionModel().select(line("DEMO-C").getItem());
                return null;
            });

            // The price falls through the stop of a position: the sale stands on top, and the chosen line stays chosen.
            Listing listing = practice.broker().practiceOrders(account).stream().filter(PracticeOrder::working)
                    .map(order -> order.terms().listing()).filter(venue -> venue.instrumentId().equals("DEMO-C")).findFirst().orElseThrow();
            desk.quote(listing, "20.00", "20.02");
            await("the sale is in the books", () -> onFx(() -> books().getItems().size() == before + 1));
            onFx(() -> {
                PracticeBooking newest = books().getItems().getFirst();
                assertEquals(PracticeBooking.Kind.SELL, newest.kind());
                assertEquals("DEMO-C", newest.instrumentId());
                assertEquals(PracticeBooking.Kind.BUY, books().getSelectionModel().getSelectedItem().kind());
                return null;
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static TableView<PracticeBooking> books() {
        return (TableView<PracticeBooking>) control("practice-bookings", TableView.class).orElseThrow();
    }

    private static List<String> titles() {
        return books().getVisibleLeafColumns().stream().map(TableColumn::getText).toList();
    }

    private static TableColumn<PracticeBooking, ?> column(String title) {
        return books().getColumns().stream().filter(column -> column.getText().equals(title)).findFirst().orElseThrow();
    }

    /** The newest line about this security. */
    @SuppressWarnings("unchecked")
    private static TableRow<PracticeBooking> line(String instrument) {
        return books().lookupAll(".table-row-cell").stream().map(node -> (TableRow<PracticeBooking>) node)
                .filter(row -> !row.isEmpty() && row.getItem().instrumentId().equals(instrument)).findFirst().orElse(null);
    }

    private static TableCell<?, ?> cell(String title) {
        return line("DEMO-C").lookupAll(".table-cell").stream().map(node -> (TableCell<?, ?>) node)
                .filter(cell -> cell.getTableColumn() != null && cell.getTableColumn().getText().equals(title)).findFirst().orElse(null);
    }

    private static ScrollBar sideways() {
        for (Node node : books().lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar bar && bar.getOrientation() == Orientation.HORIZONTAL) return bar;
        }
        throw new AssertionError("no scroll bar");
    }

    private static java.util.stream.Stream<ContextMenu> menus() {
        return List.copyOf(Window.getWindows()).stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast);
    }

    private static Optional<MenuItem> entry(String text) {
        return menus().flatMap(menu -> menu.getItems().stream()).filter(item -> text.equals(item.getText())).findFirst();
    }
}
