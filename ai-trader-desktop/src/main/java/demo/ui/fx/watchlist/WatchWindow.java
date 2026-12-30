package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.Line;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.export.PrintPages;
import demo.ui.fx.export.PrintPreview;
import demo.ui.fx.export.TableData;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A watchlist that tells which of its values deserve a look today, and why. In the side column it shows two lines per value,
 * in a wide window a table; both draw the same rows, which keep their prices when the view changes.
 *
 * <p>Selecting a row selects the instrument for group A. Entries and groups belong to the watchlist and are stored through the
 * shared service; order, columns and view belong to this window and are reported so that the workspace stores them per panel.
 */
public final class WatchWindow implements AutoCloseable, WatchModel.Listener {
    /** Up to this width the automatic view shows two lines per value. */
    private static final double LINES_UNTIL = 440;
    /** Around that width the view does not flip back and forth while the window is dragged. */
    private static final double MARGIN = 24;
    private static final Duration RESORT = Duration.millis(250);
    /** So long after the last move of the mouse over the rows none of them changes its place under it. */
    private static final long CALM = 1200;
    private static final long SAME_CLICK = 300;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final WatchDesk desk;
    private final WatchLayout layout;
    private final WatchModel model;
    private final WatchEdits edits;
    private final IndexLists indices;
    private final WatchMenus menus;
    private final WatchBar bar;
    private final WatchFooter footer;
    private final WatchPreview preview;
    private final HintOpening openings;
    private final Actions actions = new Actions();
    private final EmptyState empty = new EmptyState(Icons.STAR, "").loading("Watchlist wird geladen …");
    private final StackPane body = new StackPane();
    private final BorderPane root = new BorderPane();
    private final PauseTransition resort = new PauseTransition(RESORT);
    private final ChangeListener<ConnectionController.State> connection = (observable, before, state) -> connectionChanged(state);
    private final Subscription changes;
    private final Subscription events;

    private WatchTable table;
    private WatchLines lines;
    /** The view on screen; null until the window knows its width. */
    private WatchView view;
    private View shape = View.TABLE;
    private Watchlist list;
    private String words = "";
    /** The order to go back to when a column is no longer sorted by. */
    private WatchOrder named = WatchOrder.URGENT;
    private boolean loaded;
    private boolean closed;
    private long moved;
    private WatchRow clicked;
    private long clickedAt;

