package demo.ui.fx.ui;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.skin.TableColumnHeader;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Readable columns for every table of the application. A table only says what matters in it:
 *
 * <pre>{@code
 * TableColumns.of(table, "news")            // the name under which the user's choices are kept
 *         .always(time)                     // never leaves, never cut
 *         .fills(headline)                  // stays too and takes the room that is left
 *         .optional(source, category)       // the last one leaves first when it gets narrow
 *         .numbers(price, change)           // right-aligned
 *         .install();
 * }</pre>
 *
 * Everything else is the same everywhere: the widths follow the entries, the table always starts at its left edge and
 * fills its window without being scrolled sideways, less important columns leave where there is no room and come back,
 * a text that is cut shows itself whole in its tooltip. The user can drag widths and columns, switch columns on and off
 * with a right click on the titles (or {@link #menu()} in the window's menu) and sort; all of that is remembered.
 *
 * <p>A table that {@link #scrolls()} keeps every column the user has switched on and is scrolled sideways instead.
 *
 * <p>Columns that are not named count as optional, less important than the named ones, the rightmost least. Without any
 * word about the columns the first one stays and fills. Columns may be added later; they fit in by themselves.
 */
public final class TableColumns {
    private static final String KEY = "aitrader.table-columns";
    private static final String SPEC = "aitrader.table-column";
    private static final String CUT_TIP = "aitrader.cut-text";
    /** Right-aligned titles and entries, see {@code aitrader.css}. */
    public static final String NUMBER_STYLE = "number";
    private static final int UNNAMED = 1000, ASKED = 10000;
    /** The entries looked at for the widths: the first ones, and some of the rest. */
    private static final int FIRST_ROWS = 40, OTHER_ROWS = 24;
    /** An explanation of up to this many letters also stands behind the title in the menu. */
    private static final int SHORT = 52;
    /** Padding of cells and titles in the style sheet, the line beside a title, and the arrow of a sorted column. */
    private static final double CELL_PADDING = 12, TITLE_PADDING = 14, ARROW = 12, SLACK = 2;
    private static final Font CELL_FONT = Font.font("Segoe UI", 12);
    private static final Font TITLE_FONT = Font.font("Segoe UI", FontWeight.BOLD, 11);

    /** What is known about one column; it travels with the column. */
    private static final class Spec {
        private int rank = -1;
        private boolean number;
        private boolean fills;
        private double comfort;
        private boolean offAtFirst;
        private String explanation;
        /** Whether the column is wanted; it may still be out because there is no room. */
        private boolean wanted;
        private boolean known;
        /** Switched on by the user although it is off at first: worth more to him than what came by itself. */
        private boolean asked;
        private boolean preferred;
        private double content;
        private double chosen;
        private double held;
        /** The entries are drawn with nodes, which can only be measured on screen. */
        private boolean nodes;
        private double seen;
    }

    private final TableGrid grid;
    private final Control table;
    private final ColumnMemory.Store store;
    /** The first change is followed at once; when prices run, the widths follow now and then. */
    private static final long SOON_MILLIS = 180, LOOK_MILLIS = 400, LOOK_FIRST_MILLIS = 40;
    private final PauseTransition soon = new PauseTransition(Duration.millis(SOON_MILLIS));
    private final PauseTransition look = new PauseTransition(Duration.millis(LOOK_MILLIS));
    private long arrangedAt, lookedAt;
    private boolean drawnSince;
    private final Map<TableColumnBase<?, ?>, Boolean> watched = new java.util.WeakHashMap<>();
    private int optional;
    private boolean scrolls;
    /** The columns that tell what a row is about, the most welcome first; see {@link #names}. */
    private List<TableColumnBase<?, ?>> naming = List.of();
    /** How far such a column has to be moved to stay at the left edge while the others are scrolled sideways. */
    private final Map<TableColumnBase<?, ?>, javafx.beans.property.DoubleProperty> pinned = new java.util.IdentityHashMap<>();
    private javafx.scene.control.ScrollBar sideways;
    /** What somebody points at in a table that is scrolled sideways; it stays in sight until the user scrolls themselves. */
    private TableColumnBase<?, ?> pointed;
    private boolean installed;
    private boolean adjusting;
    private boolean measured;
    /** Whether there were ever rows to read. */
    private boolean read;
    private boolean fresh = true;
    private boolean userActs;
    private boolean settling;
    private double room;
    private double overhead = 11;
    private Runnable userChange = () -> {
    };

    private TableColumns(Control table, ColumnMemory.Store store) {
        this.table = table;
        this.store = store;
        grid = TableGrid.of(table);
    }

    /** @param name under which the user's order, widths, columns and sorting are kept; null keeps nothing */
    public static TableColumns of(TableView<?> table, String name) {
        return new TableColumns(table, name == null ? ColumnMemory.Store.NONE : ColumnMemory.get().table(name));
    }

    public static TableColumns of(TreeTableView<?> table, String name) {
        return new TableColumns(table, name == null ? ColumnMemory.Store.NONE : ColumnMemory.get().table(name));
    }

    /** For a window that keeps the user's choices in settings of its own; see {@link #reload}. */
    public static TableColumns of(TreeTableView<?> table, ColumnMemory.Store store) {
        return new TableColumns(table, store);
    }

    /** The columns of a table that was set up here, or null. */
    public static TableColumns on(Control table) {
        return table.getProperties().get(KEY) instanceof TableColumns columns ? columns : null;
    }

    /** These columns never leave and are never cut: name, price, change, time. */
    public TableColumns always(TableColumnBase<?, ?>... columns) {
        for (TableColumnBase<?, ?> column : columns) spec(column).rank = 0;
        return changed();
    }

    /** These columns leave when there is no room, the last named first. A further call goes on below the ones before. */
    public TableColumns optional(TableColumnBase<?, ?>... columns) {
        for (TableColumnBase<?, ?> column : columns) spec(column).rank = ++optional;
        return changed();
    }

    /** These columns say the same thing twice, e.g. for the bid and the ask side: they leave together, like one of {@link #optional}. */
    public TableColumns together(TableColumnBase<?, ?>... columns) {
        optional++;
        for (TableColumnBase<?, ?> column : columns) spec(column).rank = optional;
        return changed();
    }

    /** This column takes the room the others leave, e.g. a headline or a name. It stays unless it was named optional. */
    public TableColumns fills(TableColumnBase<?, ?> column) {
        return fills(column, 0);
    }

    /** @param comfort the width up to which the column is worth more than the optional ones; 0 for the usual one */
    public TableColumns fills(TableColumnBase<?, ?> column, double comfort) {
        Spec spec = spec(column);
        spec.fills = true;
        spec.comfort = comfort;
        if (spec.rank < 0) spec.rank = 0;
        return changed();
    }

    /**
     * These columns all tell what a row is about, e.g. WKN, name and ISIN; the first named is the most welcome. One of them
     * is always there: the last one cannot be switched off, and where the room does not suffice, the first wanted one stays
     * while the others may leave.
     */
    public TableColumns names(TableColumnBase<?, ?>... names) {
        naming = List.of(names);
        return changed();
    }

    /**
     * Whatever is switched on stays: where the room does not suffice, the table is scrolled sideways. For tables in which
     * the user looks things up, like the depot. Only of the {@link #names} those that say it once more leave before anything
     * has to be scrolled; the one that stays stands still at the left edge when it is the first column.
     */
    public TableColumns scrolls() {
        scrolls = true;
        return changed();
    }

    /** Figures: right-aligned like their title, and never shortened. */
    public TableColumns numbers(TableColumnBase<?, ?>... columns) {
        for (TableColumnBase<?, ?> column : columns) {
            spec(column).number = true;
            if (!column.getStyleClass().contains(NUMBER_STYLE)) column.getStyleClass().add(NUMBER_STYLE);
        }
        return changed();
    }

    /** These columns are in the menu, but not in the table until the user switches them on. */
    public TableColumns offAtFirst(TableColumnBase<?, ?>... columns) {
        for (TableColumnBase<?, ?> column : columns) spec(column).offAtFirst = true;
        return changed();
    }

    /** What the column says, in one or two sentences, as the tooltip of its title; without it the glossary is asked for the title. */
    public TableColumns explain(TableColumnBase<?, ?> column, String text) {
        spec(column).explanation = text;
        return this;
    }

    /** Told after the user has changed the order, a width, the shown columns or the sorting. */
    public TableColumns onUserChange(Runnable changed) {
        userChange = changed;
        return this;
    }

    public TableColumns install() {
        if (installed) return this;
        installed = true;
        table.getProperties().put(KEY, this);
        restore();
        grid.fitting(this::fit);
        grid.onColumns(() -> {
            if (adjusting) return;
            adopt();
            soon(true);
        });
        grid.onContent(gone -> {
            measured = false;
            if (gone) fresh = true;
            soon(room <= 0 || grid.rows() > 0 && leavesWithoutContent());
        });
        table.widthProperty().addListener((observable, before, width) -> {
            // The table's own layout follows, so the first picture already shows the right columns.
            arrange(width.doubleValue() - overhead);
        });
        table.needsLayoutProperty().addListener((observable, before, needed) -> {
            // Prices run on: whatever has become wider than its column is noticed after it was drawn.
            if (needed) return;
            if (look.getStatus() == javafx.animation.Animation.Status.RUNNING) {
                drawnSince = true;
                return;
            }
            look.setDuration(Duration.millis(past(lookedAt) > LOOK_MILLIS ? LOOK_FIRST_MILLIS : LOOK_MILLIS));
            look.playFromStart();
        });
        soon.setOnFinished(event -> arrange());
        look.setOnFinished(event -> {
            // What was drawn while this look was already due may be the last picture for a long time: look once more.
            boolean again = drawnSince;
            drawnSince = false;
            look();
            if (again && look.getStatus() != javafx.animation.Animation.Status.RUNNING) {
                look.setDuration(Duration.millis(LOOK_MILLIS));
                look.playFromStart();
            }
        });
        table.addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
        table.addEventFilter(ScrollEvent.SCROLL, event -> pointed = null);
        table.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
            if (userActs) Platform.runLater(this::released);
        });
        table.addEventFilter(MouseEvent.MOUSE_ENTERED_TARGET, this::entered);
        if (scrolls) pin();
        adopt();
        arrange();
        return this;
    }

    // ---- sideways ----

    /**
     * The width a column of JavaFX begins with. A table with such a column builds the cells of its first thirty rows when it is
     * first shown, only to find a width that is replaced here at once.
     */
    private static final double UNSET = 80;

    private static final PseudoClass PINNED = PseudoClass.getPseudoClass("pinned");
    private static final String PINNED_STYLE = "pinned";

    /** The first column is moved against the scrolling, cell by cell and with its title. */
    private void pin() {
        for (TableColumnBase<?, ?> name : naming) {
            javafx.beans.property.DoubleProperty moved = new javafx.beans.property.SimpleDoubleProperty();
            pinned.put(name, moved);
            moved.addListener((observable, before, now) -> pinning(name, now.doubleValue() > 0));
            grid.eachCell(name, cell -> {
                cell.getProperties().put(PINNED_STYLE, name);
                cell.translateXProperty().bind(moved);
                pinning(cell, moved.get() > 0);
            });
        }
        table.skinProperty().addListener((observable, before, now) -> {
            sideways = null;
            Platform.runLater(this::followScrolling);
        });
    }

    private void pinning(TableColumnBase<?, ?> name, boolean on) {
        for (Node node : table.lookupAll(".indexed-cell")) if (node.hasProperties() && node.getProperties().get(PINNED_STYLE) == name) pinning(node, on);
    }

    /** Only while the table is scrolled the cell lies above the others and hides them. */
    private static void pinning(Node node, boolean on) {
        node.setViewOrder(on ? -1 : 0);
        node.pseudoClassStateChanged(PINNED, on);
    }

    private void followScrolling() {
        if (sideways == null) {
            for (Node node : table.lookupAll(".scroll-bar")) {
                if (node instanceof javafx.scene.control.ScrollBar bar && bar.getOrientation() == javafx.geometry.Orientation.HORIZONTAL) sideways = bar;
            }
            if (sideways == null) return;
            sideways.valueProperty().addListener(observable -> followScrolling());
            sideways.visibleProperty().addListener(observable -> followScrolling());
        }
        List<TableColumnBase<?, ?>> shown = grid.shown();
        TableColumnBase<?, ?> first = shown.isEmpty() ? null : shown.getFirst();
        double scrolled = sideways.isVisible() ? Math.max(0, sideways.getValue()) : 0;
        pinned.forEach((name, moved) -> moved.set(name == first ? scrolled : 0));
        pinTitle();
    }

    /** Scrolls until the whole column somebody points at can be seen. The first one keeps its place and hides what is behind it. */
    private void bring() {
        List<TableColumnBase<?, ?>> shown = grid.shown();
        int at = shown.indexOf(pointed);
        boolean pins = !shown.isEmpty() && pinned.containsKey(shown.getFirst());
        if (at < 0 || at == 0 && pins || sideways == null) return;
        // How far it can be scrolled is only known once the rows have their new widths.
        table.applyCss();
        table.layout();
        if (!sideways.isVisible()) return;
        double left = shown.subList(0, at).stream().mapToDouble(TableColumnBase::getWidth).sum(), right = left + pointed.getWidth();
        double hidden = pins ? shown.getFirst().getWidth() : 0, now = sideways.getValue(), to = now;
        if (right > to + sideways.getWidth()) to = right - sideways.getWidth();
        if (left < to + hidden) to = left - hidden;
        to = Math.max(sideways.getMin(), Math.min(sideways.getMax(), to));
        if (Math.abs(to - now) > 0.5) sideways.setValue(to);
    }

    private void pinTitle() {
        for (Node node : table.lookupAll(".column-header")) {
            if (!(node instanceof TableColumnHeader header) || header.getTableColumn() == null) continue;
            double moved = pinned.containsKey(header.getTableColumn()) ? pinned.get(header.getTableColumn()).get() : 0;
            pinning(header, moved > 0);
            header.setTranslateX(moved);
        }
    }

    /** The widths for this room; a table that may be scrolled gives every column what it needs, also beyond the edge. */
    private double[] share(List<ColumnFit.Column> fits, double width) {
        double needed = fits.stream().mapToDouble(ColumnFit.Column::need).sum();
        return scrolls && needed > width ? fits.stream().mapToDouble(column -> Math.ceil(column.need())).toArray() : ColumnFit.widths(fits, width);
    }

    // ---- what the user and the application may do with the columns ----

    /** The columns to choose from, for the menu of the window; it is up to date whenever it opens. */
    public Menu menu() {
        Menu menu = new Menu("Spalten");
        menu.getItems().setAll(items());
        menu.setOnShowing(event -> menu.getItems().setAll(items()));
        return menu;
    }

    /** Switch columns on or off because the user has said so in the window's own menu; it is remembered like a click in {@link #menu()}. */
    public void choose(boolean on, TableColumnBase<?, ?>... columns) {
        for (TableColumnBase<?, ?> column : columns) {
            if (!on && lastName(column)) continue;
            Spec spec = spec(column);
            spec.known = true;
            spec.wanted = on;
            spec.asked = on && spec.offAtFirst;
            remember(layout -> layout.withShown(nameOf(column), on));
        }
        measured = false;
        arrange();
        userChange.run();
    }

    /** Switch a column on or off as the application's own decision, e.g. for another kind of result; nothing is remembered. One the user has switched off stays off. */
    public void show(TableColumnBase<?, ?> column, boolean show) {
        Spec spec = spec(column);
        boolean wanted = show && !store.load().hidden().contains(nameOf(column));
        if (spec.known && spec.wanted == wanted) return;
        spec.known = true;
        spec.wanted = wanted;
        arrange();
    }

    /**
     * Shows a column before the others while somebody points at it, also in a window that is too narrow for it: less
     * important ones leave for that time, or the table is scrolled to it. One the user has switched off is there for that
     * time too. Nothing is remembered.
     */
    public void prefer(TableColumnBase<?, ?> column, boolean on) {
        Spec spec = spec(column);
        if (spec.preferred == on) return;
        spec.preferred = on;
        pointed = on && scrolls ? column : null;
        arrange();
    }

    /** Whether the table is scrolled sideways rather than leaving columns out; see {@link #scrolls()}. */
    public boolean isScrolled() {
        return scrolls;
    }

    /** Whether the column is wanted, even when there is no room for it at the moment. */
    public boolean isWanted(TableColumnBase<?, ?> column) {
        return spec(column).wanted;
    }

    /** Whether the column is out only because the window is too narrow. */
    public boolean isSqueezedOut(TableColumnBase<?, ?> column) {
        return spec(column).wanted && !column.isVisible();
    }

    /** All columns the user wants to see, those without room included, from left to right. */
    public List<TableColumnBase<?, ?>> wanted() {
        return grid.leaves().stream().filter(column -> spec(column).wanted).toList();
    }

    /** Every column there is, those the user has switched off included, from left to right. */
    public List<TableColumnBase<?, ?>> all() {
        return List.copyOf(grid.leaves());
    }

    /** What stands there as soon as there is room. */
    private List<TableColumnBase<?, ?>> due() {
        return grid.leaves().stream().filter(column -> spec(column).wanted || spec(column).preferred).toList();
    }

    /** The entries were exchanged in place: look at them again. */
    public void refresh() {
        measured = false;
        soon(false);
    }

    /** The settings of the window have changed from outside: take over order, widths and columns from its store. */
    public void reload() {
        ColumnMemory.Layout layout = store.load();
        for (TableColumnBase<?, ?> column : grid.leaves()) {
            Spec spec = spec(column);
            String key = nameOf(column);
            boolean wanted = wantedBy(layout, key, !spec.offAtFirst);
            if (wanted && !spec.wanted) measured = false;
            spec.wanted = wanted;
            spec.asked = layout.shown().contains(key);
            spec.chosen = layout.widths().getOrDefault(key, 0.0);
        }
        restoreOrder(layout);
        arrange();
    }

    /** Back to the widths, the order and the columns the table came with. */
    public void reset() {
        remember(layout -> ColumnMemory.Layout.NONE.withSort(layout.sort()));
        for (TableColumnBase<?, ?> column : grid.leaves()) {
            Spec spec = spec(column);
            spec.chosen = 0;
            spec.held = 0;
            spec.wanted = !spec.offAtFirst;
            spec.asked = false;
        }
        if (first != null) {
            List<TableColumnBase<?, ?>> order = new ArrayList<>(first);
            grid.columns().stream().filter(column -> !order.contains(column)).forEach(order::add);
            order.retainAll(grid.columns());
            order(order);
        }
        measured = false;
        fresh = true;
        arrange();
        userChange.run();
    }

    // ---- remembered choices ----

    private List<TableColumnBase<?, ?>> first;

    private void restore() {
        first = grid.columns();
        ColumnMemory.Layout layout = store.load();
        restoreOrder(layout);
        if (!layout.sort().isEmpty()) {
            grid.sort(layout.sort(), column -> grid.leaves().stream().filter(leaf -> nameOf(leaf).equals(column)).findFirst().orElse(null));
        }
    }

    private void restoreOrder(ColumnMemory.Layout layout) {
        List<TableColumnBase<?, ?>> came = new ArrayList<>(first);
        grid.columns().stream().filter(column -> !came.contains(column)).forEach(came::add);
        came.retainAll(grid.columns());
        Map<String, TableColumnBase<?, ?>> named = new LinkedHashMap<>();
        for (TableColumnBase<?, ?> column : came) named.put(nameOf(column), column);
        List<TableColumnBase<?, ?>> order = new ArrayList<>();
        layout.order().forEach(column -> {
            if (named.containsKey(column)) order.add(named.remove(column));
        });
        // A column that is new since then keeps its place beside its left neighbour.
        for (TableColumnBase<?, ?> column : named.values()) {
            int at = came.indexOf(column);
            order.add(at == 0 ? 0 : Math.min(order.size(), order.indexOf(came.get(at - 1)) + 1), column);
        }
        order(order);
    }

    private static boolean wantedBy(ColumnMemory.Layout layout, String key, boolean atFirst) {
        return layout.shown().contains(key) || atFirst && !layout.hidden().contains(key);
    }

    private void order(List<TableColumnBase<?, ?>> order) {
        adjusting = true;
        try {
            grid.order(order);
        } finally {
            adjusting = false;
        }
    }

    private void remember(java.util.function.UnaryOperator<ColumnMemory.Layout> change) {
        ColumnMemory.Layout before = store.load(), next = change.apply(before);
        if (!next.equals(before)) store.save(next);
    }

    /** Take in the columns that are new to this table. */
    private void adopt() {
        ColumnMemory.Layout layout = store.load();
        for (TableColumnBase<?, ?> column : grid.leaves()) {
            Spec spec = spec(column);
            if (watched.put(column, true) == null) {
                if (column.getPrefWidth() == UNSET) column.setPrefWidth(Math.nextUp(UNSET));
                column.visibleProperty().addListener((observable, before, visible) -> visibility(column, visible));
                if (column.getContextMenu() == null) column.setContextMenu(titleMenu());
            }
            if (spec.known) continue;
            spec.known = true;
            String key = nameOf(column);
            spec.wanted = wantedBy(layout, key, column.isVisible() && !spec.offAtFirst);
            spec.asked = layout.shown().contains(key);
            spec.chosen = layout.widths().getOrDefault(key, 0.0);
        }
        for (TableColumnBase<?, ?> column : grid.columns()) {
            if (!column.getColumns().isEmpty() && column.getContextMenu() == null) column.setContextMenu(titleMenu());
        }
    }

    /** Someone else than this class has switched the column: that is a wish, not a lack of room. */
    private void visibility(TableColumnBase<?, ?> column, boolean visible) {
        if (adjusting) return;
        spec(column).wanted = visible;
        soon(true);
    }

    private static String nameOf(TableColumnBase<?, ?> column) {
        if (column.getId() != null && !column.getId().isBlank()) return column.getId();
        String title = title(column);
        if (!title.isBlank()) return column.getParentColumn() == null ? title : title(column.getParentColumn()) + "/" + title;
        return "#" + (column.getParentColumn() == null ? "" : title(column.getParentColumn()) + "/") + column.getStyleClass();
    }

    /** The title of a column as the user reads it. */
    private static String title(TableColumnBase<?, ?> column) {
        if (column.getText() != null && !column.getText().isBlank()) return column.getText();
        return column.getGraphic() instanceof Labeled label && label.getText() != null ? label.getText() : "";
    }

    // ---- widths ----

    private static long past(long nanos) {
        return (System.nanoTime() - nanos) / 1_000_000;
    }

    private void soon(boolean atOnce) {
        if (atOnce || past(arrangedAt) > SOON_MILLIS && soon.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            soon.stop();
            arrangedAt = System.nanoTime();
            Platform.runLater(this::arrange);
        } else if (soon.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            soon.playFromStart();
        }
    }

    private TableColumns changed() {
        if (installed) soon(true);
        return this;
    }

    private void arrange() {
        arrange(table.getWidth() - overhead);
    }

    /** Decides which columns have room, then hands out the widths. */
    private void arrange(double width) {
        if (!installed || adjusting || width <= 1) return;
        arrangedAt = System.nanoTime();
        measure();
        List<TableColumnBase<?, ?>> wanted = due();
        boolean[] stays = scrolls ? named(wanted, fits(wanted, 0), width) : ColumnFit.staying(fits(wanted, 0), width);
        adjusting = true;
        try {
            for (TableColumnBase<?, ?> column : grid.leaves()) {
                int at = wanted.indexOf(column);
                boolean visible = at >= 0 && stays[at];
                if (column.isVisible() != visible) column.setVisible(visible);
            }
            // A group of columns without any column left would only be an empty title.
            for (TableColumnBase<?, ?> column : grid.columns()) {
                if (column.getColumns().isEmpty()) continue;
                boolean any = column.getColumns().stream().anyMatch(child -> ((TableColumnBase<?, ?>) child).isVisible());
                if (column.isVisible() != any) column.setVisible(any);
            }
        } finally {
            adjusting = false;
        }
        grid.refit();
        if (scrolls) followScrolling();
        if (pointed != null) Platform.runLater(this::bring);
    }

    /** All of them stay but those that say once more what the row is about, the least welcome first. */
    private boolean[] named(List<TableColumnBase<?, ?>> wanted, List<ColumnFit.Column> fits, double width) {
        boolean[] stays = new boolean[wanted.size()];
        Arrays.fill(stays, true);
        double needed = fits.stream().mapToDouble(ColumnFit.Column::need).sum();
        List<TableColumnBase<?, ?>> names = naming.stream().filter(wanted::contains).toList();
        for (int k = names.size() - 1; k > 0 && needed > width + 0.5; k--) {
            if (spec(names.get(k)).preferred) continue;
            int at = wanted.indexOf(names.get(k));
            stays[at] = false;
            needed -= fits.get(at).need();
        }
        return stays;
    }

    /** Whether the user would no longer know what the rows are about without this column. */
    private boolean lastName(TableColumnBase<?, ?> column) {
        return naming.contains(column) && spec(column).wanted && naming.stream().filter(name -> spec(name).wanted).count() == 1;
    }

    private List<ColumnFit.Column> fits(List<TableColumnBase<?, ?>> columns, double newRoom) {
        boolean anyNamed = columns.stream().anyMatch(column -> spec(column).rank >= 0);
        boolean anyFills = columns.stream().anyMatch(column -> spec(column).fills);
        List<ColumnFit.Column> fits = new ArrayList<>();
        for (int k = 0; k < columns.size(); k++) {
            TableColumnBase<?, ?> column = columns.get(k);
            Spec spec = spec(column);
            if (newRoom > 0 && Math.abs(newRoom - room) > 1) spec.held = 0;
            boolean lead = k == 0 && !anyNamed;
            // What the user has asked for is worth more than what came by itself, among each other as named.
            int rank = spec.rank == 0 || spec.rank < 0 && lead ? 0 : (spec.rank > 0 ? spec.rank : UNNAMED + k) + (spec.asked ? 0 : ASKED);
            if (naming.contains(column)) rank = column == naming.stream().filter(columns::contains).findFirst().orElse(null) ? 0 : Math.max(rank, 1);
            // Somebody points at it right now.
            if (spec.preferred) rank = 0;
            double header = TextWidths.of(title(column), TITLE_FONT) + TITLE_PADDING + (grid.sorted(column) ? ARROW : 0);
            double content = Math.max(spec.content, spec.seen);
            // Columns of nodes only know their width once they were drawn; until then what the application set counts.
            if (content <= 0 && spec.nodes) content = column.getPrefWidth();
            // Before the first rows the titles stand as they will with them, instead of leaving when the names arrive.
            if (content <= 0 && !read && spec.fills) content = spec.comfort;
            double chosen = spec.chosen;
            boolean fixed = !column.isResizable() || column.getMinWidth() == column.getMaxWidth();
            if (fixed) chosen = Math.min(column.getMaxWidth(), Math.max(column.getMinWidth(), column.getPrefWidth()));
            else if (chosen <= 0 && spec.held > 0) chosen = Math.max(spec.held, spec.number || rank == 0 ? Math.min(content, spec.held * 2) : 0);
            fits.add(new ColumnFit.Column(header, content, chosen, rank, spec.number, spec.fills || lead && !anyFills, spec.comfort));
        }
        return fits;
    }

    /** JavaFX asks for the widths: the room has changed, other columns are shown, or the user drags a divider. */
    private boolean fit(TableColumnBase<?, ?> column, double delta, double newRoom, BiConsumer<TableColumnBase<?, ?>, Double> width) {
        if (newRoom <= 1) return false;
        List<TableColumnBase<?, ?>> shown = grid.shown();
        if (shown.isEmpty()) return false;
        if (table.getWidth() > newRoom) overhead = Math.min(40, table.getWidth() - newRoom);
        if (column != null) return drag(shown, column, delta, newRoom, width);
        measure();
        double[] widths = share(fits(shown, newRoom), newRoom);
        room = newRoom;
        for (int k = 0; k < widths.length; k++) width.accept(shown.get(k), widths[k]);
        settle();
        return true;
    }

    /**
     * JavaFX drops a request for a new layout that comes up while the panes around are being arranged, as it does when the
     * upright scroll bar appears and takes its width from the columns. The rows would keep their old width then, cut off
     * at the edge and with a sideways scroll bar that has nothing to scroll. A table still waiting afterwards asks again.
     */
    private void settle() {
        if (settling) return;
        settling = true;
        Platform.runLater(() -> {
            settling = false;
            javafx.scene.Parent rows = table.lookup(".virtual-flow") instanceof javafx.scene.Parent flow ? flow : table;
            if (rows.isNeedsLayout() || table.isNeedsLayout()) rows.requestLayout();
            bring();
        });
    }

    /** The divider follows the mouse; the columns to its right share what is left, those to its left stay as they are. */
    private boolean drag(List<TableColumnBase<?, ?>> shown, TableColumnBase<?, ?> column, double delta, double newRoom,
                         BiConsumer<TableColumnBase<?, ?>, Double> width) {
        int at = shown.indexOf(column);
        if (at < 0 || at == shown.size() - 1 && !scrolls || delta == 0) return false;
        double left = 0;
        for (int k = 0; k < at; k++) left += shown.get(k).getWidth();
        List<TableColumnBase<?, ?>> right = shown.subList(at + 1, shown.size());
        double most = scrolls ? Double.MAX_VALUE : newRoom - left - right.size() * ColumnFit.FLOOR;
        double next = Math.min(most, Math.max(ColumnFit.FLOOR, column.getWidth() + delta));
        // The last column may grow beyond the edge, but leaves no gap before it.
        if (right.isEmpty()) next = Math.max(next, newRoom - left);
        if (Math.abs(next - column.getWidth()) < 0.5) return false;
        for (int k = 0; k < at; k++) spec(shown.get(k)).held = shown.get(k).getWidth();
        for (TableColumnBase<?, ?> other : right) spec(other).held = 0;
        next = Math.rint(next);
        spec(column).chosen = next;
        room = newRoom;
        double[] widths = share(fits(right, 0), newRoom - left - next);
        width.accept(column, next);
        for (int k = 0; k < widths.length; k++) width.accept(right.get(k), widths[k]);
        double chosen = next;
        remember(layout -> layout.withWidth(nameOf(column), chosen));
        return true;
    }

    private boolean leavesWithoutContent() {
        return wanted().stream().allMatch(column -> spec(column).content <= 0);
    }

    /** How wide the entries are. The first rows and some others stand for all; what is wider is noticed when it is shown. */
    private void measure() {
        if (measured) return;
        measured = true;
        int rows = grid.rows();
        if (rows == 0) {
            // Nothing to read: the columns keep the widths they had, so an empty moment does not make the table jump.
            return;
        }
        read = true;
        boolean again = fresh;
        fresh = false;
        int[] sample = sample(rows);
        for (TableColumnBase<?, ?> column : grid.leaves()) {
            Spec spec = spec(column);
            if (!column.isVisible() || !spec.wanted && !spec.preferred) continue;
            double[] widest = {0};
            grid.probe(column, sample, cell -> {
                String text = cell.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY ? null : cell.getText();
                double width = text == null || text.isEmpty() ? 0 : TextWidths.of(text, CELL_FONT) + CELL_PADDING + SLACK;
                if (cell.getGraphic() != null) {
                    spec.nodes = true;
                    width += cell.getGraphic().prefWidth(-1) + (width > 0 ? cell.getGraphicTextGap() : CELL_PADDING);
                }
                if (width > 0) width += grid.indent(column, cell.getIndex());
                widest[0] = Math.max(widest[0], width);
            });
            // Small steps back would let the columns tremble with every price.
            boolean narrower = widest[0] < spec.content - 14;
            if (again || narrower || widest[0] > spec.content) spec.content = widest[0];
            if (again || narrower) spec.seen = 0;
        }
    }

    private static int[] sample(int rows) {
        if (rows <= FIRST_ROWS + OTHER_ROWS) return java.util.stream.IntStream.range(0, rows).toArray();
        int[] sample = new int[FIRST_ROWS + OTHER_ROWS];
        for (int k = 0; k < FIRST_ROWS; k++) sample[k] = k;
        for (int k = 0; k < OTHER_ROWS; k++) sample[FIRST_ROWS + k] = FIRST_ROWS + (int) ((long) (rows - FIRST_ROWS) * k / OTHER_ROWS);
        return sample;
    }

    /** Reads the cells that are on screen, with their real fonts and nodes. */
    private void look() {
        lookedAt = System.nanoTime();
        if (table.getScene() == null || adjusting) return;
        boolean[] wider = {false};
        Map<TableColumnBase<?, ?>, Double> widest = new java.util.IdentityHashMap<>();
        grid.visible((column, cell) -> widest.merge(column, needed(cell), Math::max));
        widest.forEach((column, width) -> {
            Spec spec = spec(column);
            if (width > Math.max(spec.content, spec.seen) + 0.5 || spec.nodes && spec.seen <= 0 && width > 0) {
                spec.seen = width;
                wider[0] = true;
            }
        });
        if (wider[0]) arrange();
    }

    /** The width at which the cell shows everything. */
    private double needed(IndexedCell<?> cell) {
        if (cell.isEmpty()) return 0;
        String text = cell.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY ? null : cell.getText();
        double width = 0;
        if (text != null && !text.isEmpty()) width = TextWidths.of(text, cell.getFont()) + SLACK;
        Node graphic = cell.getGraphic();
        if (graphic != null) width += graphic.prefWidth(-1) + (width > 0 ? cell.getGraphicTextGap() : 0);
        if (width <= 0) return 0;
        TableColumnBase<?, ?> column = cell instanceof TableCell<?, ?> flat ? flat.getTableColumn() : ((TreeTableCell<?, ?>) cell).getTableColumn();
        return Math.ceil(width + cell.snappedLeftInset() + cell.snappedRightInset() + grid.indent(column, cell.getIndex()));
    }

    // ---- mouse ----

    private void pressed(MouseEvent event) {
        pointed = null;
        TableColumnBase<?, ?> divider = divider(event.getTarget());
        if (divider != null && event.getClickCount() == 2) {
            // Twice on a divider: the column to its left is as wide as its entries again.
            event.consume();
            for (TableColumnBase<?, ?> column : grid.leaves()) spec(column).held = 0;
            spec(divider).chosen = 0;
            remember(layout -> layout.withWidth(nameOf(divider), 0));
            measured = false;
            arrange();
            userChange.run();
            return;
        }
        userActs = event.getButton() == MouseButton.PRIMARY && (divider != null || header(event.getTarget()) != null);
    }

    private static TableColumnBase<?, ?> divider(Object target) {
        if (!(target instanceof javafx.scene.shape.Rectangle line) || !line.hasProperties()) return null;
        for (Object value : line.getProperties().values()) if (value instanceof TableColumnBase<?, ?> column) return column;
        return null;
    }

    private static TableColumnHeader header(Object target) {
        for (Node node = target instanceof Node start ? start : null; node != null; node = node.getParent()) {
            if (node instanceof TableColumnHeader header) return header;
            if (node instanceof IndexedCell<?>) return null;
        }
        return null;
    }

    /** After a click or a drag on the titles: the order and the sorting are the user's now. */
    private void released() {
        userActs = false;
        List<String> order = grid.columns().stream().map(TableColumns::nameOf).toList();
        List<String> came = first == null ? order : first.stream().map(TableColumns::nameOf).toList();
        List<ColumnMemory.Sort> sorting = grid.sorting(TableColumns::nameOf);
        remember(layout -> layout.withOrder(order.equals(came) ? List.of() : order).withSort(sorting));
        arrange();
        userChange.run();
    }

    /** Whatever is cut can be read in its tooltip; a title explains its column. */
    private void entered(MouseEvent event) {
        for (Node node = event.getTarget() instanceof Node start ? start : null; node != null && node != table; node = node.getParent()) {
            if (node instanceof TableCell<?, ?> || node instanceof TreeTableCell<?, ?>) {
                tip((IndexedCell<?>) node);
                return;
            }
            if (node instanceof TableColumnHeader header && header.getTableColumn() != null) {
                TableColumnBase<?, ?> column = header.getTableColumn();
                String title = title(column);
                String explanation = spec(column).explanation;
                // What the glossary knows stands in its card, which names the title as well and leads to the whole entry.
                boolean known = explanation == null && Terms.of(title).isPresent();
                if (known || Terms.termOf(header).isPresent()) Terms.explain(header, known ? title : "");
                boolean cut = !known && !title.isBlank() && column.getWidth() < TextWidths.of(title, TITLE_FONT) + TITLE_PADDING + (grid.sorted(column) ? ARROW : 0);
                String text = explanation == null ? cut ? title : null : cut ? title + ": " + explanation : explanation;
                Object before = header.getProperties().get(CUT_TIP);
                if (text == null ? before == null : before instanceof Tooltip tip && tip.getText().equals(text)) return;
                if (before instanceof Tooltip tip) Tooltip.uninstall(header, tip);
                if (text == null) header.getProperties().remove(CUT_TIP);
                else {
                    Tooltip tip = new Tooltip(text);
                    tip.setWrapText(true);
                    tip.setMaxWidth(360);
                    Tooltip.install(header, tip);
                    header.getProperties().put(CUT_TIP, tip);
                }
                return;
            }
        }
    }

    /** A text that is cut stands whole in the tooltip of its cell. */
    static void tip(IndexedCell<?> cell) {
        boolean ours = cell.getTooltip() != null && cell.getTooltip().getProperties().containsKey(CUT_TIP);
        // A row that explains itself says more than the text that is cut.
        if (cell.getTooltip() != null && !ours || cell.getParent() instanceof IndexedCell<?> row && row.getTooltip() != null) return;
        String whole = cut(cell) ? cell.getText() : null;
        if (whole == null) {
            if (ours) cell.setTooltip(null);
        } else if (!ours || !cell.getTooltip().getText().equals(whole)) {
            Tooltip tip = new Tooltip(whole);
            tip.setWrapText(true);
            tip.setMaxWidth(480);
            tip.getProperties().put(CUT_TIP, true);
            cell.setTooltip(tip);
        }
    }

    /** Whether the cell shows its text with an ellipsis. */
    static boolean cut(Labeled cell) {
        if (cell.getText() == null || cell.getText().isEmpty()) return false;
        for (Node child : cell.getChildrenUnmodifiable()) {
            if (child instanceof Text drawn) return !drawn.getText().equals(cell.getText());
        }
        return false;
    }

    // ---- the menu ----

    private ContextMenu titleMenu;

    /** One menu for all titles, so that it is built only once. */
    private ContextMenu titleMenu() {
        if (titleMenu == null) {
            titleMenu = new ContextMenu(new MenuItem(""));
            titleMenu.setOnShowing(event -> titleMenu.getItems().setAll(items()));
        }
        return titleMenu;
    }

    /** The columns to choose from, for a button that opens them by themselves; made anew for every opening. */
    public List<MenuItem> items() {
        List<MenuItem> items = new ArrayList<>();
        List<TableColumnBase<?, ?>> wanted = wanted();
        for (TableColumnBase<?, ?> column : grid.leaves()) {
            String title = title(column);
            if (title.isBlank()) continue;
            if (column.getParentColumn() != null && !title(column.getParentColumn()).isBlank()) title = title(column.getParentColumn()) + ": " + title;
            String explanation = spec(column).explanation;
            if (explanation != null && explanation.length() <= SHORT && !explanation.equals(title)) title += "  ·  " + explanation;
            CheckMenuItem item = new CheckMenuItem(isSqueezedOut(column) ? title + "  (im Moment kein Platz)" : title);
            item.setMnemonicParsing(false);
            item.setSelected(spec(column).wanted);
            // The last column cannot be taken away: the table would have no titles left to bring one back. Nor can the last name.
            item.setDisable(spec(column).wanted && wanted.size() == 1 || lastName(column));
            item.setOnAction(event -> choose(item.isSelected(), column));
            items.add(item);
        }
        MenuItem reset = new MenuItem("Spalten zurücksetzen");
        reset.setOnAction(event -> reset());
        items.addAll(Arrays.asList(new SeparatorMenuItem(), reset));
        return items;
    }

    private static Spec spec(TableColumnBase<?, ?> column) {
        Object known = column.getProperties().get(SPEC);
        if (known instanceof Spec spec) return spec;
        Spec spec = new Spec();
        column.getProperties().put(SPEC, spec);
        return spec;
    }
}
