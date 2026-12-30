package demo.ui.fx.ui;

import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.WeakListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.skin.VirtualFlow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The same access to a {@link TableView} and a {@link TreeTableView}, which JavaFX offers twice instead of once. */
abstract class TableGrid {
    /** Gets the width there is and hands out the widths of the columns; {@code column} is null unless the user drags a divider. */
    interface Fitting {
        boolean fit(TableColumnBase<?, ?> column, double delta, double room, BiConsumer<TableColumnBase<?, ?>, Double> width);
    }

    static TableGrid of(Control table) {
        return table instanceof TreeTableView<?> tree ? new Tree<>(tree) : new Flat<>((TableView<?>) table);
    }

    abstract Control control();

    /** The columns as they were put in, groups of columns as one. */
    abstract List<TableColumnBase<?, ?>> columns();

    /** The columns on screen that hold values, from left to right. */
    abstract List<TableColumnBase<?, ?>> shown();

    abstract void order(List<TableColumnBase<?, ?>> order);

    abstract void onColumns(Runnable changed);

    abstract int rows();

    /** @param changed gets true when nothing of the former content is left, so widths may start again */
    abstract void onContent(Consumer<Boolean> changed);

    abstract void fitting(Fitting fitting);

    /** Hand out the widths once more, e.g. because the entries have become wider. */
    abstract void refit();

    /** Prepares every cell the column gets from now on. */
    abstract void eachCell(TableColumnBase<?, ?> column, Consumer<IndexedCell<?>> prepare);

    /** Shows one cell of the column the entries of these rows, one after the other, without drawing them. */
    abstract void probe(TableColumnBase<?, ?> column, int[] rows, Consumer<IndexedCell<?>> visitor);

    abstract List<ColumnMemory.Sort> sorting(java.util.function.Function<TableColumnBase<?, ?>, String> name);

    abstract void sort(List<ColumnMemory.Sort> sorting, java.util.function.Function<String, TableColumnBase<?, ?>> column);

    abstract boolean sorted(TableColumnBase<?, ?> column);

    /** How far the texts of the column with the tree's arrows are moved to the right. */
    double indent(TableColumnBase<?, ?> column, int row) {
        return 0;
    }

    /** All columns that hold values, whether on screen or not, from left to right. */
    final List<TableColumnBase<?, ?>> leaves() {
        List<TableColumnBase<?, ?>> leaves = new ArrayList<>();
        columns().forEach(column -> collect(column, leaves));
        return leaves;
    }

    private static void collect(TableColumnBase<?, ?> column, List<TableColumnBase<?, ?>> leaves) {
        if (column.getColumns().isEmpty()) leaves.add(column);
        else for (Object child : column.getColumns()) collect((TableColumnBase<?, ?>) child, leaves);
    }

    /** The cells on screen, row by row. */
    final void visible(BiConsumer<TableColumnBase<?, ?>, IndexedCell<?>> visitor) {
        VirtualFlow<?> flow = flow();
        if (flow == null) return;
        IndexedCell<?> first = flow.getFirstVisibleCell(), last = flow.getLastVisibleCell();
        if (first == null || last == null) return;
        for (int row = first.getIndex(); row <= last.getIndex() && row >= 0; row++) {
            IndexedCell<?> shown = flow.getVisibleCell(row);
            if (shown == null || shown.isEmpty()) continue;
            for (Node child : shown.getChildrenUnmodifiable()) {
                if (child instanceof TableCell<?, ?> cell && cell.isVisible()) visitor.accept(cell.getTableColumn(), cell);
                else if (child instanceof TreeTableCell<?, ?> cell && cell.isVisible()) visitor.accept(cell.getTableColumn(), cell);
            }
        }
    }

    private VirtualFlow<?> flow() {
        for (Node child : control().getChildrenUnmodifiable()) if (child instanceof VirtualFlow<?> flow) return flow;
        return null;
    }

    private static final class Flat<S> extends TableGrid {
        private final TableView<S> table;
        private final Map<TableColumn<S, ?>, TableCell<S, ?>> probes = new WeakHashMap<>();
        private ListChangeListener<S> content;

        Flat(TableView<S> table) {
            this.table = table;
        }

        @Override Control control() {
            return table;
        }

        @Override List<TableColumnBase<?, ?>> columns() {
            return new ArrayList<>(table.getColumns());
        }

        @Override List<TableColumnBase<?, ?>> shown() {
            return new ArrayList<>(table.getVisibleLeafColumns());
        }

        @SuppressWarnings("unchecked")
        @Override void order(List<TableColumnBase<?, ?>> order) {
            List<TableColumn<S, ?>> next = new ArrayList<>();
            order.forEach(column -> next.add((TableColumn<S, ?>) column));
            if (!next.equals(table.getColumns())) table.getColumns().setAll(next);
        }

        @Override void onColumns(Runnable changed) {
            table.getColumns().addListener((InvalidationListener) observable -> changed.run());
        }

        @Override int rows() {
            return table.getItems() == null ? 0 : table.getItems().size();
        }

