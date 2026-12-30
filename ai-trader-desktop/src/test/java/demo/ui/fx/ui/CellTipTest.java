package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** One tooltip for all cells, made when the mouse comes; of a row, a cell in it and a button in that cell the innermost speaks. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CellTipTest {
    @BeforeAll static void startFx() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    private static void enter(Control cell) {
        Event.fireEvent(cell, new MouseEvent(cell, cell, MouseEvent.MOUSE_ENTERED, 2, 2, 2, 2, MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
    }

    @Test void theCellUnderTheMouseSaysWhatItIsAboutNow() throws Exception {
        onFx(() -> {
            CellTip tips = new CellTip();
            Label first = new Label("81 %"), second = new Label("–");
            String[] reason = {"In 5 % der Fälle"};
            tips.on(first, () -> reason[0]);
            tips.on(second, () -> null);
            assertNull(first.getTooltip(), "nothing is made before the mouse comes");

            enter(first);
            assertEquals("In 5\u00a0% der Fälle", first.getTooltip().getText(), "a figure and its unit stay on one line");
            var made = first.getTooltip();
            enter(second);
            assertNull(second.getTooltip(), "nothing to say");
            reason[0] = "In 6 Fällen";
            enter(first);
            assertSame(made, first.getTooltip());
            assertEquals("In 6 Fällen", made.getText());
            reason[0] = "";
            enter(first);
            assertNull(first.getTooltip(), "the cell shows something else now that needs no words");
            return null;
        });
    }

    @Test void theInnermostOfRowCellAndButtonSpeaks() throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-test-tooltip-" + System.nanoTime());
        TableView<String> table = new TableView<>();
        CellTip tips = new CellTip();
        Set<String> kept = new HashSet<>();
        try {
            Stage stage = onFx(() -> {
                table.setRowFactory(view -> {
                    TableRow<String> row = new TableRow<>();
                    tips.on(row, () -> row.getItem() == null ? "" : "Zeile " + row.getItem());
                    return row;
                });
                TableColumn<String, String> name = column("Name", 130, item -> item), figure = column("Quote", 130, item -> "54 %"),
                        sector = column("Branche", 60, item -> "Halbleiterausrüstung"), keep = column("", 90, item -> "");
                figure.setCellFactory(view -> {
                    TableCell<String, String> cell = text();
                    tips.on(cell, () -> cell.isEmpty() ? "" : "Zelle " + cell.getTableRow().getItem());
                    return cell;
                });
                sector.setCellFactory(view -> {
                    TableCell<String, String> cell = text();
                    tips.on(cell, () -> cell.isEmpty() ? "" : "Technologie");
                    return cell;
                });
                keep.setCellFactory(view -> {
                    TableCell<String, String> cell = text();
                    Button button = new Button("○");
                    button.setOnAction(event -> kept.add(cell.getTableRow().getItem()));
                    tips.on(button, () -> cell.getTableRow().getItem() + (kept.contains(cell.getTableRow().getItem()) ? " nicht mehr behalten" : " behalten"));
                    cell.itemProperty().addListener((observable, before, item) -> cell.setGraphic(item == null ? null : button));
                    tips.on(cell, () -> cell.isEmpty() ? "" : "Zelle mit Knopf");
                    return cell;
                });
                table.getColumns().setAll(List.of(name, figure, sector, keep));
                table.getItems().setAll("Hammer", "Doji", "Stern");
                Stage window = new Stage();
                window.setScene(new Scene(table, 460, 220));
                TooltipDelay delay = new TooltipDelay(store);
                delay.set(50);
                delay.watch(window.getScene());
                window.show();
                window.requestFocus();
                return window;
            });
            Thread.sleep(300);
            says("Zeile Hammer", cell(table, 0, 0));
            says("Zelle Hammer", cell(table, 0, 1));
            says("Zeile Hammer", cell(table, 0, 0));
            says("Zeile Doji", cell(table, 1, 0));
            says("Zelle Doji", cell(table, 1, 1));
            says("Halbleiterausrüstung\nTechnologie", cell(table, 1, 2));
            Node button = onFx(() -> cell(table, 1, 3).lookup(".button"));
            says("Doji behalten", button);
            onFx(() -> {
                new Robot().mouseClick(MouseButton.PRIMARY);
                return null;
            });
            says("Doji nicht mehr behalten", button);
            says("Zeile Stern", cell(table, 2, 0));
            onFx(() -> {
                stage.close();
                return null;
            });
        } finally {
            store.removeNode();
        }
    }

    private static void says(String expected, Node node) throws Exception {
        assertEquals(List.of(expected), TooltipDelayTest.pointAt(node, expected));
    }

    private static TableCell<?, ?> cell(TableView<?> table, int row, int column) throws Exception {
        Callable<TableCell<?, ?>> find = () -> table.lookupAll(".table-row-cell").stream().map(IndexedCell.class::cast).filter(line -> line.getIndex() == row)
                .map(line -> (TableCell<?, ?>) line.getChildrenUnmodifiable().get(column)).findFirst().orElseThrow();
        return Platform.isFxApplicationThread() ? find.call() : onFx(find);
    }

    private static TableColumn<String, String> column(String title, double width, Function<String, String> value) {
        TableColumn<String, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static TableCell<String, String> text() {
        return new TableCell<>() {
            @Override protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(empty ? null : text);
            }
        };
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
