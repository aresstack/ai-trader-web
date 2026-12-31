package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.StarLists;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishWay;
import com.aresstack.aitrader.application.watchlist.smart.SmartList;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.Line;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.dnd.InstrumentLoad;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.explorer.SuppliedColumn;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.export.PrintPages;
import demo.ui.fx.export.PrintPreview;
import demo.ui.fx.export.TableData;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.InSight;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * A watchlist that tells which of its values deserve a look today, and why. In the side column it shows two lines per value,
 * in a wide window a table; both draw the same rows, which keep their prices when the view changes.
 *
 * <p>One click only marks a row, a double click hands its value to the linked windows ({@link ListPick}). Entries and groups belong to the watchlist and are stored through the
 * shared service; order, columns and view belong to this window and are reported so that the workspace stores them per panel.
 * Beside the lists of the user stand those that fill themselves, see {@link SmartList}: they change under the window, and
 * nothing in them is stored.
 */
public final class WatchWindow implements AutoCloseable, WatchModel.Listener {
    /** Up to this width the automatic view shows two lines per value. */
    private static final double LINES_UNTIL = 440;
    /** Around that width the view does not flip back and forth while the window is dragged. */
    private static final double MARGIN = 24;
    private static final Duration RESORT = Duration.millis(250);
    /** What fills a list arrives in small pieces; they are shown together. */
    private static final Duration REFILL = Duration.millis(200);
    /** So long after the last move of the mouse over the rows none of them changes its place under it. */
    private static final long CALM = 1200;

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
    private final WatchNotes notes;
    private final HintOpening openings;
    private final Stars stars;
    private final WatchArrivals arrivals;
    private final WatchPaste pasting;
    private final WatchDrop drop;
    private final WatchAdder adder;
    private final InSight inSight;
    private final Actions actions = new Actions();
    private final EmptyState empty = new EmptyState(Icons.STAR, "").loading("Watchlist wird geladen …");
    private final StackPane body = new StackPane();
    private final BorderPane root = new BorderPane();
    private final PauseTransition resort = new PauseTransition(RESORT);
    private final PauseTransition refill = new PauseTransition(REFILL);
    private final ChangeListener<ConnectionController.State> connection = (observable, before, state) -> connectionChanged(state);
    private final Subscription changes;
    private final Subscription offers;
    private final Subscription starred;
    private final Subscription events;

    private WatchTable table;
    private WatchLines lines;
    /** The view on screen; null until the window knows its width. */
    private WatchView view;
    private View shape = View.TABLE;
    /** The lists of the user, as they are stored. */
    private List<Watchlist> own = List.of();
    /** The list in the window; null without one. */
    private Watchlist list;
    /** Its rows as they stand on screen. */
    private List<WatchSection> arranged = List.of();
    /** The list in the window when it is one that fills itself, else null; and how the window hears of its changes. */
    private SmartList automatic;
    private Subscription filling = () -> { };
    private String words = "";
    /** The order to go back to when a column is no longer sorted by. */
    private WatchOrder named = WatchOrder.URGENT;
    private boolean loaded;
    private boolean closed;
    private long moved;

