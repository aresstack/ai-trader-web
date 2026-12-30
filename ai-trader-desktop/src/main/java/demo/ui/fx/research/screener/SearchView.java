package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.SearchRun;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.research.screener.SearchDesk.Request;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Searches through whole markets: which one, what it found, and the chart of the hit that is selected. Everything is
 * computed already when the window opens. A wide window shows the three beside each other, a narrow one the hits above the
 * chart and the searches as a drop-down.
 */
public final class SearchView extends BorderPane implements AutoCloseable {
    enum Mode { WIDE, MEDIUM, NARROW }

    private static final double WIDE = 940, MEDIUM = 580, LOW = 420;
    /** Room for the longest name of a ready search with its two numbers. */
    private static final double NAMES = 272;

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final SearchDesk desk;
    private final ViewMemory.Window own;
    private final MarketChoice choice;
    private final String owner = "searches-" + UUID.randomUUID();

    private final CompactComboBox<StockSearch> searches = new CompactComboBox<>();
    private final ListView<StockSearch> list = new ListView<>();
    private final ToggleIconButton bell = new ToggleIconButton(Icons.BELL, "Neue Treffer melden");
    private final IconButton edit = new IconButton(Icons.SLIDERS, "Bedingungen ansehen und ändern");
    private final IconButton create = new IconButton(Icons.PLUS, "Neue Suche");
    private final Label message = new Label();
    private final Hyperlink undo = new Hyperlink("Rückgängig");
    private final HBox strip = new HBox(8, message, undo);
    private final HitTable table;
    private final EmptyState empty = new EmptyState(Icons.FILTER, "");
    private final SearchEditor editor;
    private final StockDetail detail;
    private final VBox middle;
    private final SplitPane split = new SplitPane();
    private final SplitPlaces places;

    private final PauseTransition drafting = new PauseTransition(Duration.millis(200));
    private final PauseTransition picking = new PauseTransition(Duration.millis(250));
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final SearchDesk.Listener heard = new SearchDesk.Listener() {
        @Override public void found(String changed, SearchResult result) {
            if (changed.equals(market)) refreshLater();
        }

        @Override public void asked(Request request) {
            Platform.runLater(() -> desk.takeRequest().ifPresent(wanted -> look(wanted.market(), wanted.search() == null ? search : wanted.search())));
        }

        @Override public void searchesChanged() {
            Platform.runLater(() -> {
                if (!closed) offerSearches();
            });
        }
    };

    private volatile String market;
    private volatile String search = ReadySearches.PULLBACK.id();
    private Mode mode;
    private boolean low;
    private boolean updating;
    private boolean closed;
    /** The search in the editor; null while it is closed. */
    private StockSearch editing;
    private SearchResult drafted;
    private int drafts;
    private String counted = "";
    private Runnable undoing = () -> { };

    /** @param panelId the window it is shown in, which keeps its own market and search; null without one */
    public SearchView(DesktopContext context, FxWorkspace workspace, SearchDesk desk, ViewMemory memory, String panelId) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        own = memory.window(panelId);
        getStyleClass().addAll("market-view", "search-view");
        table = new HitTable(context);
        editor = new SearchEditor(this::industries);
        detail = new StockDetail(context, PanelKind.SCREENER, "hit", memory, null);
        choice = new MarketChoice(context, workspace, desk.stocks(), own, "search", "Markt, der durchsucht wird");
        choice.onMarket(() -> {
            if (!choice.market().equals(market)) look(choice.market(), search);
        });
        choice.onChange(this::refreshLater);

