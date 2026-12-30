package demo.ui.fx.present;

import demo.ui.fx.ui.TableColumns;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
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
import javafx.scene.control.TreeView;
import javafx.scene.control.skin.TableColumnHeader;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A table, list or tree of a window as rows of text, the texts being the ones on screen; what is scrolled out or
 * has no room reads as it would look there. Rows and columns can be framed. Lives for one look at the window; on
 * the JavaFX thread.
 */
public final class Grid {
    private static final String NO_HEADING = "Zeichen";
    /** Said behind a heading while the window is too narrow for its column. */
    static final String NO_ROOM = " (gerade kein Platz)";
    /** Before what a click does, in the tooltip of a sign that first says how things are. */
    private static final String CLICK = "\nKlick: ";
    private final Control control;
    private final String id;
    private String name = "";
    /** The rows on screen by their number, looked up once for this look at the window. */
    private Map<Integer, IndexedCell<?>> onScreen;
    /** The columns without a heading and what is pressed in them, looked up once as well. */
    private Map<TableColumnBase<?, ?>, String> actions;
    /** The same rows in a table nobody sees, and a cell of it for each column that was asked for. */
    private Control unseen;
    private final Map<TableColumnBase<?, ?>, IndexedCell<?>> stencils = new HashMap<>();

    Grid(Control control) {
        this.control = control;
        this.id = control.getId() == null ? "" : control.getId();
    }

