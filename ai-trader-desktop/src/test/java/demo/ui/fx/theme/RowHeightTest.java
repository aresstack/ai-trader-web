package demo.ui.fx.theme;

import demo.ui.fx.settings.MemoryPreferences;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** One choice for the rows of all tables and lists, without a rule of its own for any of them. */
class RowHeightTest {
    static {
        MemoryPreferences.use();
    }

    @Test void theOtherHeightsAreDerivedFromTheStyleSheets() {
        String css = """
                /* .table-row-cell { -fx-cell-size: 99; } */
                .table-row-cell, .list-cell { -fx-background-color: red; -fx-cell-size: 24; -fx-padding: 0; }
                .tree-table-row-cell { -fx-cell-size: 22px }
                .alerts .two-lines .table-row-cell { -fx-cell-size: 38; }
                .search-popup .list-cell { -fx-cell-size: 36; }
                .watch-lines .list-cell { -fx-cell-size: 42; }
                .strategy-table { -fx-fixed-cell-size: 38; }
                .label { -fx-font-size: 12px; }
                """;
        assertEquals("""
                .table-row-cell { -fx-cell-size: 30; }
                .tree-table-row-cell { -fx-cell-size: 28; }
                .alerts .two-lines .table-row-cell { -fx-cell-size: 48; }
                .watch-lines .list-cell { -fx-cell-size: 52; }
                .strategy-table { -fx-fixed-cell-size: 48; }
                """, RowHeight.WIDE.rules(css));
        assertTrue(RowHeight.TIGHT.rules(css).startsWith(".table-row-cell { -fx-cell-size: 20; }\n.tree-table-row-cell { -fx-cell-size: 19; }\n"));
        assertEquals(List.of("a.css"), RowHeight.NORMAL.after(List.of("a.css")), "the usual height needs no further sheet");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    void openTablesFollowAtOnce() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        TableView<String> table = run(() -> {
            TableView<String> made = new TableView<>();
            TableColumn<String, String> column = new TableColumn<>("Wert");
            column.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue()));
            made.getColumns().add(column);
            made.getItems().setAll("Eins", "Zwei", "Drei");
            return made;
        });
        TableView<String> coded = run(() -> {
            TableView<String> made = new TableView<>();
            made.fixedCellSizeProperty().bind(ThemeManager.get().row(25));
            return made;
        });
        ListView<String> cards = run(() -> {
            ListView<String> made = new ListView<>();
            made.getItems().setAll("Eine Karte\nmit drei\nZeilen");
            return made;
        });
        Stage stage = run(() -> {
            Stage made = new Stage();
            made.setScene(new Scene(new HBox(table, cards, coded), 700, 300));
            ThemeManager.get().style(made.getScene());
            made.show();
            return made;
        });
        try {
            double card = card(cards);
            assertTrue(card > 40, "a list without a height of its own is as high as its content: " + card);
            for (RowHeight height : List.of(RowHeight.NORMAL, RowHeight.TIGHT, RowHeight.WIDE, RowHeight.NORMAL)) {
                run(() -> {
                    ThemeManager.get().selectRows(height);
                    return null;
                });
                Thread.sleep(200);
                assertEquals(height.of(24), row(table), height.label());
                assertEquals(height.of(25), run(coded::getFixedCellSize), height.label());
                assertEquals(card, card(cards), "content is never cut");
            }
        } finally {
            run(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static double row(TableView<String> table) throws Exception {
        return run(() -> table.lookupAll(".table-row-cell").stream().map(node -> (TableRow<?>) node)
                .filter(row -> !row.isEmpty()).findFirst().orElseThrow().getHeight());
    }

    private static double card(ListView<String> list) throws Exception {
        return run(() -> list.lookupAll(".list-cell").stream().map(node -> (ListCell<?>) node)
                .filter(cell -> !cell.isEmpty()).findFirst().orElseThrow().getHeight());
    }

    private static <T> T run(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