        @Override void onContent(Consumer<Boolean> changed) {
            content = change -> changed.accept(change.getList().isEmpty());
            WeakListChangeListener<S> weak = new WeakListChangeListener<>(content);
            ChangeListener<ObservableList<S>> items = (observable, before, now) -> {
                if (before != null) before.removeListener(weak);
                if (now != null) now.addListener(weak);
                changed.accept(true);
            };
            table.itemsProperty().addListener(items);
            if (table.getItems() != null) table.getItems().addListener(weak);
        }

        @Override void fitting(Fitting fitting) {
            table.setColumnResizePolicy(new javafx.util.Callback<TableView.ResizeFeatures, Boolean>() {
                @Override public Boolean call(TableView.ResizeFeatures features) {
                    return fitting.fit(features.getColumn(), features.getDelta() == null ? 0 : features.getDelta(), features.getContentWidth(),
                            (column, width) -> features.setColumnWidth(column, width));
                }

                /** The style sheets know this name: no line to the right of the last column. */
                @Override public String toString() {
                    return "constrained-resize";
                }
            });
        }

        @Override void refit() {
            table.getColumnResizePolicy().call(new TableView.ResizeFeatures<>(table, null, 0.0));
        }

        @SuppressWarnings("unchecked")
        @Override void eachCell(TableColumnBase<?, ?> column, Consumer<IndexedCell<?>> prepare) {
            prepare((TableColumn<S, ?>) column, prepare);
        }

        private static <S, T> void prepare(TableColumn<S, T> column, Consumer<IndexedCell<?>> prepare) {
            var factory = column.getCellFactory();
            column.setCellFactory(asked -> {
                TableCell<S, T> cell = factory.call(asked);
                prepare.accept(cell);
                return cell;
            });
        }

        @SuppressWarnings("unchecked")
        @Override void probe(TableColumnBase<?, ?> column, int[] rows, Consumer<IndexedCell<?>> visitor) {
            probe((TableColumn<S, ?>) column, rows, visitor);
        }

        private <T> void probe(TableColumn<S, T> column, int[] rows, Consumer<IndexedCell<?>> visitor) {
            TableRow<S> row = new TableRow<>();
            row.updateTableView(table);
            TableCell<S, ?> cell = probes.computeIfAbsent(column, unused -> {
                TableCell<S, T> created = column.getCellFactory().call(column);
                created.updateTableView(table);
                created.updateTableColumn(column);
                return created;
            });
            cell.updateTableRow(row);
            for (int index : rows) {
                row.updateIndex(index);
                cell.updateIndex(index);
                visitor.accept(cell);
            }
            cell.updateIndex(-1);
            row.updateIndex(-1);
        }

        @Override List<ColumnMemory.Sort> sorting(java.util.function.Function<TableColumnBase<?, ?>, String> name) {
            List<ColumnMemory.Sort> sorting = new ArrayList<>();
            table.getSortOrder().forEach(column -> sorting.add(new ColumnMemory.Sort(name.apply(column),
                    column.getSortType() == TableColumn.SortType.DESCENDING)));
            return sorting;
        }

        @SuppressWarnings("unchecked")
        @Override void sort(List<ColumnMemory.Sort> sorting, java.util.function.Function<String, TableColumnBase<?, ?>> named) {
            List<TableColumn<S, ?>> order = new ArrayList<>();
            for (ColumnMemory.Sort by : sorting) {
                TableColumn<S, ?> column = (TableColumn<S, ?>) named.apply(by.column());
                if (column == null || !column.isSortable()) continue;
                column.setSortType(by.descending() ? TableColumn.SortType.DESCENDING : TableColumn.SortType.ASCENDING);
                order.add(column);
            }
            if (!order.isEmpty()) table.getSortOrder().setAll(order);
        }

        @SuppressWarnings("SuspiciousMethodCalls")
        @Override boolean sorted(TableColumnBase<?, ?> column) {
            return table.getSortOrder().contains(column);
        }
    }

    private static final class Tree<S> extends TableGrid {
        /** What JavaFX reserves for the arrow of an item that can be opened, and for each level below it. */
        private static final double ARROW = 18, LEVEL = 10;
        private final TreeTableView<S> table;
        private final Map<TreeTableColumn<S, ?>, TreeTableCell<S, ?>> probes = new WeakHashMap<>();

        Tree(TreeTableView<S> table) {
            this.table = table;
        }

        @Override Control control() {
            return table;
        }

        @Override List<TableColumnBase<?, ?>> columns() {
            return new ArrayList<>(table.getColumns());
        }

        @Override List<TableColumnBase<?, ?>> shown() {
            return new ArrayList<>(table.getVisibleLeafColumns());
        }

        @SuppressWarnings("unchecked")
        @Override void order(List<TableColumnBase<?, ?>> order) {
            List<TreeTableColumn<S, ?>> next = new ArrayList<>();
            order.forEach(column -> next.add((TreeTableColumn<S, ?>) column));
            if (!next.equals(table.getColumns())) table.getColumns().setAll(next);
        }

