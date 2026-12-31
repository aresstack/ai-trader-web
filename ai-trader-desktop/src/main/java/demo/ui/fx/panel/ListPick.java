package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Control;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.util.Callback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What all lists that drive other windows have in common.
 *
 * <p>One click and the arrow keys only mark a row, so that the user can look through the list, sort it and drag its rows
 * in peace. A double click or Enter picks the row: its value goes to every window that goes by the list
 * ({@link FxWorkspace#pick}). The row whose value these windows show wears a dotted frame besides the coloured mark. It
 * keeps the frame when another row is marked or the rows change their places, and when the windows turn to another
 * value the frame goes there.
 *
 * <p>Installed after the list has its cells ({@code setRowFactory}, {@code setCellFactory}); there is nothing to close.
 * What a window shows inside itself, such as the details beside its list, still goes by the marked row. A window that
 * shows its rows as tiles does the same with {@link #tiles}.
 */
public final class ListPick<T> {
    /** The row the other windows show; the frame itself is drawn by the style sheet, see "Picked rows" there. */
    private static final PseudoClass PICKED = PseudoClass.getPseudoClass("picked");

    @FunctionalInterface
    public interface Action<T> {
        /** @param chart what happens to the chart, to be handed to {@link FxWorkspace#pick} */
        void pick(T row, Chart chart);
    }

    private final FxWorkspace workspace;
    private final Supplier<List<T>> rows;
    private final Supplier<? extends List<?>> marked;
    private final Set<IndexedCell<T>> cells = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Node, T> tiles = new WeakHashMap<>();
    private final ChangeListener<WorkspaceState> changed = (observable, before, now) -> workspaceChanged();

    private final Function<T, InstrumentTransfer> value;
    private Function<T, ?> key = this::place;
    private Predicate<T> also, preferred = row -> false;
    private boolean everyRow;
    private Action<T> action = this::pass;
    /** The list, or null for tiles. */
    private Control list;

    /** What the other windows showed when the rows were compared last. */
    private Selection shown;
    /** The keys of the row with the frame, of the row picked last, and of the row the first of two clicks went to. */
    private Object framed, picked, pressed;
    private boolean due;

    private ListPick(Node owner, FxWorkspace workspace, Function<T, InstrumentTransfer> value, Supplier<List<T>> rows, Supplier<? extends List<?>> marked) {
        this.workspace = workspace;
        this.value = Objects.requireNonNull(value, "value");
        this.rows = rows;
        this.marked = marked;
        // It lives as long as the list does.
        owner.getProperties().put(this, this);
        if (workspace != null) workspace.stateProperty().addListener(new WeakChangeListener<>(changed));
        later();
    }

    private ListPick<T> listening(Control list) {
        this.list = list;
        list.addEventHandler(KeyEvent.KEY_PRESSED, this::pressed);
        // Whoever selects a row in the user's place, an advisor or a lesson, means its value; no chart comes in front of what they show.
        AdvisorMay.pick(list, () -> single().ifPresent(row -> action.pick(row, Chart.NONE)));
        return this;
    }

    /**
     * @param workspace seen from the window of the list; null for a window shown by itself, where nothing can be picked
     * @param value     what a row stands for; null for one that stands for no instrument, such as a heading
     */
    public static <T> ListPick<T> in(TableView<T> table, FxWorkspace workspace, Function<T, InstrumentTransfer> value) {
        ListPick<T> pick = new ListPick<>(table, workspace, value, table::getItems, () -> table.getSelectionModel().getSelectedItems()).listening(table);
        Callback<TableView<T>, TableRow<T>> own = table.getRowFactory();
        table.setRowFactory(view -> pick.attached(own == null ? new TableRow<>() : own.call(view)));
        pick.follow(table.itemsProperty(), table::getItems);
        return pick;
    }

    /** As {@link #in(TableView, FxWorkspace, Function)}. */
    public static <T> ListPick<T> in(ListView<T> list, FxWorkspace workspace, Function<T, InstrumentTransfer> value) {
        ListPick<T> pick = new ListPick<>(list, workspace, value, list::getItems, () -> list.getSelectionModel().getSelectedItems()).listening(list);
        Callback<ListView<T>, ListCell<T>> own = Objects.requireNonNull(list.getCellFactory(), "The list needs its cells first.");
        list.setCellFactory(view -> pick.attached(own.call(view)));
        pick.follow(list.itemsProperty(), list::getItems);
        return pick;
    }

    /** As {@link #in(TableView, FxWorkspace, Function)}. */
    public static <T> ListPick<T> in(TreeTableView<T> table, FxWorkspace workspace, Function<T, InstrumentTransfer> value) {
        ListPick<T> pick = new ListPick<>(table, workspace, value, () -> below(table.getRoot(), new ArrayList<>()),
                () -> table.getSelectionModel().getSelectedItems().stream().filter(Objects::nonNull).map(TreeItem::getValue).toList()).listening(table);
        Callback<TreeTableView<T>, TreeTableRow<T>> own = table.getRowFactory();
        table.setRowFactory(view -> pick.attached(own == null ? new TreeTableRow<>() : own.call(view)));
        EventHandler<TreeItem.TreeModificationEvent<T>> moved = event -> pick.later();
        ChangeListener<TreeItem<T>> root = (observable, before, now) -> {
            if (before != null) before.removeEventHandler(TreeItem.<T>treeNotificationEvent(), moved);
            if (now != null) now.addEventHandler(TreeItem.<T>treeNotificationEvent(), moved);
            pick.later();
        };
        table.rootProperty().addListener(root);
        root.changed(null, null, table.getRoot());
        return pick;
    }

    /**
     * For rows that are drawn as tiles, such as the dates of a week. Each of them is announced with {@link #tile}, and
     * its style class stands with the others under "Picked rows" in the style sheet.
     *
     * @param owner the window they are in
     * @param rows  all that are shown, in their order
     */
    public static <T> ListPick<T> tiles(Node owner, FxWorkspace workspace, Supplier<List<T>> rows, Function<T, InstrumentTransfer> value) {
        return new ListPick<>(owner, workspace, value, rows, List::of);
    }

    private static <T> List<T> below(TreeItem<T> parent, List<T> found) {
        if (parent == null) return found;
        for (TreeItem<T> child : parent.getChildren()) {
            if (child.getValue() != null) found.add(child.getValue());
            below(child, found);
        }
        return found;
    }

    // ── What differs from list to list ─────────────────────────

    /** What picking a row does, instead of passing its value on as it is; e.g. when it has to be looked up first. */
    public ListPick<T> does(Action<T> value) {
        action = Objects.requireNonNull(value, "action");
        return this;
    }

    /** Also a row that stands for no instrument can be picked, such as a sector; {@link #does} says what it does. */
    public ListPick<T> everyRow() {
        everyRow = true;
        return this;
    }

    /**
     * What tells the rows apart where several stand for the same instrument, such as two orders for one share. Of these
     * the picked one wears the frame. It has to stay the same when the row is replaced by a newer state of itself.
     */
    public ListPick<T> by(Function<T, ?> value) {
        key = Objects.requireNonNull(value, "key");
        return this;
    }

    /** Where no row stands for the instrument the other windows show, one of these wears the frame, such as the country the lists are narrowed to. */
    public ListPick<T> also(Predicate<T> value) {
        also = Objects.requireNonNull(value, "also");
        return this;
    }

    /** Of several rows for one instrument these wear the frame rather than the others, such as the dates to come. */
    public ListPick<T> prefer(Predicate<T> value) {
        preferred = Objects.requireNonNull(value, "preferred");
        return this;
    }

    /** This node shows a row now. */
    public void tile(Node node, T row) {
        if (tiles.put(node, row) == null) node.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicked(node, tiles.get(node), event));
        frame(node, framed(row));
        later();
    }

    // ── Picking ────────────────────────────────────────────────

    /** Pick a row as with a double click, e.g. from a menu. */
    public void pick(T row) {
        if (!pickable(row)) return;
        picked = key.apply(row);
        if (list != null) AdvisorMay.picked(list);
        action.pick(row, Chart.THERE);
        // Where it is what the windows show already, nothing else tells of it.
        later();
    }

    private void pass(T row, Chart chart) {
        InstrumentTransfer transfer = value.apply(row);
        if (transfer == null || workspace == null) return;
        if (transfer.resolved()) workspace.pick(transfer.instrument(), transfer.listing(), chart);
        else workspace.pick(transfer.instrumentId(), chart);
    }

    private boolean pickable(T row) {
        return row != null && (everyRow || value.apply(row) != null);
    }

    @SuppressWarnings("unchecked")
    private Optional<T> single() {
        List<T> rows = (List<T>) marked.get().stream().filter(Objects::nonNull).toList();
        return rows.size() == 1 ? Optional.of(rows.getFirst()).filter(this::pickable) : Optional.empty();
    }

    private void pressed(KeyEvent event) {
        if (event.getCode() != KeyCode.ENTER || event.isControlDown() || event.isShiftDown() || event.isAltDown() || event.isMetaDown()
                || event.getTarget() instanceof TextInputControl) return;
        single().ifPresent(row -> {
            pick(row);
            event.consume();
        });
    }

    private void clicked(Node node, T row, MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY || event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
        Object clicked = !pickable(row) || onControl(node, event) ? null : key.apply(row);
        // Rows can change their places between two clicks; the second one then went to another value than the user meant.
        if (event.getClickCount() == 2 && clicked != null && clicked.equals(pressed)) pick(row);
        pressed = event.getClickCount() == 1 ? clicked : null;
    }

    /** A button in a row, or the arrow that folds it, does its own work, also twice. */
    private static boolean onControl(Node row, MouseEvent event) {
        for (Node node = event.getTarget() instanceof Node hit ? hit : null; node != null && node != row; node = node.getParent()) {
            if (node instanceof ButtonBase || node instanceof TextInputControl || node instanceof ComboBoxBase<?>
                    || node.getStyleClass().contains("tree-disclosure-node")) return true;
        }
        return false;
    }

    // ── The frame ──────────────────────────────────────────────

    private static void frame(Node node, boolean framed) {
        node.pseudoClassStateChanged(PICKED, framed);
    }

    private boolean framed(T row) {
        return framed != null && row != null && framed.equals(key.apply(row));
    }

    private <C extends IndexedCell<T>> C attached(C cell) {
        cells.add(cell);
        cell.itemProperty().addListener((observable, before, now) -> frame(cell));
        cell.emptyProperty().addListener((observable, before, now) -> frame(cell));
        cell.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicked(cell, item(cell), event));
        frame(cell);
        return cell;
    }

    private void frame(IndexedCell<T> cell) {
        frame(cell, framed(item(cell)));
    }

    private T item(IndexedCell<T> cell) {
        return cell.isEmpty() ? null : cell.getItem();
    }

    private void follow(Observable property, Supplier<ObservableList<T>> items) {
        ListChangeListener<T> moved = change -> later();
        ObservableList<?>[] now = new ObservableList<?>[1];
        Runnable turn = () -> {
            if (now[0] != null) now[0].removeListener((ListChangeListener<Object>) (ListChangeListener<?>) moved);
            now[0] = items.get();
            if (items.get() != null) items.get().addListener(moved);
            later();
        };
        property.addListener(observable -> turn.run());
        turn.run();
    }

    private void workspaceChanged() {
        if (also != null || !Objects.equals(shown, workspace.shown().orElse(null))) later();
    }

    /** Many rows can change at once; they are compared together. */
    private void later() {
        if (due) return;
        due = true;
        Platform.runLater(this::compare);
    }

    private void compare() {
        due = false;
        shown = workspace == null ? null : workspace.shown().orElse(null);
        List<T> all = rows.get();
        Object best = null;
        int fit = 0;
        if (all != null) {
            for (T row : all) {
                Object candidate = row == null ? null : key.apply(row);
                int found = candidate == null ? 0 : fit(row, candidate);
                if (found <= fit) continue;
                fit = found;
                best = candidate;
            }
        }
        if (Objects.equals(best, framed)) return;
        framed = best;
        List.copyOf(cells).forEach(this::frame);
        Map.copyOf(tiles).forEach((node, row) -> frame(node, framed(row)));
    }

    /** How well a row fits what the other windows show, 0 for not at all: its venue counts more than that it was picked last. */
    private int fit(T row, Object key) {
        int same = shown == null ? 0 : same(value.apply(row), shown);
        if (same == 0 && (also == null || !also.test(row))) return 0;
        return 1 + 4 * same + (key.equals(picked) ? 2 : 0) + (preferred.test(row) ? 1 : 0);
    }

    /** 0 for another instrument, 2 for the same at the same venue, 1 for the same at another or an unknown one. */
    private static int same(InstrumentTransfer row, Selection shown) {
        if (row == null) return 0;
        Instrument there = shown.instrument(), here = row.instrument();
        boolean same = here == null ? same(row.instrumentId(), there.id()) || same(row.instrumentId(), there.isin()) || same(row.instrumentId(), there.wkn())
                : same(here.id(), there.id()) || same(here.isin(), there.isin()) || same(here.wkn(), there.wkn());
        if (!same) return 0;
        return row.listing() != null && shown.listing() != null && row.listing().id().equals(shown.listing().id()) ? 2 : 1;
    }

    private static boolean same(String one, String other) {
        return one != null && !one.isBlank() && one.equalsIgnoreCase(other);
    }

    /** A row is its value at its venue, whatever its price; one that stands for no instrument is only itself. */
    private Object place(T row) {
        InstrumentTransfer transfer = value.apply(row);
        return transfer == null ? row : transfer.listing() != null ? transfer.listing().id().value() : transfer.instrumentId();
    }
}
