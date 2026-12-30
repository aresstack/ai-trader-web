package demo.ui.fx.panel;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The rows of a table that is filled anew with every price. The selected one stays selected, and while the pointer moves over the
 * rows they keep their places, so that nobody clicks on one that has just moved there. Whichever way the user sorts, what has no
 * value stands below.
 */
final class SteadyRows<T> {
    private static final Duration STEADY = Duration.ofSeconds(3);

    private final TableView<T> table;
    private final Function<T, ?> key;
    private List<T> ranked = List.of();
    private boolean updating;
    private long moved = System.nanoTime() - STEADY.toNanos();

    /** @param key what a row is about; the same in every new picture */
    SteadyRows(TableView<T> table, Function<T, ?> key) {
        this.table = table;
        this.key = key;
        table.setSortPolicy(ignored -> {
            arrange(false);
            return true;
        });
        table.addEventFilter(MouseEvent.MOUSE_MOVED, event -> moved = System.nanoTime());
    }

    /** New rows, in the order they have as long as the user has not asked for another one. */
    void show(List<T> rows) {
        ranked = List.copyOf(rows);
        arrange(System.nanoTime() - moved < STEADY.toNanos());
    }

    Optional<T> selected() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    /** Selects the row about this, or none when there is no such row. */
    void select(Object id) {
        boolean before = updating;
        updating = true;
        try {
            table.getItems().stream().filter(row -> key.apply(row).equals(id)).findFirst().ifPresentOrElse(table.getSelectionModel()::select,
                    table.getSelectionModel()::clearSelection);
        } finally {
            updating = before;
        }
    }

    private void arrange(boolean steady) {
        if (updating) return;
        updating = true;
        try {
            Optional<Object> kept = selected().map(key);
            List<T> rows = new ArrayList<>(ranked);
            if (!steady || !stay(rows)) sort(rows);
            table.getItems().setAll(rows);
            kept.ifPresent(this::select);
        } finally {
            updating = false;
        }
    }

    /** Puts the rows where they are now; false when others are to be shown. */
    private boolean stay(List<T> rows) {
        Map<Object, Integer> places = new HashMap<>();
        for (int k = 0; k < table.getItems().size(); k++) places.put(key.apply(table.getItems().get(k)), k);
        if (places.size() != rows.size() || rows.stream().anyMatch(row -> !places.containsKey(key.apply(row)))) return false;
        rows.sort(Comparator.comparing(row -> places.get(key.apply(row))));
        return true;
    }

    private void sort(List<T> rows) {
        if (table.getSortOrder().isEmpty()) return;
        TableColumn<T, ?> column = table.getSortOrder().getFirst();
        if (column.getUserData() instanceof Sorting<?> sorting) {
            // Only column() below puts one there, for a table of the same rows.
            @SuppressWarnings("unchecked") Sorting<T> own = (Sorting<T>) sorting;
            rows.sort(own.by(column.getSortType() == TableColumn.SortType.DESCENDING));
        }
    }

    @FunctionalInterface
    private interface Sorting<T> {
        Comparator<T> by(boolean descending);
    }

    /**
     * A column of such a table.
     *
     * @param value what it is sorted by; empty where a row has none
     * @param look  how a cell looks, or null; its row is null while the cell is empty
     */
    static <T, C extends Comparable<? super C>> TableColumn<T, String> column(String id, String title, Function<T, String> text, Function<T, Optional<C>> value,
                                                                             BiConsumer<TableCell<T, String>, T> look) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setId(id);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        Sorting<T> sorting = descending -> (left, right) -> {
            Optional<C> one = value.apply(left), other = value.apply(right);
            if (one.isEmpty() || other.isEmpty()) return Boolean.compare(one.isEmpty(), other.isEmpty());
            return descending ? other.get().compareTo(one.get()) : one.get().compareTo(other.get());
        };
        column.setUserData(sorting);
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                if (look != null) look.accept(this, empty || getTableRow() == null ? null : getTableRow().getItem());
            }
        });
        return column;
    }
}
