package demo.ui.fx.research.sectors;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Tooltip;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.function.Function;

/** Table columns of the market views: text, sign colour and a sort order that keeps missing values last. */
final class MarketCells {
    private MarketCells() {
    }

    /** A text column sorted by its text. */
    static <R> TableColumn<R, R> text(String title, double width, Function<R, String> text) {
        TableColumn<R, R> column = column(title, width, text, row -> null, row -> null, false);
        column.setComparator(Comparator.comparing(text, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return column;
    }

    /**
     * A number column: right aligned, coloured by the sign of {@code value}, sorted by it. Rows
     * without a value sort last in both directions and show {@code text} unchanged (e.g. "k. A.").
     */
    static <R> TableColumn<R, R> number(String title, double width, Function<R, String> text, Function<R, BigDecimal> value,
                                        Function<R, String> tooltip) {
        return number(title, width, text, value, tooltip, true);
    }

    /** As above; {@code signed} false leaves the text uncoloured, for counts and shares that are no gains or losses. */
    static <R> TableColumn<R, R> number(String title, double width, Function<R, String> text, Function<R, BigDecimal> value,
                                        Function<R, String> tooltip, boolean signed) {
        TableColumn<R, R> column = column(title, width, text, signed ? value : row -> null, tooltip, true);
        column.setComparator(Comparator.comparing(value, Comparator.nullsLast(Comparator.naturalOrder())));
        column.sortTypeProperty().addListener((observable, old, type) -> column.setComparator(
                type == TableColumn.SortType.DESCENDING
                        ? Comparator.comparing(value, Comparator.nullsFirst(Comparator.naturalOrder()))
                        : Comparator.comparing(value, Comparator.nullsLast(Comparator.naturalOrder()))));
        return column;
    }

    private static <R> TableColumn<R, R> column(String title, double width, Function<R, String> text, Function<R, BigDecimal> sign,
                                                Function<R, String> tooltip, boolean right) {
        TableColumn<R, R> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(R item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("market-up", "market-down");
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                setText(text.apply(item));
                if (right) setAlignment(Pos.CENTER_RIGHT);
                BigDecimal value = sign.apply(item);
                if (value != null && value.signum() != 0) getStyleClass().add(value.signum() > 0 ? "market-up" : "market-down");
                String hint = tooltip.apply(item);
                setTooltip(hint == null || hint.isBlank() ? null : new Tooltip(hint));
            }
        });
        return column;
    }
}