    void name(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    /** The id the window gave the table; it stays a second name of it. */
    String id() {
        return id;
    }

    public Control control() {
        return control;
    }

    public List<String> columns() {
        List<String> names = new ArrayList<>();
        // An empty table has nobody to say what a column without a heading is for.
        boolean empty = rows() == 0;
        for (TableColumnBase<?, ?> column : leaves()) {
            if (action(column).isEmpty() && !(empty && header(column).equals(NO_HEADING))) {
                names.add(header(column) + (shows(column) ? "" : NO_ROOM));
            }
        }
        return names;
    }

    /** The columns with a heading, without a word on whether there is room for them. */
    List<String> headings() {
        return leaves().stream().map(Grid::header).filter(heading -> !heading.equals(NO_HEADING)).toList();
    }

    /** What can be pressed in every row, e.g. a sign that opens the chart: columns without a heading, by their tooltip. */
    List<String> actions() {
        List<String> names = new ArrayList<>();
        for (TableColumnBase<?, ?> column : leaves()) {
            String name = action(column);
            if (!name.isEmpty()) names.add(name);
        }
        return names;
    }

    public int rows() {
        if (control instanceof TableView<?> table) return table.getItems() == null ? 0 : table.getItems().size();
        if (control instanceof ListView<?> list) return list.getItems() == null ? 0 : list.getItems().size();
        if (control instanceof TreeTableView<?> tree) return tree.getExpandedItemCount();
        if (control instanceof TreeView<?> tree) return tree.getExpandedItemCount();
        return 0;
    }

    /** What an empty table says instead of rows, e.g. why there is nothing; empty when it has rows or is silent. */
    public String placeholder() {
        if (rows() > 0) return "";
        Node says = control instanceof TableView<?> table ? table.getPlaceholder()
                : control instanceof ListView<?> list ? list.getPlaceholder()
                : control instanceof TreeTableView<?> tree ? tree.getPlaceholder() : null;
        return says == null ? "" : PanelReader.textOf(says);
    }

    /** The number of the selected row, or -1. */
    public int selected() {
        if (control instanceof TableView<?> table) return table.getSelectionModel() == null ? -1 : table.getSelectionModel().getSelectedIndex();
        if (control instanceof ListView<?> list) return list.getSelectionModel() == null ? -1 : list.getSelectionModel().getSelectedIndex();
        if (control instanceof TreeTableView<?> tree) return tree.getSelectionModel() == null ? -1 : tree.getSelectionModel().getSelectedIndex();
        if (control instanceof TreeView<?> tree) return tree.getSelectionModel() == null ? -1 : tree.getSelectionModel().getSelectedIndex();
        return -1;
    }

    /** Selects nothing. */
    void unselect() {
        if (control instanceof TableView<?> table && table.getSelectionModel() != null) table.getSelectionModel().clearSelection();
        if (control instanceof ListView<?> list && list.getSelectionModel() != null) list.getSelectionModel().clearSelection();
        if (control instanceof TreeTableView<?> tree && tree.getSelectionModel() != null) tree.getSelectionModel().clearSelection();
        if (control instanceof TreeView<?> tree && tree.getSelectionModel() != null) tree.getSelectionModel().clearSelection();
    }

    /** The texts of one row, one per column; a list or tree has one column. */
    public List<String> row(int index) {
        if (onScreen == null) onScreen = cells();
        IndexedCell<?> shown = onScreen.get(index);
        List<String> texts = new ArrayList<>();
        if (control instanceof TableView<?>) {
            for (TableColumnBase<?, ?> column : leaves()) {
                if (!action(column).isEmpty()) continue;
                String text = shown == null ? null : cellText(shown, column);
                texts.add(text == null ? unseen(column, index) : text);
            }
        } else if (control instanceof TreeTableView<?>) {
            for (TableColumnBase<?, ?> column : leaves()) {
                if (!action(column).isEmpty()) continue;
                String text = shown == null ? null : cellText(shown, column);
                texts.add(text == null ? unseen(column, index) : text);
            }
        } else if (control instanceof ListView<?> list) {
            String text = shown == null ? unseen(list, list.getItems().get(index)) : PanelReader.textOf(shown);
            texts.add(text.isEmpty() ? plain(list.getItems().get(index)) : text);
        } else if (control instanceof TreeView<?> tree) {
            String text = shown == null ? "" : PanelReader.textOf(shown);
            TreeItem<?> item = tree.getTreeItem(index);
            texts.add(text.isEmpty() ? plain(item == null ? null : item.getValue()) : text);
        }
        return texts;
    }

    /**
     * The first row from {@code from} on that contains the words, case ignored: as they stand, or else every
     * single one of them somewhere in the row; -1 when none does.
     */
    public int find(String words, int from) {
        String needle = words.toLowerCase(Locale.ROOT).strip();
        if (needle.isEmpty()) return -1;
        String[] single = needle.split("\\s+");
        int scattered = -1;
        for (int i = Math.max(0, from); i < rows(); i++) {
            String row = String.join(" ", row(i)).toLowerCase(Locale.ROOT);
            if (row.contains(needle)) return i;
            if (scattered < 0 && single.length > 1 && java.util.Arrays.stream(single).allMatch(row::contains)) scattered = i;
        }
        return scattered;
    }

    /** Scrolls a row into view when it is not, and says where it is from then on. */
    public Presentable.Spot spot(int index) {
        if (rendered(index) == null) {
            if (control instanceof TableView<?> table) table.scrollTo(index);
            else if (control instanceof ListView<?> list) list.scrollTo(index);
            else if (control instanceof TreeTableView<?> tree) tree.scrollTo(index);
            else if (control instanceof TreeView<?> tree) tree.scrollTo(index);
        }
        Supplier<Bounds> area = () -> {
            IndexedCell<?> cell = rendered(index);
            if (cell == null || cell.getScene() == null) return null;
            // Its own area, without what a cell in it draws beyond the row.
            Bounds row = control.sceneToLocal(cell.localToScene(cell.getLayoutBounds()));
            Bounds whole = control.getLayoutBounds();
            // A row half scrolled out is framed only as far as the rows reach.
            double top = Math.max(row.getMinY(), below(whole));
            double bottom = Math.min(row.getMaxY(), whole.getMaxY());
            if (bottom - top < 4) return null;
            return new BoundingBox(whole.getMinX() + 1, top, whole.getWidth() - 2, bottom - top);
        };
        return new Presentable.Spot(control, area);
    }

    /** Where the rows begin: below the headings, if there are any. */
    private double below(Bounds whole) {
        Node headings = control.lookup(".column-header-background");
        return headings == null || !headings.isVisible() || headings.getScene() == null ? whole.getMinY()
                : control.sceneToLocal(headings.localToScene(headings.getLayoutBounds())).getMaxY();
    }

    /** Whether a column or a sign in every row is called so. */
    boolean has(String heading) {
        return named(heading).isPresent();
    }

    /** The column with this heading, also without what stands above it, or the one with this sign in every row. */
    Optional<TableColumnBase<?, ?>> named(String heading) {
        String wanted = heading.strip();
        return column(wanted).or(() -> leaves().stream().filter(column -> action(column).equalsIgnoreCase(wanted)).findFirst());
    }

    /** Where one cell of a row is, by the heading of its column or the name of what is pressed there. */
    Optional<Presentable.Spot> spot(int index, String heading) {
        TableColumnBase<?, ?> found = named(heading).orElse(null);
        if (found == null || !shows(found)) return Optional.empty();
        scrollTo(found);
        if (rendered(index) == null) spot(index);
        return Optional.of(new Presentable.Spot(control, () -> {
            IndexedCell<?> row = rendered(index);
            Node cell = row == null ? null : cell(row, found);
            return cell == null || cell.getScene() == null ? null : control.sceneToLocal(cell.localToScene(cell.getLayoutBounds()));
        }));
    }

    /** What one cell says. */
    String text(int index, String heading) {
        IndexedCell<?> row = rendered(index);
        return row == null ? "" : column(heading).map(column -> cellText(row, column)).orElse("");
    }

    /** The row's node as it is on screen, laid out if it was just scrolled into view; null when it cannot be shown. */
    Node cell(int index) {
        control.applyCss();
        control.layout();
        return rendered(index);
    }

    /** The column with this heading, case ignored; "Kurs" is the first of "Geld Kurs" and "Brief Kurs". */
    Optional<TableColumnBase<?, ?>> column(String heading) {
        String wanted = heading.strip();
        List<TableColumnBase<?, ?>> leaves = leaves();
        return leaves.stream().filter(column -> header(column).equalsIgnoreCase(wanted)).findFirst()
                .or(() -> leaves.stream().filter(column -> own(column).equalsIgnoreCase(wanted)).findFirst());
    }

    /** The column with this heading among those the user has switched off. */
    Optional<TableColumnBase<?, ?>> switchedOff(String heading) {
        TableColumns arranged = TableColumns.on(control);
        if (arranged == null) return Optional.empty();
        List<TableColumnBase<?, ?>> there = arranged.wanted();
        return arranged.all().stream().filter(column -> !there.contains(column) && header(column).equalsIgnoreCase(heading.strip())).findFirst();
    }

    /**
     * Gives a column the room the window has none for, at the cost of less important ones, or brings back one that is
     * switched off. A table that is scrolled sideways keeps the column in sight.
     *
     * @return takes it back; null when the column is on screen anyway
     */
    Runnable lend(TableColumnBase<?, ?> column) {
        TableColumns arranged = TableColumns.on(control);
        if (column == null || arranged == null || shows(column) && !arranged.isScrolled()) return null;
        arranged.prefer(column, true);
        return () -> arranged.prefer(column, false);
    }

    /** Where a column is, from its heading down to the end of the table; it is scrolled into view. */
    Presentable.Spot spot(TableColumnBase<?, ?> column) {
        scrollTo(column);
        Supplier<Bounds> area = () -> {
            for (Node node : control.lookupAll(".column-header")) {
                if (!(node instanceof TableColumnHeader header) || header.getTableColumn() != column) continue;
                Bounds head = control.sceneToLocal(header.localToScene(header.getLayoutBounds()));
                Bounds whole = control.getLayoutBounds();
                double left = Math.max(head.getMinX(), whole.getMinX() + 1);
                double right = Math.min(head.getMaxX(), whole.getMaxX() - 1);
                if (right - left < 4) return null;
                return new BoundingBox(left, head.getMinY(), right - left, whole.getMaxY() - 1 - head.getMinY());
            }
            return null;
        };
        return new Presentable.Spot(control, area);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void scrollTo(TableColumnBase<?, ?> column) {
        TableColumns arranged = TableColumns.on(control);
        // Such a table has seen to it when the column was lent its room.
        if (arranged != null && arranged.isScrolled()) return;
        if (control instanceof TableView table) table.scrollToColumn((TableColumn) column);
        else if (control instanceof TreeTableView tree) tree.scrollToColumn((TreeTableColumn) column);
    }

    /** What a column's heading explains when the mouse rests on it; empty when nothing is said there. */
    static String about(TableColumnBase<?, ?> column) {
        return column.getGraphic() == null ? "" : PanelReader.helpOf(column.getGraphic());
    }

    /** Selects a row as one click on it would. */
    public void select(int index) {
        if (control instanceof TableView<?> table) table.getSelectionModel().clearAndSelect(index);
        else if (control instanceof ListView<?> list) list.getSelectionModel().clearAndSelect(index);
        else if (control instanceof TreeTableView<?> tree) tree.getSelectionModel().clearAndSelect(index);
        else if (control instanceof TreeView<?> tree) tree.getSelectionModel().clearAndSelect(index);
        AdvisorMay.pickSelected(control);
    }

    /** As {@link AdvisorMay#picks}. */
    int picks() {
        return AdvisorMay.picks(control);
    }

    /** The menu a right-click opens on a row or on the table, as far as it stands before the click; or null. */
    ContextMenu menu() {
        for (IndexedCell<?> cell : cells().values()) {
            if (cell.getContextMenu() != null && !cell.getContextMenu().getItems().isEmpty()) return cell.getContextMenu();
        }
        ContextMenu own = control.getContextMenu();
        return own == null || own.getItems().isEmpty() ? null : own;
    }

    /** The columns the user wants to see, also those a narrow window has no room for at the moment. */
    private List<TableColumnBase<?, ?>> leaves() {
        TableColumns arranged = TableColumns.on(control);
        if (arranged != null) return arranged.wanted();
        List<TableColumnBase<?, ?>> leaves = new ArrayList<>();
        if (control instanceof TableView<?> table) table.getVisibleLeafColumns().forEach(leaves::add);
        else if (control instanceof TreeTableView<?> tree) tree.getVisibleLeafColumns().forEach(leaves::add);
        return leaves;
    }

    /** Whether a column is on screen; one without room can be read, and gets some while it is pointed at. */
    boolean shows(TableColumnBase<?, ?> column) {
        return control instanceof TableView<?> table ? table.getVisibleLeafColumns().contains(column)
                : control instanceof TreeTableView<?> tree && tree.getVisibleLeafColumns().contains(column);
    }

    /**
     * What a cell that is not on screen would show. The window's own kind of cell draws it, for a table nobody
     * sees, so "0,24 %" reads like that also in a row that is scrolled out.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private String unseen(TableColumnBase<?, ?> column, int index) {
        Object value = column instanceof TableColumn<?, ?> flat ? flat.getCellData(index) : ((TreeTableColumn<?, ?>) column).getCellData(index);
        if (value == null || value instanceof String) return plain(value);
        String drawn = "";
        try {
            if (control instanceof TableView table) {
                if (unseen == null) unseen = new TableView(table.getItems());
                TableView copy = (TableView) unseen;
                TableCell cell = (TableCell) stencils.computeIfAbsent(column, original -> {
                    TableColumn twin = new TableColumn();
                    twin.setCellValueFactory(((TableColumn) original).getCellValueFactory());
                    copy.getColumns().add(twin);
                    TableCell made = (TableCell) ((TableColumn) original).getCellFactory().call(twin);
                    made.updateTableView(copy);
                    made.updateTableColumn(twin);
                    return made;
                });
                TableRow row = new TableRow();
                row.updateTableView(copy);
                row.updateIndex(index);
                cell.updateTableRow(row);
                cell.updateIndex(index);
                drawn = PanelReader.textOf(cell);
                // Emptied at once: a cell that follows its row lets go of it.
                cell.updateIndex(-1);
                row.updateIndex(-1);
            } else if (control instanceof TreeTableView tree) {
                if (unseen == null) {
                    TreeTableView copy = new TreeTableView(tree.getRoot());
                    copy.setShowRoot(tree.isShowRoot());
                    unseen = copy;
                }
                TreeTableView copy = (TreeTableView) unseen;
                TreeTableCell cell = (TreeTableCell) stencils.computeIfAbsent(column, original -> {
                    TreeTableColumn twin = new TreeTableColumn();
                    twin.setCellValueFactory(((TreeTableColumn) original).getCellValueFactory());
                    copy.getColumns().add(twin);
                    TreeTableCell made = (TreeTableCell) ((TreeTableColumn) original).getCellFactory().call(twin);
                    made.updateTreeTableView(copy);
                    made.updateTableColumn(twin);
                    return made;
                });
                TreeTableRow row = new TreeTableRow();
                row.updateTreeTableView(copy);
                row.updateIndex(index);
                cell.updateTableRow(row);
                cell.updateIndex(index);
                drawn = PanelReader.textOf(cell);
                cell.updateIndex(-1);
                row.updateIndex(-1);
            }
        } catch (RuntimeException onlyOnScreen) {
            // A cell that needs its window around it: the value's own words do.
        }
        // Where every column gets the whole line, what one of them leaves empty is empty and not the line's own name.
        return drawn.isBlank() && value != line(index) ? plain(value) : drawn;
    }

    /** What a row of a table stands for. */
    private Object line(int index) {
        if (control instanceof TableView<?> table) return table.getItems().get(index);
        TreeItem<?> item = control instanceof TreeTableView<?> tree ? tree.getTreeItem(index) : null;
        return item == null ? null : item.getValue();
    }

    /** The same for an entry of a list. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String unseen(ListView list, Object entry) {
        if (entry == null || entry instanceof String || list.getCellFactory() == null) return plain(entry);
        try {
            ListView copy = new ListView(javafx.collections.FXCollections.observableArrayList(entry));
            ListCell cell = (ListCell) list.getCellFactory().call(copy);
            cell.updateListView(copy);
            cell.updateIndex(0);
            arrange(cell, list.getWidth());
            String drawn = PanelReader.textOf(cell);
            cell.updateIndex(-1);
            return drawn;
        } catch (RuntimeException onlyOnScreen) {
            return "";
        }
    }

    /**
     * What a row draws may depend on its width: of two forms of a headline only one is there once the row is laid out, and
     * a figure only where it fits. A cell nobody sees is laid out here, for it never gets a skin that would do so.
     */
    private static void arrange(Labeled cell, double width) {
        if (!(cell.getGraphic() instanceof Region drawn) || width <= 0) return;
        try {
            drawn.resize(width, drawn.prefHeight(width));
            drawn.layout();
        } catch (RuntimeException onlyOnScreen) {
            // It reads as it was filled.
        }
    }

    /** The row as it is on screen, or null when it is scrolled out or the window is not shown. */
    private IndexedCell<?> rendered(int index) {
        return cells().get(index);
    }

    private Map<Integer, IndexedCell<?>> cells() {
        String selector = control instanceof TableView ? ".table-row-cell" : control instanceof TreeTableView
                ? ".tree-table-row-cell" : control instanceof ListView ? ".list-cell" : ".tree-cell";
        Map<Integer, IndexedCell<?>> cells = new HashMap<>();
        for (Node node : control.lookupAll(selector)) {
            if (node instanceof IndexedCell<?> cell && !cell.isEmpty() && cell.isVisible() && closest(cell) == control) {
                cells.putIfAbsent(cell.getIndex(), cell);
            }
        }
        return cells;
    }

    /** The table a row belongs to: a list inside a table cell is not a row of the table. */
    private static Node closest(Node cell) {
        for (Node at = cell.getParent(); at != null; at = at.getParent()) {
            if (at instanceof TableView || at instanceof TreeTableView || at instanceof ListView || at instanceof TreeView) return at;
        }
        return null;
    }

    /** A cell that shows nothing but a sign says what the sign means. */
    private static String cellText(IndexedCell<?> row, TableColumnBase<?, ?> column) {
        Node cell = cell(row, column);
        if (cell == null) return null;
        String text = PanelReader.textOf(cell), tip = text.isEmpty() ? tipOfSign(cell) : "";
        return tip.isEmpty() ? text : PanelReader.nameIn(tip);
    }

    private static String tipOfSign(Node cell) {
        Node sign = cell instanceof Labeled labeled ? labeled.getGraphic() : null;
        return sign == null || !sign.isVisible() ? "" : PanelReader.helpOf(sign);
    }

    private static Node cell(IndexedCell<?> row, TableColumnBase<?, ?> column) {
        for (Node child : row.getChildrenUnmodifiable()) {
            if (child instanceof TableCell<?, ?> cell && cell.getTableColumn() == column) return cell;
            if (child instanceof TreeTableCell<?, ?> cell && cell.getTableColumn() == column) return cell;
        }
        return null;
    }

    /**
     * What the signs of a column without a heading do, by the tooltip of one of them; empty for a column of data. A
     * sign that first says how things are and then what a click does ("Wird beobachtet, Klick: ausschalten") is data.
     */
    private String action(TableColumnBase<?, ?> column) {
        if (!header(column).equals(NO_HEADING)) return "";
        if (actions == null) actions = new HashMap<>();
        return actions.computeIfAbsent(column, unnamed -> {
            for (IndexedCell<?> row : cells().values()) {
                Node cell = cell(row, column);
                String tip = cell == null ? "" : tipOfSign(cell);
                if (!tip.isEmpty()) return tip.contains(CLICK) ? "" : PanelReader.nameIn(tip);
            }
            return "";
        });
    }

    /** What stands above a column; one under a common heading is called with it, e.g. "Geld Kurs" beside "Brief Kurs". */
    private static String header(TableColumnBase<?, ?> column) {
        String own = own(column);
        TableColumnBase<?, ?> above = column.getParentColumn();
        if (above == null || own.equals(NO_HEADING)) return own;
        String common = own(above);
        return common.equals(NO_HEADING) ? own : common + " " + own;
    }

    private static String own(TableColumnBase<?, ?> column) {
        String text = column.getText();
        if ((text == null || text.isBlank()) && column.getGraphic() != null) text = PanelReader.textOf(column.getGraphic());
        return text == null || text.isBlank() ? NO_HEADING : text.replace('\n', ' ').strip();
    }

    /** What a value says of itself; nothing for one that only describes itself to a programmer, e.g. a record with all its parts. */
    private static String plain(Object value) {
        if (value == null) return "";
        if (value instanceof Node node) return PanelReader.textOf(node);
        String words = String.valueOf(value).replace('\n', ' ').strip();
        Class<?> type = value.getClass();
        return words.startsWith(type.getSimpleName() + "[") || words.startsWith(type.getName() + "@") ? "" : words;
    }
}
