package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvTable;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.stage.Window;

import java.util.List;
import java.util.function.Supplier;

/**
 * Menu entries for the options and context menus of tables, so every view offers export and
 * print the same way. Actions read the table when the user picks them, never earlier.
 */
public final class ExportActions {
    private ExportActions() {
    }

    /** "Als CSV exportieren …" and "Drucken …" for a table; {@code name} titles file and printout. */
    public static List<MenuItem> table(TableView<?> table, Supplier<String> name) {
        return List.of(csv(table, name), print(table, name));
    }

    public static MenuItem csv(TableView<?> table, Supplier<String> name) {
        return item("Als CSV exportieren …", () -> CsvExportDialog.export(window(table), name.get(),
                TableData.selectedCount(table) > 1 ? TableData.selectedCount(table) : 0,
                selectionOnly -> TableData.of(table, selectionOnly)));
    }

    public static MenuItem print(TableView<?> table, Supplier<String> name) {
        return item("Drucken …", () -> {
            String title = name.get();
            CsvTable data = TableData.of(table, false);
            PrintPreview.show(window(table), title, area -> PrintPages.table(title, data, area));
        });
    }

    public static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    public static Window window(Node node) {
        return node == null || node.getScene() == null ? null : node.getScene().getWindow();
    }
}
