package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaText;
import demo.ui.fx.theme.ThemeManager;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;

import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.Function;

/** A table of a few lines that is as high as they are, so it never scrolls by itself. */
class ShortTable<T> extends TableView<T> {
    private static final double HEADER = 26;

    /** @param explanation what stands behind a line, for its tooltip; empty for nothing */
    ShortTable(String id, String title, double row, Function<T, String> explanation) {
        setId(id);
        getStyleClass().add("short-table");
        setAccessibleText(title);
        fixedCellSizeProperty().bind(ThemeManager.get().row(row));
        fixedCellSizeProperty().addListener((observable, before, height) -> measure());
        setMinWidth(0);
        setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(T line, boolean empty) {
                super.updateItem(line, empty);
                String text = empty || line == null ? "" : explanation.apply(line);
                setTooltip(text.isEmpty() ? null : IdeaList.tip(text));
            }
        });
    }

    static <T> TableColumn<T, String> column(String title, double width, Function<T, String> text) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    /** A gain or a loss in percent, in the colours of the prices. */
    static <T> TableColumn<T, Double> result(String title, double width, Function<T, Double> percent) {
        return amount(title, width, percent, IdeaText::percent);
    }

    /** A gain or a loss, in the colours of the prices. */
    static <T> TableColumn<T, Double> amount(String title, double width, Function<T, Double> amount, DoubleFunction<String> words) {
        TableColumn<T, Double> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(amount.apply(cell.getValue())));
        column.setCellFactory(cells -> new TableCell<>() {
            @Override protected void updateItem(Double value, boolean empty) {
                super.updateItem(value, empty);
                boolean none = value == null || value.isNaN();
                setText(empty ? null : none ? "–" : words.apply(value));
                getStyleClass().removeAll("price-up", "price-down");
                if (!empty && !none && Math.abs(value) >= 0.05) getStyleClass().add(value > 0 ? "price-up" : "price-down");
            }
        });
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    /** Shows these lines and takes the height they need. */
    final void fill(List<T> lines) {
        getItems().setAll(lines);
        measure();
    }

    private void measure() {
        double height = HEADER + getFixedCellSize() * getItems().size() + 2;
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);
    }
}