        searches.setId("search-choice");
        searches.setAccessibleText("Suche");
        searches.setTooltip(new Tooltip("Suche"));
        searches.setVisibleRowCount(20);
        searches.setLabel(one -> SearchCell.text(one, result(one)));
        searches.setCellFactory(view -> new SearchCell(this::result, null));
        searches.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(StockSearch one, boolean none) {
                super.updateItem(one, none);
                setText(none || one == null ? null : SearchCell.text(one, result(one)));
            }
        });
        searches.valueProperty().addListener((observable, before, chosen) -> {
            Confidential.mark(own(chosen), searches);
            if (!updating && chosen != null) look(market, chosen.id());
        });
        list.setId("search-list");
        list.setAccessibleText("Suchen");
        list.getStyleClass().add("search-list");
        list.setCellFactory(view -> searchCell());
        list.setMinWidth(150);
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) -> {
            if (!updating && chosen != null) look(market, chosen.id());
        });

        bell.setId("search-bell");
        bell.setOnAction(event -> {
            if (market != null) desk.ring(search, market, bell.isSelected());
        });
        edit.setId("search-edit");
        edit.setOnAction(event -> {
            if (editing != null) closeEditor();
            else edit(current(), false);
        });
        create.setId("search-new");
        create.setOnAction(event -> edit(new StockSearch(SearchBook.newId(), "", "", List.of(UsualConditions.of(Measure.PRICE)), null, true), true));
        message.getStyleClass().add("caption");
        message.setMinWidth(0);
        undo.setMinWidth(Region.USE_PREF_SIZE);
        undo.setOnAction(event -> undoing.run());
        strip.setAlignment(Pos.CENTER_LEFT);
        strip.getStyleClass().add("search-strip");
        strip.setPadding(new Insets(2, 8, 2, 8));
        tell(null, null);

        table.setPlaceholder(empty);
        table.onShown(row -> detail.show(row.market(), row.stock(), asked()));
        table.onPicked(row -> {
            picking.setOnFinished(event -> StockInstruments.select(row.stock(), workspace));
            picking.playFromStart();
        });
        table.onOpened(row -> openChart(row.stock()));
        detail.onOpened(this::openChart);

        editor.onChanged(drafting::playFromStart);
        editor.onSaved(this::save);
        editor.onDeleted(() -> delete(editing));
        editor.onCancelled(this::closeEditor);
        editor.setVisible(false);
        editor.setManaged(false);
        drafting.setOnFinished(event -> draft());

        VBox.setVgrow(table, Priority.ALWAYS);
        table.setMinHeight(80);
        middle = new VBox(editor, strip, table);
        middle.setMinWidth(200);
        split.getStyleClass().add("market-split");
        places = new SplitPlaces(split, memory);
        SplitPane.setResizableWithParent(list, false);
        setCenter(split);
        arrange(Mode.WIDE, false);
        widthProperty().addListener((observable, before, width) -> fit());
        heightProperty().addListener((observable, before, height) -> fit());

        choice.waiting(empty);
        desk.listen(heard);
        SearchDesk.Request wanted = desk.takeRequest().orElse(null);
        search = wanted != null && wanted.search() != null ? wanted.search() : own.get("search").orElse(ReadySearches.PULLBACK.id());
        offerSearches();
        choice.begin(wanted == null ? null : wanted.market());
    }

    // ── Which market, which search ──────────────────────────────

    private void offerSearches() {
        List<StockSearch> all = desk.book().all();
        updating = true;
        try {
            if (!list.getItems().equals(all)) list.getItems().setAll(all);
            if (!searches.getItems().equals(all)) searches.getItems().setAll(all);
        } finally {
            updating = false;
        }
        if (all.stream().noneMatch(one -> one.id().equals(search))) {
            search = ReadySearches.PULLBACK.id();
            look(market, search);
        }
        else select();
        refresh();
    }

    private void select() {
        updating = true;
        try {
            StockSearch one = desk.book().find(search).orElse(null);
            list.getSelectionModel().select(one);
            searches.setValue(one);
            bell.setSelected(desk.rings(market, search));
        } finally {
            updating = false;
        }
    }

    /** Shows this search in this market. */
    void look(String nextMarket, String nextSearch) {
        if (nextMarket == null) return;
        if (editing != null) closeEditor();
        boolean other = !nextMarket.equals(market);
        market = nextMarket;
        search = desk.book().find(nextSearch).isPresent() ? nextSearch : ReadySearches.PULLBACK.id();
        own.put("search", search);
        choice.choose(market);
        tell(null, null);
        select();
        if (other) table.show(List.of());
        desk.show(owner, market, search);
        refresh();
    }

    String market() {
        return market;
    }

    /** The search whose hits are shown, also one that is still being made. */
    StockSearch asked() {
        return editing != null && drafted != null ? drafted.search() : current();
    }

    private StockSearch current() {
        return desk.book().find(search).orElse(ReadySearches.PULLBACK);
    }

    private Optional<SearchResult> result(StockSearch one) {
        return desk.result(market, one.id());
    }

    // ── What is shown ───────────────────────────────────────────

    private void refreshLater() {
        if (refreshing.compareAndSet(false, true)) {
            Platform.runLater(() -> {
                refreshing.set(false);
                refresh();
            });
        }
    }

    private void refresh() {
        if (closed) return;
        MarketFacts facts = desk.stocks().facts(market).orElse(null);
        SearchResult result = editing != null ? drafted : desk.result(market, search).orElse(null);
        String now = market + desk.book().all().stream().map(one -> result(one).map(found -> found.hits().size() + "/" + found.freshHits()).orElse("-")).toList();
        if (!now.equals(counted)) {
            counted = now;
            list.refresh();
            StockSearch one = searches.getValue();
            searches.getButtonCell().updateIndex(-1);
            updating = true;
            searches.setValue(null);
            searches.setValue(one);
            updating = false;
        }
        if (result != null && facts != null) {
            List<HitTable.Row> rows = (result.hits().isEmpty() ? result.nearest() : result.hits()).stream().map(hit -> new HitTable.Row(hit, facts)).toList();
            if (undo.isManaged()) message.setText(message.getText());
            else tell(result.hits().isEmpty() && !rows.isEmpty() ? "Kein Treffer. Am nächsten dran:" : null, null);
            table.show(rows);
            HitTable.Row row = table.getSelectionModel().getSelectedItem();
            if (row == null) detail.clear();
            else if (row.stock() != detail.shown() || facts != detail.market()) detail.show(facts, row.stock(), asked());
            else detail.ask(asked());
        } else if (facts == null) {
            table.show(List.of());
            detail.clear();
        }
        if (!choice.waiting(empty)) {
            if (result == null) empty.loading("Wird gesucht …").action(null, null);
            else empty.show(Icons.FILTER, editing != null && editor.conditions().isEmpty() ? "Noch keine Bedingung." : "Kein Treffer.").action(null, null);
        }
    }

    /** @param revert takes back what the message tells; null without a way back */
    private void tell(String text, Runnable revert) {
        message.setText(text == null ? "" : text);
        undoing = revert == null ? () -> { } : revert;
        undo.setVisible(revert != null);
        undo.setManaged(revert != null);
        strip.setVisible(text != null);
        strip.setManaged(text != null);
    }

    private void openChart(StockFacts stock) {
        StockInstruments.chart(stock, workspace);
    }

    // ── Own searches ────────────────────────────────────────────

    /** Opens the editor; a ready search becomes an own one when it is saved. */
    private void edit(StockSearch from, boolean fresh) {
        tell(null, null);
        editing = from;
        drafted = null;
        editor.open(from, desk.book().isOwn(from.id()));
        editor.setVisible(true);
        editor.setManaged(true);
        if (fresh || !desk.book().isOwn(from.id())) editor.name().selectAll();
        editor.name().requestFocus();
        draft();
    }

    boolean editing() {
        return editing != null;
    }

    SearchEditor editor() {
        return editor;
    }

    private void closeEditor() {
        drafting.stop();
        editing = null;
        drafted = null;
        drafts++;
        editor.setVisible(false);
        editor.setManaged(false);
        refresh();
    }

    /** Runs the search as it stands in the editor, and every condition for itself. */
    private void draft() {
        if (editing == null) return;
        StockSearch draft = editor.draft();
        MarketFacts facts = desk.stocks().facts(market).orElse(null);
        int number = ++drafts;
        if (facts == null) return;
        work(() -> {
            SearchResult result = draft.conditions().isEmpty() ? new SearchResult(draft, facts.code(), facts.label(), facts.session(), facts.members(), 0, List.of(), List.of())
                    : SearchRun.run(draft, facts);
            List<Integer> single = new ArrayList<>();
            for (Condition condition : draft.conditions()) single.add(SearchRun.run(draft.asking(List.of(condition)), facts).hits().size());
            Platform.runLater(() -> {
                if (closed || number != drafts) return;
                drafted = result;
                editor.counts(single, result.hits().size(), facts.stocks().size());
                refresh();
            });
        });
    }

    private void save(StockSearch draft) {
        boolean own = desk.book().isOwn(draft.id());
        boolean ready = ReadySearches.find(draft.id()).isPresent();
        StockSearch kept = desk.save(ready ? new StockSearch(SearchBook.newId(), draft.name(), own ? draft.purpose() : "", draft.conditions(), draft.order(), draft.descending()) : draft, market);
        closeEditor();
        offerSearches();
        look(market, kept.id());
    }

    private void delete(StockSearch one) {
        if (!desk.book().isOwn(one.id())) return;
        String home = desk.book().market(one.id()).orElse(market);
        boolean rang = desk.rings(home, one.id());
        desk.delete(one.id());
        if (one.id().equals(search)) look(market, ReadySearches.PULLBACK.id());
        tell("„" + one.name() + "“ ist gelöscht.", () -> {
            desk.restore(one, home, rang);
            look(market, one.id());
        });
    }

    private Map<Sector, Set<String>> industries() {
        Map<Sector, Set<String>> found = new EnumMap<>(Sector.class);
        desk.stocks().facts(market).ifPresent(facts -> facts.stocks().forEach(stock -> stock.sector().ifPresent(sector -> {
            Set<String> parts = found.computeIfAbsent(sector, key -> new TreeSet<>());
            if (!stock.industry().isBlank()) parts.add(stock.industry());
        })));
        return found;
    }

    /** What can be done with a search, for its context menu and for the menu of the window. */
    List<MenuItem> actions(StockSearch one) {
        List<MenuItem> items = new ArrayList<>();
        boolean own = desk.book().isOwn(one.id());
        CheckMenuItem ring = new CheckMenuItem("Neue Treffer melden");
        ring.setSelected(desk.rings(market, one.id()));
        ring.setOnAction(event -> desk.ring(one.id(), market, ring.isSelected()));
        items.add(ring);
        MenuItem change = new MenuItem(own ? "Bearbeiten und umbenennen" : "Anpassen");
        change.setOnAction(event -> {
            if (!one.id().equals(search)) look(market, one.id());
            edit(one, false);
        });
        items.add(change);
        if (own) {
            MenuItem delete = new MenuItem("Löschen");
            delete.setOnAction(event -> delete(one));
            items.add(delete);
        }
        return items;
    }

    private boolean own(StockSearch one) {
        return one != null && desk.book().isOwn(one.id());
    }

    private SearchCell searchCell() {
        SearchCell cell = new SearchCell(this::result, one -> desk.book().own().stream().findFirst().filter(first -> first.id().equals(one.id())).isPresent());
        cell.itemProperty().addListener((observable, before, one) -> Confidential.mark(own(one), cell));
        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.setOnShowing(event -> menu.getItems().setAll(cell.getItem() == null ? List.of() : actions(cell.getItem())));
        cell.contextMenuProperty().bind(javafx.beans.binding.Bindings.when(cell.emptyProperty()).then((ContextMenu) null).otherwise(menu));
        return cell;
    }

    /** Entries for the menu of the window. */
    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(actions(current()));
        items.add(table.columns().menu());
        return items;
    }

    // ── Room ────────────────────────────────────────────────────

    private void fit() {
        double width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        Mode next = width >= WIDE ? Mode.WIDE : width >= MEDIUM ? Mode.MEDIUM : Mode.NARROW;
        boolean tight = next == Mode.NARROW && height < LOW;
        if (next != mode || tight != low) arrange(next, tight);
        else places.resized();
    }

    private void arrange(Mode next, boolean tight) {
        mode = next;
        low = tight;
        // A control stands in one place only: out of the old bar first.
        for (Node node : List.of(choice.box(), searches, bell, edit, create, choice.standing())) {
            if (node.getParent() instanceof javafx.scene.layout.Pane parent) parent.getChildren().remove(node);
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        FitRow bar = new FitRow(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getChildren().add(choice.box());
        if (next == Mode.MEDIUM) bar.getChildren().add(searches);
        HBox icons = new HBox(2, bell, edit, create);
        icons.setAlignment(Pos.CENTER_LEFT);
        icons.setMinWidth(Region.USE_PREF_SIZE);
        if (next == Mode.NARROW) bar.getChildren().addAll(gap, bar.givesWay(choice.standing(), 6), icons);
        else bar.getChildren().addAll(icons, gap, bar.givesWay(choice.standing(), 6));
        VBox top = new VBox(4, bar);
        top.getStyleClass().add("market-bar");
        top.setPadding(new Insets(4, 6, 4, 6));
        if (next == Mode.NARROW) {
            HBox second = new HBox(searches);
            HBox.setHgrow(searches, Priority.ALWAYS);
            searches.setMaxWidth(Double.MAX_VALUE);
            searches.setMinWidth(0);
            top.getChildren().add(second);
        } else {
            HBox.setHgrow(searches, Priority.NEVER);
            searches.setMaxWidth(Region.USE_PREF_SIZE);
            searches.setMinWidth(Region.USE_PREF_SIZE);
        }
        setTop(top);
        split.getItems().clear();
        split.setOrientation(next == Mode.NARROW ? Orientation.VERTICAL : Orientation.HORIZONTAL);
        switch (next) {
            case WIDE -> split.getItems().setAll(list, middle, detail);
            case MEDIUM -> split.getItems().setAll(middle, detail);
            case NARROW -> {
                if (tight) split.getItems().setAll(middle);
                else split.getItems().setAll(middle, detail);
            }
        }
        places.arranged(next.name().toLowerCase(Locale.ROOT), this::usual);
    }

    /** The list gets what its names need, the hits what their usual columns need, the chart all the rest. */
    private double[] usual() {
        return switch (mode) {
            case WIDE -> {
                double all = Math.max(getWidth(), WIDE), left = NAMES / all;
                yield new double[] {left, left + Math.max(0.36, Math.min(0.42, 560 / all))};
            }
            case MEDIUM -> new double[] {0.56};
            case NARROW -> low ? new double[0] : new double[] {0.56};
        };
    }

    // ── For the window around it, and tests ─────────────────────

    HitTable table() {
        return table;
    }

    StockDetail detail() {
        return detail;
    }

    ListView<StockSearch> list() {
        return list;
    }

    CompactComboBox<StockMarkets.Market> markets() {
        return choice.box();
    }

    CompactComboBox<StockSearch> searches() {
        return searches;
    }

    Mode mode() {
        return mode;
    }

    boolean loading() {
        MarketFacts facts = desk.stocks().facts(market).orElse(null);
        return market == null || facts == null || desk.result(market, search).isEmpty();
    }

    private void work(Runnable task) {
        try {
            context.worker().execute(task);
        } catch (RejectedExecutionException ending) {
            // The program ends.
        }
    }

    @Override public void close() {
        closed = true;
        drafting.stop();
        picking.stop();
        desk.forget(heard);
        desk.hide(owner);
        choice.close();
        detail.close();
    }
}