    public WatchWindow(DesktopContext context, FxWorkspace workspace, WatchlistSettings initial, Consumer<WatchlistSettings> onSettingsChanged) {
        this.context = context;
        this.workspace = workspace;
        desk = WatchDesk.of(context);
        layout = new WatchLayout(initial, settings -> {
            onSettingsChanged.accept(settings);
            lined();
        });
        if (WatchOrder.of(initial) != null) named = WatchOrder.of(initial);
        model = new WatchModel(context, desk, SuppliedColumn.all(context), this);
        bar = new WatchBar(new Choices());
        footer = new WatchFooter(this::reveal, () -> order(WatchOrder.URGENT));
        indices = new IndexLists(context, footer::notice, this::showList);
        edits = new WatchEdits(context, workspace, () -> list);
        menus = new WatchMenus(context, edits, new Menus());
        preview = new WatchPreview(root, desk, model, indices::memberships);
        openings = new HintOpening(context, workspace);

        root.getStyleClass().add("watchlist");
        root.setTop(bar);
        root.setCenter(body);
        root.setBottom(footer);
        body.getChildren().setAll(empty);
        body.setMinSize(0, 0);
        InstrumentDrag.target(body, edits::add);
        body.addEventFilter(MouseEvent.MOUSE_MOVED, event -> moved = System.currentTimeMillis());
        root.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.F || !event.isShortcutDown() || event.isAltDown() || event.isShiftDown()) return;
            bar.startSearching("");
            event.consume();
        });
        root.addEventHandler(KeyEvent.KEY_TYPED, this::typed);
        bar.setOnStopped(() -> { if (view != null) view.node().requestFocus(); });
        Button columns = bar.columns();
        columns.setOnAction(event -> new ContextMenu(table().columns().items().toArray(MenuItem[]::new)).show(columns, Side.BOTTOM, 0, 0));
        AdvisorMay.open(columns, () -> table().columns().items());
        Button manage = bar.manage();
        manage.setOnAction(event -> indices.entries(list, more -> {
            ContextMenu menu = new ContextMenu(menus.ofLists().toArray(MenuItem[]::new));
            if (!more.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(more);
            if (!closed) menu.show(manage, Side.BOTTOM, 0, 0);
        }));
        AdvisorMay.open(manage, menus::ofLists);
        resort.setOnFinished(event -> resort());
        root.widthProperty().addListener((observable, before, width) -> shape(width.doubleValue()));
        if (initial.view() != View.AUTOMATIC) shape(0);

        context.connection().stateProperty().addListener(connection);
        changes = context.watchlists().observe(all -> Platform.runLater(() -> lists(all)));
        events = workspace.onEvent(this::onEvent);
        context.worker().execute(() -> {
            List<Watchlist> all = context.watchlists().all();
            Platform.runLater(() -> lists(all));
        });
    }

    public Node node() {
        return root;
    }

    /** The current layout of this window. */
    public WatchlistSettings settings() {
        return layout.now();
    }

    /** Take a layout over from the workspace; the echo of the window's own changes is ignored. */
    public void applySettings(WatchlistSettings updated) {
        if (!layout.accept(updated)) return;
        layout.quietly(() -> {
            if (WatchOrder.of(updated) != null) named = WatchOrder.of(updated);
            if (table != null) table.reload();
            if (updated.watchlistId() != null && (list == null || !list.id().equals(updated.watchlistId()))) showList(updated.watchlistId());
            shape(root.getWidth());
            lined();
            arrange();
        });
    }

    // ── Lists ──────────────────────────────────────────────────

    private void lists(List<Watchlist> all) {
        if (closed) return;
        loaded = true;
        // The chosen list may have been deleted and brought back; until then the window stays with the one it shows instead.
        Watchlist next = find(all, layout.now().watchlistId()).or(() -> list == null ? Optional.empty() : find(all, list.id()))
                .orElse(all.isEmpty() ? null : all.getFirst());
        bar.lists(all, next);
        show(next);
    }

    private static Optional<Watchlist> find(List<Watchlist> all, String id) {
        return all.stream().filter(each -> each.id().equals(id)).findFirst();
    }

    /** Bring a list into the window as if the user had chosen it. */
    private void showList(String id) {
        bar.lists().getItems().stream().filter(each -> each.id().equals(id)).findFirst().ifPresent(bar.lists()::setValue);
    }

    private void show(Watchlist next) {
        list = next;
        model.show(next == null ? null : next.id(), next == null ? List.of() : next.entries());
        indices.readMemberships();
        arrange();
        workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> highlight(selection.listing()));
    }

    private void onEvent(WorkspaceEvent event) {
        if (event instanceof WorkspaceEvent.InstrumentSelected selected && WorkspaceState.DEFAULT_GROUP.equals(selected.group())) {
            highlight(selected.selection().listing());
        }
    }

    /** Keep the row of the selected value marked when it was selected elsewhere, on its own venue or on another one. */
    private void highlight(Listing listing) {
        if (listing == null || view == null) return;
        WatchRow row = model.row(listing.id());
        if (row == null) row = model.rows().stream().filter(each -> each.entry().listing().instrumentId().equals(listing.instrumentId())).findFirst().orElse(null);
        List<WatchRow> marked = view.marked();
        if (row == null || marked.size() > 1 || marked.equals(List.of(row))) return;
        view.mark(List.of(row));
    }

    /** Show where a value stands, e.g. the strongest one of the footer. */
    private void reveal(Watched value) {
        WatchRow row = model.row(value.entry().listing().id());
        if (row == null || view == null) return;
        if (row.entry().grouped() && layout.now().collapsedGroups().contains(row.entry().group())) {
            layout.change(settings -> settings.withGroupCollapsed(row.entry().group(), false));
            arrange();
        }
        view.mark(List.of(row));
        actions.chosen(row);
    }

    // ── Order and view ─────────────────────────────────────────

    private List<WatchSection> sections() {
        return WatchSection.of(model.rows(), layout.now(), WatchSection.matching(words));
    }

    private void arrange() {
        if (closed) return;
        resort.stop();
        List<WatchSection> sections = sections();
        if (view != null) view.show(sections);
        bar.show(layout.now(), shape);
        sayWhyEmpty(sections.isEmpty());
        foot();
        preview.refresh();
    }

    private void sayWhyEmpty(boolean nothing) {
        empty.setVisible(nothing);
        empty.setManaged(nothing);
        if (!nothing || !loaded) return;
        if (list == null) empty.show(Icons.STAR, "Du hast noch keine Watchlist.").action("Anlegen", () -> menus.create(this::showList));
        else if (list.entries().isEmpty()) empty.show(Icons.STAR, "Diese Watchlist ist noch leer. Zieh einen Wert hierher oder such ihn oben.").action(null, null);
        else empty.show(Icons.SEARCH, "Kein Wert dieser Liste passt zu „" + words.strip() + "“.").action("Alle zeigen", bar::stopSearching);
    }

    private void foot() {
        // About an empty list the window says everything in its middle.
        boolean silent = loaded && (list == null || list.entries().isEmpty());
        footer.empty(silent);
        ConnectionController.State state = context.connection().state();
        if (state == ConnectionController.State.RECONNECTING) {
            footer.show(null, StaleData.NOTICE, null);
            return;
        }
        List<String> more = new ArrayList<>();
        int marked = view == null ? 0 : view.marked().size();
        if (marked > 1) more.add(marked + " markiert");
        if (state == ConnectionController.State.DISCONNECTED && list != null && !list.entries().isEmpty()) {
            boolean priced = model.rows().stream().anyMatch(row -> row.value().last().isPresent());
            more.add(priced ? "letzter Stand" : "Kurse nach dem Verbinden");
        }
        footer.show(list == null ? null : model.summary(), String.join(" · ", more), list == null ? null : IndexLists.origin(list));
    }

    private void order(WatchOrder order) {
        named = order;
        layout.change(order::in);
        arrange();
    }

    /** Whether new prices and hints can change the order or what the search finds. */
    private boolean live() {
        QuoteColumn column = QuoteColumn.parse(layout.now().sortColumn()).orElse(null);
        return !words.isBlank() || column != null && (column.kind() != QuoteColumn.Kind.TEXT || column.supplied());
    }

    @Override public void valuesChanged() {
        if (closed) return;
        foot();
        preview.refresh();
        if (live() && resort.getStatus() != Animation.Status.RUNNING) resort.playFromStart();
    }

    @Override public void trouble(String text) {
        if (!closed && text != null && !text.isBlank()) footer.notice(text);
    }

    private void resort() {
        // Nobody should click on a value and hit the one that has just taken its place.
        if (System.currentTimeMillis() - moved < CALM) resort.playFromStart();
        else arrange();
    }

    private View effective(double width) {
        View wanted = layout.now().view();
        if (wanted == View.TILES) return View.TABLE;
        if (wanted != View.AUTOMATIC) return wanted;
        if (width <= 0) return null;
        return width < (view != null && shape == View.LINES ? LINES_UNTIL + MARGIN : LINES_UNTIL) ? View.LINES : View.TABLE;
    }

    private void shape(double width) {
        View next = effective(width);
        if (closed || next == null || next == shape && view != null) return;
        List<WatchRow> marked = view == null ? List.of() : view.marked();
        shape = next;
        view = next == View.LINES ? lines() : table();
        body.getChildren().setAll(view.node(), empty);
        dim();
        lined();
        arrange();
        view.mark(marked);
        if (marked.isEmpty()) workspace.selection(WorkspaceState.DEFAULT_GROUP).ifPresent(selection -> highlight(selection.listing()));
    }

    private void lined() {
        if (view != null) model.line(layout.now().line(), view.showsLines());
    }

    private WatchTable table() {
        if (table == null) table = new WatchTable(layout, model.supplied(), actions);
        return table;
    }

    private WatchLines lines() {
        if (lines == null) lines = new WatchLines(layout, actions);
        return lines;
    }

    // ── Connection ─────────────────────────────────────────────

    /** While there is no connection the last prices stay, but look as old as they are. */
    private void connectionChanged(ConnectionController.State state) {
        dim();
        if (state != ConnectionController.State.RECONNECTING) model.reconnect();
        foot();
    }

    private void dim() {
        if (view != null) StaleData.mark(view.node(), context.connection().state() != ConnectionController.State.CONNECTED);
    }

    // ── Keys ───────────────────────────────────────────────────

    /** Whoever types while the list has the focus is looking for a value. */
    private void typed(KeyEvent event) {
        if (event.getTarget() instanceof TextInputControl || event.isShortcutDown() || event.isControlDown() || event.isAltDown() || event.isMetaDown()) return;
        String letters = event.getCharacter();
        if (letters == null || letters.isBlank() || !Character.isLetterOrDigit(letters.codePointAt(0))) return;
        bar.startSearching(letters);
        event.consume();
    }

    // ── Menus and export ───────────────────────────────────────

    /** Entries for the options menu of the window: its columns and the export. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        if (shape == View.TABLE) items.addAll(List.of(table().columns().menu(), new SeparatorMenuItem()));
        items.addAll(exportOptions());
        return items;
    }

    /** CSV export and print of the shown watchlist as displayed; in the row menu and the window's options menu. */
    public List<MenuItem> exportOptions() {
        Supplier<String> name = () -> list == null ? "Watchlist" : "Watchlist " + list.name();
        return List.of(
                ExportActions.item("Als CSV exportieren …", () -> CsvExportDialog.export(ExportActions.window(root), name.get(),
                        view == null ? 0 : view.marked().size(), this::exportTable)),
                ExportActions.item("Drucken …", () -> {
                    String title = name.get();
                    CsvTable data = exportTable(false);
                    PrintPreview.show(ExportActions.window(root), title, area -> PrintPages.table(title, data, area));
                }));
    }

    /** The chosen columns in their order, those without room included, and the values in the order shown; raw values, not German display text. */
    public CsvTable exportTable(boolean markedOnly) {
        List<QuoteColumn> columns = layout.now().visibleColumns().stream().filter(column -> column != QuoteColumn.LINE)
                .filter(column -> !column.supplied() || model.supplied().containsKey(column)).toList();
        boolean grouped = list != null && !list.groups().isEmpty();
        List<String> headers = new ArrayList<>();
        if (grouped) headers.add("Gruppe");
        columns.forEach(column -> headers.add(column.label()));
        List<WatchRow> rows = markedOnly && view != null ? view.marked() : sections().stream().flatMap(section -> section.rows().stream()).toList();
        List<List<String>> data = new ArrayList<>();
        for (WatchRow row : rows) {
            List<String> line = new ArrayList<>();
            if (grouped) line.add(row.entry().group());
            for (QuoteColumn column : columns) line.add(text(row.raw(column)));
            data.add(line);
        }
        return new CsvTable(headers, data);
    }

    private static String text(Object raw) {
        if (raw instanceof WatchHint hint) return hint.text();
        if (raw instanceof NextDate next) return TableData.text(next.day());
        return TableData.text(raw);
    }

    @Override public void close() {
        layout.report();
        closed = true;
        resort.stop();
        preview.hide();
        footer.close();
        indices.close();
        events.close();
        changes.close();
        context.connection().stateProperty().removeListener(connection);
        model.close();
    }

    // ── What the parts ask for ─────────────────────────────────

    private final class Choices implements WatchBar.Handler {
        @Override public void list(Watchlist next) {
            if (next != null) layout.change(settings -> settings.withWatchlist(next.id()));
            // A search belongs to the list it was typed for.
            if (!words.isBlank()) bar.stopSearching();
            show(next);
        }

        @Override public void search(String text) {
            words = text;
            arrange();
        }

        @Override public void order(WatchOrder order) {
            WatchWindow.this.order(order);
        }

        @Override public void view(View chosen) {
            layout.change(settings -> settings.withView(chosen));
            shape(root.getWidth());
            bar.show(layout.now(), shape);
        }

        @Override public void line(Line chosen) {
            layout.change(settings -> settings.withLine(chosen));
            lined();
        }
    }

    private final class Menus implements WatchMenus.Owner {
        @Override public Watchlist list() {
            return list;
        }

        @Override public List<WatchRow> marked() {
            return view == null ? List.of() : view.marked();
        }

        @Override public boolean ownOrder() {
            WatchOrder order = WatchOrder.of(layout.now());
            return order == WatchOrder.OWN || order == WatchOrder.URGENT && marked().stream().noneMatch(row -> row.raw(QuoteColumn.URGENT) != null);
        }

        @Override public void chart(WatchRow row) {
            actions.opened(row);
        }

        @Override public void order(WatchRow row) {
            actions.chosen(row);
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        }

        @Override public void remove() {
            actions.remove();
        }

        @Override public void foldAll(boolean folded) {
            if (list == null) return;
            List<String> groups = new ArrayList<>(list.groups());
            groups.add("");
            layout.change(settings -> {
                WatchlistSettings next = settings;
                for (String group : groups) next = next.withGroupCollapsed(group, folded);
                return next;
            });
            arrange();
        }

        @Override public void open(String group) {
            layout.change(settings -> settings.withGroupCollapsed(group, false));
        }

        @Override public void show(String id) {
            showList(id);
        }

        @Override public List<MenuItem> exports() {
            return exportOptions();
        }
    }

    private final class Actions implements WatchActions {
        /**
         * A click hands the value to the windows linked to group A, e.g. the order ticket of a template; windows with their
         * own instrument stay as they are.
         */
        @Override public void chosen(WatchRow row) {
            preview.hide();
            long now = System.currentTimeMillis();
            // The mark and the click both tell of the same press.
            if (row == clicked && now - clickedAt < SAME_CLICK) return;
            clicked = row;
            clickedAt = now;
            select(row);
        }

        private CompletableFuture<CommandResult> select(WatchRow row) {
            InstrumentTransfer entry = WatchTransfers.of(row);
            return workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, entry.instrument(), entry.listing()));
        }

        /** Two clicks: a new, independent chart on the venue of the entry. */
        @Override public void opened(WatchRow row) {
            preview.hide();
            workspace.execute(chart(row));
        }

        private WorkspaceCommand chart(WatchRow row) {
            InstrumentTransfer entry = WatchTransfers.of(row);
            return WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, entry.instrument(), entry.listing());
        }

        @Override public void follow(WatchRow row, WatchHint hint) {
            if (row == null) return;
            preview.hide();
            openings.open(hint, select(row), chart(row));
        }

        @Override public void menu(WatchRow row, Node at, double screenX, double screenY) {
            preview.hide();
            (row.isHead() ? menus.ofGroup(row.group()) : menus.ofRows(view.node())).show(at, screenX, screenY);
        }

        @Override public void marked() {
            foot();
        }

        @Override public void remove() {
            edits.remove(new Menus().marked().stream().map(WatchRow::entry).toList());
        }

        @Override public void folded(WatchRow head, boolean folded) {
            layout.change(settings -> settings.withGroupCollapsed(head.group(), folded));
            // The table has folded the group itself.
            if (view == lines) arrange();
        }

        @Override public void sorted(QuoteColumn column, boolean ascending) {
            if (column == null) {
                // The table is still busy with the click that took the order away.
                Platform.runLater(() -> order(named));
                return;
            }
            layout.change(settings -> settings.withSort(column.id(), ascending));
            arrange();
        }

        @Override public void onScreen(WatchRow row) {
            model.onScreen(row);
        }

        @Override public void hovered(WatchRow row, Node at) {
            preview.rest(row, at);
        }
    }
}