    public WatchWindow(DesktopContext context, FxWorkspace workspace, WatchlistSettings initial, Consumer<WatchlistSettings> onSettingsChanged) {
        this.context = context;
        this.workspace = workspace;
        desk = WatchDesk.of(context);
        stars = Stars.of(context);
        layout = new WatchLayout(initial, settings -> {
            onSettingsChanged.accept(settings);
            lined();
        });
        if (WatchOrder.of(initial) != null) named = WatchOrder.of(initial);
        model = new WatchModel(context, desk, SuppliedColumn.all(context.research()), this);
        bar = new WatchBar(new Choices());
        footer = new WatchFooter(this::reveal, () -> order(WatchOrder.URGENT));
        notes = new WatchNotes(context, workspace, desk, footer::notice);
        indices = new IndexLists(context, footer::notice, this::showList);
        edits = new WatchEdits(context, workspace, () -> automatic == null ? list : null);
        menus = new WatchMenus(context, edits, desk.automatic(), stars, new Menus());
        preview = new WatchPreview(root, desk, model, indices::memberships);
        openings = new HintOpening(context, workspace);

        root.getStyleClass().add("watchlist");
        root.setTop(bar);
        root.setCenter(body);
        root.setBottom(footer);
        body.getChildren().setAll(empty);
        body.setMinSize(0, 0);
        Dropping dropping = new Dropping();
        arrivals = new WatchArrivals(workspace, stars, dropping);
        Adding adding = new Adding();
        pasting = new WatchPaste(root, context, stars, arrivals, adding);
        drop = new WatchDrop(body, arrivals, pasting, dropping);
        adder = new WatchAdder(context, adding);
        StackPane.setAlignment(adder, Pos.TOP_LEFT);
        // Its height follows the choice for all rows of the program.
        adder.prefHeightProperty().addListener((observable, before, height) -> offerRow());
        body.addEventFilter(MouseEvent.MOUSE_MOVED, event -> moved = System.currentTimeMillis());
        body.addEventFilter(DragEvent.DRAG_OVER, event -> moved = System.currentTimeMillis());
        root.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
        root.addEventHandler(KeyEvent.KEY_TYPED, this::typed);
        bar.setOnStopped(() -> { if (view != null) view.node().requestFocus(); });
        Button columns = bar.columns();
        columns.setOnAction(event -> new ContextMenu(table().columns().items().toArray(MenuItem[]::new)).show(columns, Side.BOTTOM, 0, 0));
        AdvisorMay.open(columns, () -> table().columns().items());
        Button manage = bar.manage();
        manage.setOnAction(event -> indices.entries(automatic == null ? list : null, more -> {
            ContextMenu menu = new ContextMenu(menus.ofLists().toArray(MenuItem[]::new));
            if (!more.isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(more);
            if (!closed) menu.show(manage, Side.BOTTOM, 0, 0);
        }));
        AdvisorMay.open(manage, menus::ofLists);
        resort.setOnFinished(event -> resort());
        refill.setOnFinished(event -> fill());
        root.widthProperty().addListener((observable, before, width) -> shape(width.doubleValue()));
        if (initial.view() != View.AUTOMATIC) shape(0);

        context.connection().stateProperty().addListener(connection);
        changes = context.watchlists().observe(all -> Platform.runLater(() -> lists(all)));
        offers = desk.automatic().onChange(() -> Platform.runLater(this::offer));
        inSight = new InSight(root, seen -> tellShown());
        starred = stars.onChange(this::starsChanged);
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

    /** Another list is the standard one, or others are on screen. */
    private void starsChanged() {
        if (closed || !loaded) return;
        offer(false);
        stars();
    }

    private void lists(List<Watchlist> all) {
        loaded = true;
        own = all;
        offer();
    }

    /** The lists have changed, or which of those that fill themselves are to be seen. */
    private void offer() {
        offer(true);
    }

    /** @param again whether what is on them may be different, too */
    private void offer(boolean again) {
        if (closed || !loaded) return;
        String standard = stars.lists().standard().map(Watchlist::id).orElse(null);
        List<ListChoice> all = new ArrayList<>(own.stream().map(each -> ListChoice.of(each, each.id().equals(standard))).toList());
        desk.automatic().visible().forEach(each -> all.add(ListChoice.of(each)));
        // The chosen list may have been deleted and brought back; until then the window stays with the one it shows instead.
        ListChoice next = find(all, layout.now().watchlistId()).or(() -> list == null ? Optional.empty() : find(all, list.id()))
                .orElse(own.isEmpty() ? null : all.getFirst());
        bar.lists(all, next);
        if (again) show(next);
    }

    private static Optional<ListChoice> find(List<ListChoice> all, String id) {
        return all.stream().filter(each -> each.id().equals(id)).findFirst();
    }

    /** Bring a list into the window as if the user had chosen it. */
    private void showList(String id) {
        find(bar.lists().getItems(), id).ifPresent(bar.lists()::setValue);
    }

    private void show(ListChoice next) {
        boolean another = list == null || next == null || !list.id().equals(next.id());
        SmartList before = automatic;
        automatic = next == null ? null : next.automatic();
        if (automatic != before) {
            filling.close();
            filling = automatic == null ? () -> { } : automatic.follow(() -> Platform.runLater(this::filled));
            layout.lend(broughtOrder());
        }
        list = next == null || automatic != null ? null : own.stream().filter(each -> each.id().equals(next.id())).findFirst().orElse(null);
        fill();
        // Another list begins with what matters most on it, wherever the last one stood.
        if (another && view != null) view.toTop();
    }

    /** The list on screen has got other values by itself. */
    private void filled() {
        if (automatic != null && refill.getStatus() != Animation.Status.RUNNING) refill.playFromStart();
    }

    /** Put the values of the chosen list into the rows. */
    private void fill() {
        if (closed) return;
        refill.stop();
        if (automatic != null) list = new Watchlist(automatic.id(), automatic.name(), automatic.entries());
        offerRow();
        model.show(list == null ? null : list.id(), list == null ? List.of() : list.entries(), automatic == null ? entry -> Set.of() : automatic::reasons);
        tellShown();
        stars();
        indices.readMemberships();
        arrange();
    }

    /** Values the user did not put here himself have a star, on a list that fills itself and on one that follows an index. */
    private void stars() {
        boolean offered = automatic != null ? automatic.brings() : list != null && list.index().isPresent();
        for (WatchRow row : model.rows()) {
            StarLists.Standing standing = offered ? stars.standing(WatchTransfers.of(row)) : null;
            row.star(standing == null ? null : new WatchRow.Star(standing.look(), standing.tip()));
        }
    }

    /** Every star of the program speaks of the lists that are on screen, unless the user has named another one. */
    private void tellShown() {
        if (stars.available()) stars.lists().shown(this, closed || !inSight.seen() || list == null || automatic != null ? null : list.id());
    }

    /** Picked in this list or in another one: the row with the frame comes into view, on its own venue or on another one. */
    private void onEvent(WorkspaceEvent event) {
        if (view == null || !(event instanceof WorkspaceEvent.InstrumentSelected selected) || !workspace.picksInto(selected.group())) return;
        Listing listing = selected.selection().listing();
        WatchRow row = listing == null ? null : model.row(listing);
        if (row != null) view.see(row);
    }

    /** Show where a value stands, e.g. the strongest one of the footer. */
    private void reveal(Watched value) {
        WatchRow row = model.row(value.entry().listing().id());
        if (row == null || view == null) return;
        if (row.entry().grouped() && layout.now().collapsedGroups().contains(row.entry().group())) fold(row.entry().group(), false);
        view.mark(List.of(row), true);
    }

    // ── Order and view ─────────────────────────────────────────

    private List<WatchSection> sections() {
        List<WatchSection> all = WatchSection.of(model.rows(), layout.shown(), WatchSection.matching(words));
        // Whoever searches wants to find a value, also one behind the first twenty.
        return automatic == null || !words.isBlank() ? all : WatchSection.first(all, automatic.limit());
    }

    private void arrange() {
        if (closed) return;
        resort.stop();
        arranged = sections();
        if (table != null) table.noted(model.rows());
        if (view != null) view.show(arranged);
        bar.show(layout.shown(), shape);
        sayWhyEmpty(arranged.isEmpty());
        foot();
        preview.refresh();
    }

    private void fold(String group, boolean folded) {
        layout.change(settings -> settings.withGroupCollapsed(group, folded));
        arrange();
    }

    private void sayWhyEmpty(boolean nothing) {
        // On an empty list of the user the empty row at the end is the only one, and says all there is to say.
        boolean said = nothing && !(loaded && list != null && list.entries().isEmpty() && adder.isVisible());
        empty.setVisible(said);
        empty.setManaged(said);
        if (!said || !loaded) return;
        if (list == null) empty.show(Icons.STAR, "Du hast noch keine Watchlist.").action("Anlegen", () -> menus.create(this::showList));
        else if (list.entries().isEmpty() && automatic != null) sayWhyEmpty(automatic);
        else if (list.entries().isEmpty()) empty.show(Icons.STAR, "Diese Watchlist ist leer.").action(null, null);
        else empty.show(Icons.SEARCH, "Kein Wert dieser Liste passt zu „" + words.strip() + "“.").action("Alle zeigen", bar::stopSearching);
    }

    private void sayWhyEmpty(SmartList filled) {
        String why = filled.nothing();
        empty.action(null, null);
        // As long as something is on its way the sentence ends in dots.
        if (!why.endsWith("…")) empty.show(ListChoice.of(filled).icon(), why);
        else if (!empty.text().equals(why)) empty.loading(why);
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
            more.add(priced ? "letzter Stand" : "Kurse nach der Anmeldung");
        }
        footer.show(list == null ? null : model.summary(), String.join(" · ", more), list == null ? null : IndexLists.origin(list));
    }

    /** The order the list on screen brings along; null while the window's own counts. */
    private UnaryOperator<WatchlistSettings> broughtOrder() {
        if (automatic == null) return null;
        return switch (automatic.order()) {
            case WINDOW -> null;
            case GIVEN -> WatchOrder.OWN::in;
            case MOVE -> WatchOrder.MOVE::in;
        };
    }

    /** In a list with an order of its own another one only lasts as long as the list is on screen. */
    private void putInOrder(UnaryOperator<WatchlistSettings> order) {
        if (layout.lent()) layout.lend(order);
        else layout.change(order);
        arrange();
    }

    private void order(WatchOrder order) {
        if (!layout.lent()) named = order;
        putInOrder(order::in);
    }

    /** Whether new prices and hints can change the order or what the search finds. */
    private boolean live() {
        QuoteColumn column = QuoteColumn.parse(layout.shown().sortColumn()).orElse(null);
        return !words.isBlank() || column != null && (column.kind() != QuoteColumn.Kind.TEXT || column.supplied() || column.personal());
    }

    @Override public void valuesChanged() {
        if (closed) return;
        foot();
        preview.refresh();
        if (live() && resort.getStatus() != Animation.Status.RUNNING) resort.playFromStart();
    }

    @Override public void noted() {
        if (closed) return;
        // Its column is there at once, while the row keeps its place until the mouse rests.
        if (table != null) table.noted(model.rows());
        valuesChanged();
    }

    @Override public void trouble(String text) {
        if (!closed && text != null && !text.isBlank()) footer.notice(text);
    }

    private void resort() {
        // Nobody should click on a value and hit the one that has just taken its place, nor write below a row that leaves.
        if (System.currentTimeMillis() - moved < CALM || notes.writing()) resort.playFromStart();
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
        body.getChildren().setAll(view.node(), empty, adder, drop.marks());
        adder.below(view.node());
        offerRow();
        dim();
        lined();
        arrange();
        view.mark(marked, true);
    }

    private void lined() {
        if (view != null) model.line(layout.now().line(), view.showsLines());
    }

    private WatchTable table() {
        if (table == null) table = new WatchTable(layout, model.supplied(), workspace, actions);
        return table;
    }

    private WatchLines lines() {
        if (lines == null) lines = new WatchLines(layout, workspace, actions);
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

    // ── Values that join the list ──────────────────────────────

    /** Why nobody can put a value on the list in the window; null when it can be done. */
    private String closedBecause() {
        if (automatic != null) return "„" + automatic.name() + "“ füllt sich selbst.";
        if (list == null) return "Es ist keine Watchlist gewählt.";
        return list.index().isPresent() ? "„" + list.name() + "“ folgt dem Index." : null;
    }

    /** The rows leave room for the empty one at the end, on every list that takes values. */
    private void offerRow() {
        boolean offered = closedBecause() == null;
        adder.setVisible(offered);
        adder.setManaged(offered);
        if (view != null) StackPane.setMargin(view.node(), new Insets(0, 0, offered ? adder.prefHeight(-1) : 0, 0));
    }

    /** What has just arrived is marked, and seen: a search that hides it is over. */
    private void showArrived(List<ListingId> entries) {
        if (closed || view == null) return;
        List<WatchRow> rows = entries.stream().map(model::row).filter(Objects::nonNull).toList();
        if (!words.isBlank() && rows.stream().noneMatch(row -> arranged.stream().anyMatch(section -> section.rows().contains(row)))) bar.endSearch();
        view.mark(rows, true);
        foot();
    }

    // ── Keys ───────────────────────────────────────────────────

    private void pressed(KeyEvent event) {
        boolean plain = !event.isShortcutDown() && !event.isControlDown() && !event.isAltDown() && !event.isShiftDown();
        boolean shortcut = event.isShortcutDown() && !event.isAltDown() && !event.isShiftDown(), typing = event.getTarget() instanceof TextInputControl;
        if (event.getCode() == KeyCode.F && shortcut) bar.startSearching("");
        else if (!typing && ManyValuesDialog.pastes(event)) pasting.clipboard();
        else if (!typing && event.getCode() == KeyCode.C && shortcut && view != null) WatchPaste.copy(view.marked());
        else if (plain && !typing && event.getCode() == KeyCode.F2 && view != null && view.marked().size() == 1) new Menus().note(view.marked().getFirst());
        else if (plain && adder.isVisible() && (event.getCode() == KeyCode.INSERT || event.getCode() == KeyCode.DOWN && belowAll())) adder.open(null);
        else return;
        event.consume();
    }

    /** From the last row the arrow key goes on to the empty one. */
    private boolean belowAll() {
        return view != null && view.node().isFocused() && view.atEnd();
    }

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
        Supplier<String> name = () -> list == null ? "Watchlist" : automatic == null ? "Watchlist " + list.name() : list.name();
        return List.of(
                ExportActions.item("Als CSV exportieren …", () -> CsvExportDialog.export(ExportActions.window(root), name.get(),
                        view == null ? 0 : view.marked().size(), this::exportTable)),
                ExportActions.item("Drucken …", () -> {
                    String title = name.get();
                    CsvTable data = exportTable(false);
                    PrintPreview.show(ExportActions.window(root), title, area -> PrintPages.table(title, data, area));
                }));
    }

    /**
     * The chosen columns in their order, those without room included, and the values in the order shown; raw values, not German
     * display text. On paper there is no box to ask, so the reasons to look at a value are written out at the end.
     */
    public CsvTable exportTable(boolean markedOnly) {
        List<WatchRow> rows = markedOnly && view != null ? view.marked() : sections().stream().flatMap(section -> section.rows().stream()).toList();
        List<QuoteColumn> columns = layout.now().visibleColumns(column -> rows.stream().anyMatch(row -> row.raw(column) != null)).stream()
                .filter(column -> column != QuoteColumn.LINE).filter(column -> !column.supplied() || model.supplied().containsKey(column)).toList();
        boolean grouped = list != null && !list.groups().isEmpty();
        List<String> headers = new ArrayList<>();
        if (grouped) headers.add("Gruppe");
        columns.forEach(column -> headers.add(column.label()));
        boolean hinted = rows.stream().anyMatch(row -> row.value().hint().isPresent());
        if (hinted) headers.add("Hinweis");
        List<List<String>> data = new ArrayList<>();
        for (WatchRow row : rows) {
            List<String> line = new ArrayList<>();
            if (grouped) line.add(row.entry().group());
            for (QuoteColumn column : columns) line.add(text(row.raw(column)));
            if (hinted) line.add(String.join(", ", row.value().hints().stream().map(WatchHint::text).toList()));
            data.add(line);
        }
        return new CsvTable(headers, data);
    }

    private static String text(Object raw) {
        if (raw instanceof NextDate next) return TableData.text(next.day());
        // Without a price to hold it against, e.g. on another venue, it says which money it is.
        if (raw instanceof WishWay way) return way.percent() == null ? way.wish().text() : TableData.text(way.wish().price());
        return TableData.text(raw);
    }

    @Override public void close() {
        notes.close();
        layout.report();
        closed = true;
        resort.stop();
        refill.stop();
        filling.close();
        offers.close();
        starred.close();
        inSight.close();
        tellShown();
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
        @Override public void list(ListChoice next) {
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

        @Override public boolean known(WatchOrder order) {
            return order.by() == null || model.rows().stream().anyMatch(row -> row.raw(order.by()) != null);
        }

        @Override public void view(View chosen) {
            layout.change(settings -> settings.withView(chosen));
            shape(root.getWidth());
            bar.show(layout.shown(), shape);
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

        @Override public SmartList automatic() {
            return automatic;
        }

        @Override public List<WatchRow> marked() {
            return view == null ? List.of() : view.marked();
        }

        @Override public boolean ownOrder() {
            WatchOrder order = automatic == null ? WatchOrder.of(layout.now()) : null;
            return order == WatchOrder.OWN || order == WatchOrder.URGENT && marked().stream().noneMatch(row -> row.raw(QuoteColumn.URGENT) != null);
        }

        @Override public void chart(WatchRow row) {
            workspace.execute(WatchWindow.chart(row));
        }

        @Override public void order(WatchRow row) {
            // The order ticket gets the value whatever chain this list has.
            InstrumentTransfer entry = WatchTransfers.of(row);
            workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, entry.instrument(), entry.listing()));
            workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
        }

        @Override public void note(WatchRow row) {
            preview.hide();
            view.see(row);
            notes.open(row, view.place(row).orElse(view.node()), false);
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

        @Override public List<Watchlist> others() {
            return list == null ? List.of() : stars.lists().own().stream().filter(each -> !each.id().equals(list.id())).toList();
        }

        /** A list that has just been made waits for its first value. */
        @Override public void show(String id) {
            showList(id);
            if (adder.isVisible() && list.id().equals(id) && list.entries().isEmpty()) adder.open(null);
        }

        @Override public void paste() {
            pasting.ask();
        }

        @Override public boolean takes() {
            return adder.isVisible();
        }

        @Override public void add(String group) {
            open(group);
            arrange();
            adder.open(group);
        }

        @Override public List<MenuItem> exports() {
            return exportOptions();
        }
    }

    /** A new, independent chart on the venue of the entry. */
    private static WorkspaceCommand chart(WatchRow row) {
        InstrumentTransfer entry = WatchTransfers.of(row);
        return WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, entry.instrument(), entry.listing());
    }

    /** What the list needs to know and do when something is dropped on it. */
    private final class Dropping implements WatchDrop.Owner {
        @Override public Watchlist list() {
            return list;
        }

        @Override public String closed() {
            return closedBecause();
        }

        @Override public List<WatchSection> sections() {
            return arranged;
        }

        @Override public WatchlistSettings settings() {
            return layout.shown();
        }

        @Override public WatchView view() {
            return view;
        }

        @Override public void fold(String group, boolean folded) {
            WatchWindow.this.fold(group, folded);
        }

        @Override public void arrived(List<ListingId> entries) {
            showArrived(entries);
        }

        @Override public void show(String id) {
            if (!closed) showList(id);
        }

        @Override public void notice(String text) {
            footer.notice(text);
        }
    }

    /** What the user types into the empty row at the end, or brings along from elsewhere. */
    private final class Adding implements WatchAdder.Owner, WatchPaste.Owner {
        @Override public Watchlist list() {
            return closedBecause() == null ? list : null;
        }

        @Override public void type(String text) {
            adder.take(text);
        }

        @Override public void notice(String text) {
            footer.notice(text);
        }

        @Override public boolean pasted(String group) {
            return pasting.intoRow(group);
        }

        @Override public void add(Instrument found, String group, Runnable done) {
            arrivals.typed(InstrumentTransfer.of(found), group, done);
        }

        @Override public void left() {
            if (view != null) view.node().requestFocus();
        }
    }

    private final class Actions implements WatchActions {
        @Override public void follow(WatchRow row, WatchHint hint) {
            if (row == null) return;
            preview.hide();
            InstrumentTransfer entry = WatchTransfers.of(row);
            openings.open(hint, workspace.pick(entry.instrument(), entry.listing(), Chart.NONE), chart(row));
        }

        @Override public void menu(WatchRow row, Node at, double screenX, double screenY) {
            preview.hide();
            (row.isHead() ? menus.ofGroup(row.group()) : menus.ofRows(view.node())).show(at, screenX, screenY);
        }

        @Override public void marked() {
            foot();
        }

        @Override public void starred(WatchRow row, Node star, boolean everyList) {
            preview.hide();
            if (everyList) stars.open(star, workspace, WatchTransfers.of(row));
            else stars.click(star, workspace, WatchTransfers.of(row));
        }

        @Override public void note(WatchRow row, Node at, boolean price) {
            preview.hide();
            notes.open(row, at, price);
        }

        @Override public void alarm(WatchRow row) {
            preview.hide();
            notes.alarm(row);
        }

        @Override public boolean alarming() {
            return desk.book().alarming();
        }

        @Override public Optional<InstrumentLoad> taken(WatchRow row) {
            if (row.isHead()) return Optional.empty();
            preview.hide();
            List<WatchRow> marked = view.marked();
            boolean own = automatic == null && list != null;
            return Optional.of(new InstrumentLoad((marked.contains(row) ? marked : List.of(row)).stream().map(WatchTransfers::of).toList(),
                    own ? list.id() : null, own && list.index().isEmpty()));
        }

        @Override public void remove() {
            if (automatic == null) edits.remove(new Menus().marked().stream().map(WatchRow::entry).toList());
            else footer.notice("„" + automatic.name() + "“ füllt sich selbst, von Hand lässt sich nichts entfernen.");
        }

        @Override public void folded(WatchRow head, boolean folded) {
            layout.change(settings -> settings.withGroupCollapsed(head.group(), folded));
            // The table has folded the group itself.
            if (view == lines) arrange();
        }

        @Override public void sorted(QuoteColumn column, boolean ascending) {
            // The table is still busy with the click that took the order away.
            if (column != null) putInOrder(settings -> settings.withSort(column.id(), ascending));
            else if (layout.lent()) Platform.runLater(() -> putInOrder(broughtOrder()));
            else Platform.runLater(() -> order(named));
        }

        @Override public void onScreen(WatchRow row) {
            model.onScreen(row);
        }

        @Override public void hovered(WatchRow row, Node at) {
            // Nothing lies over what the user is writing.
            if (notes.writing()) preview.hide();
            else preview.rest(row, at);
        }
    }
}
