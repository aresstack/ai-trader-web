package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvTable;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Read what a table shows, visible columns in their current order and rows in their current
 * sort and filter, into a UI-independent {@link CsvTable}. The display placeholder "–" counts
 * as a missing value.
 */
public final class TableData {
    private static final String EXPORT_VALUE = TableData.class.getName() + ".value";
    private static final String MISSING = "–";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private TableData() {
    }

    /**
     * Export a column from the row model instead of its display text, e.g. a raw price instead of
     * a German-formatted string that a spreadsheet could misread.
     */
    public static <S> void exportValue(TableColumn<S, ?> column, Function<S, Object> value) {
        column.getProperties().put(EXPORT_VALUE, value);
    }

    /** All rows, or only the selected rows when {@code selectionOnly} is set. */
    public static CsvTable of(TableView<?> table, boolean selectionOnly) {
        return read(table, selectionOnly);
    }

    /** Number of selected rows; selection exports are offered only when this is positive. */
    public static int selectedCount(TableView<?> table) {
        return table.getSelectionModel() == null ? 0 : table.getSelectionModel().getSelectedIndices().size();
    }

    private static <S> CsvTable read(TableView<S> table, boolean selectionOnly) {
        List<TableColumn<S, ?>> columns = new ArrayList<>(table.getVisibleLeafColumns());
        List<String> headers = new ArrayList<>();
        for (TableColumn<S, ?> column : columns) headers.add(header(column));
        List<Integer> indices = new ArrayList<>();
        if (selectionOnly && table.getSelectionModel() != null) {
            indices.addAll(table.getSelectionModel().getSelectedIndices());
            indices.removeIf(index -> index == null || index < 0 || index >= table.getItems().size());
            indices.sort(Integer::compare);
        } else {
            for (int i = 0; i < table.getItems().size(); i++) indices.add(i);
        }
        List<List<String>> rows = new ArrayList<>();
        for (int index : indices) {
            S item = table.getItems().get(index);
            List<String> row = new ArrayList<>(columns.size());
            for (TableColumn<S, ?> column : columns) row.add(cell(column, index, item));
            rows.add(row);
        }
        return new CsvTable(headers, rows);
    }

    private static String header(TableColumn<?, ?> column) {
        String text = column.getText();
        if (text != null && !text.isBlank()) return text;
        return column.getId() == null ? "" : column.getId();
    }

    @SuppressWarnings("unchecked")
    private static <S> String cell(TableColumn<S, ?> column, int index, S item) {
        Object custom = column.getProperties().get(EXPORT_VALUE);
        Object value = custom instanceof Function<?, ?> function
                ? ((Function<S, Object>) function).apply(item) : column.getCellData(index);
        return text(value);
    }

    /** Text of one exported value: plain numbers, German dates, "–" as missing. */
    public static String text(Object value) {
        if (value == null) return null;
        if (value instanceof java.util.Optional<?> optional) return text(optional.orElse(null));
        if (value instanceof BigDecimal decimal) return decimal.stripTrailingZeros().scale() < 0
                ? decimal.setScale(0).toPlainString() : decimal.stripTrailingZeros().toPlainString();
        if (value instanceof Instant instant) return DATE_TIME.format(instant.atZone(ZoneId.systemDefault()));
        if (value instanceof ZonedDateTime time) return DATE_TIME.format(time.withZoneSameInstant(ZoneId.systemDefault()));
        if (value instanceof LocalDateTime time) return DATE_TIME.format(time);
        if (value instanceof LocalDate date) return DATE.format(date);
        String text = value.toString().strip();
        return text.isEmpty() || MISSING.equals(text) ? null : text;
    }
}