        @Override void onColumns(Runnable changed) {
            table.getColumns().addListener((InvalidationListener) observable -> changed.run());
        }

        @Override int rows() {
            return table.getExpandedItemCount();
        }

        @Override void onContent(Consumer<Boolean> changed) {
            table.rootProperty().addListener((observable, before, now) -> changed.accept(true));
            table.expandedItemCountProperty().addListener((observable, before, now) -> changed.accept(now.intValue() == 0));
        }

        @Override void fitting(Fitting fitting) {
            table.setColumnResizePolicy(new javafx.util.Callback<TreeTableView.ResizeFeatures, Boolean>() {
                @Override public Boolean call(TreeTableView.ResizeFeatures features) {
                    return fitting.fit(features.getColumn(), features.getDelta() == null ? 0 : features.getDelta(), features.getContentWidth(),
                            (column, width) -> features.setColumnWidth(column, width));
                }

                @Override public String toString() {
                    return "constrained-resize";
                }
            });
        }

        @Override void refit() {
            table.getColumnResizePolicy().call(new TreeTableView.ResizeFeatures<>(table, null, 0.0));
        }

        @SuppressWarnings("unchecked")
        @Override void eachCell(TableColumnBase<?, ?> column, Consumer<IndexedCell<?>> prepare) {
            prepare((TreeTableColumn<S, ?>) column, prepare);
        }

        private static <S, T> void prepare(TreeTableColumn<S, T> column, Consumer<IndexedCell<?>> prepare) {
            var factory = column.getCellFactory();
            column.setCellFactory(asked -> {
                TreeTableCell<S, T> cell = factory.call(asked);
                prepare.accept(cell);
                return cell;
            });
        }

        @SuppressWarnings("unchecked")
        @Override void probe(TableColumnBase<?, ?> column, int[] rows, Consumer<IndexedCell<?>> visitor) {
            probe((TreeTableColumn<S, ?>) column, rows, visitor);
        }

        private <T> void probe(TreeTableColumn<S, T> column, int[] rows, Consumer<IndexedCell<?>> visitor) {
            TreeTableRow<S> row = new TreeTableRow<>();
            row.updateTreeTableView(table);
            TreeTableCell<S, ?> cell = probes.computeIfAbsent(column, unused -> {
                TreeTableCell<S, T> created = column.getCellFactory().call(column);
                created.updateTreeTableView(table);
                created.updateTableColumn(column);
                return created;
            });
            cell.updateTableRow(row);
            for (int index : rows) {
                row.updateIndex(index);
                cell.updateIndex(index);
                visitor.accept(cell);
            }
            cell.updateIndex(-1);
            row.updateIndex(-1);
        }

        /** Whether there is anything to open; without it the tree keeps no room for arrows. */
        private boolean opens() {
            TreeItem<S> root = table.getRoot();
            return root != null && (table.isShowRoot() || root.getChildren().stream().anyMatch(item -> !item.isLeaf()));
        }

        @Override double indent(TableColumnBase<?, ?> column, int row) {
            TreeTableColumn<S, ?> tree = table.getTreeColumn() != null ? table.getTreeColumn()
                    : table.getVisibleLeafColumns().isEmpty() ? null : table.getVisibleLeafColumn(0);
            if (column != tree) return 0;
            TreeItem<S> item = table.getTreeItem(row);
            int level = item == null ? 0 : table.getTreeItemLevel(item) - (table.isShowRoot() ? 0 : 1);
            return (opens() ? ARROW : 0) + Math.max(0, level) * LEVEL + (item != null && item.getGraphic() != null ? 18 : 0);
        }

        @Override List<ColumnMemory.Sort> sorting(java.util.function.Function<TableColumnBase<?, ?>, String> name) {
            List<ColumnMemory.Sort> sorting = new ArrayList<>();
            table.getSortOrder().forEach(column -> sorting.add(new ColumnMemory.Sort(name.apply(column),
                    column.getSortType() == TreeTableColumn.SortType.DESCENDING)));
            return sorting;
        }

        @SuppressWarnings("unchecked")
        @Override void sort(List<ColumnMemory.Sort> sorting, java.util.function.Function<String, TableColumnBase<?, ?>> named) {
            List<TreeTableColumn<S, ?>> order = new ArrayList<>();
            for (ColumnMemory.Sort by : sorting) {
                TreeTableColumn<S, ?> column = (TreeTableColumn<S, ?>) named.apply(by.column());
                if (column == null || !column.isSortable()) continue;
                column.setSortType(by.descending() ? TreeTableColumn.SortType.DESCENDING : TreeTableColumn.SortType.ASCENDING);
                order.add(column);
            }
            if (!order.isEmpty()) table.getSortOrder().setAll(order);
        }

        @SuppressWarnings("SuspiciousMethodCalls")
        @Override boolean sorted(TableColumnBase<?, ?> column) {
            return table.getSortOrder().contains(column);
        }
    }
}
