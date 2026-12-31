package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.BranchMeasure;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.OverviewScope;
import com.aresstack.aitrader.application.indexes.BranchBoard;
import com.aresstack.aitrader.application.indexes.BranchBoard.Home;
import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.application.indexes.IndexBoard;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.informer.IndexWatchlistSupport;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.research.indexes.IndexDesk.Branches;
import demo.ui.fx.research.screener.FocusedShare;
import demo.ui.fx.research.screener.SplitPlaces;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * The indexes of the world with their prices below the names of their countries, or the lines of business of one place, each
 * with the course of its index or one computed from its companies ({@link BranchTable}); and with the selected row the
 * companies in it, the winners of the day first. Opening it is enough: the lists come with the program and renew themselves
 * ({@link IndexAutoUpdate}), the stored days give every row a price at once and the running one follows.
 *
 * <p>Region, country and line of business, and an index the user picks, hold for the windows linked with this one, and
 * what is chosen in one of those holds here ({@link OverviewScope}); the text is the window's own.
 */
public final class IndexesView extends BorderPane implements AutoCloseable {
    /** What the list shows. */
    public enum Show {
        PLACES("Nach Region"), SECTORS("Nach Branche"), COMPANIES("Unternehmen");

        private final String label;

        Show(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** From this width on the choices stand in the bar, and the companies beside the indexes instead of below. */
    private static final double INLINE = 760, BESIDE = 600;
    /** The prices of so many companies run even while they are not all in view, so that the winners come first. */
    private static final int RUNNING = 50;
    /** The lists are put in order anew with each of the first looks at the prices, then now and then. */
    private static final int FIRST_LOOKS = 5;
    private static final long NOW_AND_THEN = TimeUnit.SECONDS.toNanos(25);
    private static final String ALL = "";
    /** Under these names a window keeps what it shows. */
    private static final String SHOWN = "index-show", LINE = "index-line", RANGE = "index-range", SELECTED = "-selected", OPEN = "-open";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN).withZone(ZoneId.of("Europe/Berlin"));

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IndexDesk desk;
    private final IndexAutoUpdate updates;
    private final ViewMemory.Window own;
    private final String owner = "indexes-" + UUID.randomUUID();

    private final ChoiceMenu<Show> show = new ChoiceMenu<>("Ansicht");
    private final Map<LineSpan, RadioMenuItem> spans = new EnumMap<>(LineSpan.class);
    private final SearchField search = new SearchField("");
    private final ToggleIconButton narrow = new ToggleIconButton(Icons.FILTER, "Nach Region, Land und Branche filtern");
    private final CompactComboBox<String> regions = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Regionen" : value);
    private final CompactComboBox<String> countries = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Länder" : value);
    private final CompactComboBox<String> sectors = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Branchen" : value);
    private final Button reset = new Button("Zurücksetzen");
    private final FlowPane choices = new FlowPane(4, 4);
    private final Button login = new Button(Offline.LOGIN);
    private final HBox offline = new HBox(6, new Label("Noch keine Kurse"), login);

    private final IndexTable table;
    private final BranchTable branches;
    private final ShareTable companies;
    private final IndexDetail detail;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, ""), nowhere = new EmptyState(Icons.SEARCH, ""), nobody = new EmptyState(Icons.SEARCH, "");
    private final SplitPane split = new SplitPane();
    private final SplitPlaces places;
    private final ProgressBar progress = new ProgressBar();
    private final FirstLoad first;
    private final StackPane left = new StackPane(), centre = new StackPane();
    private final LivePrices live;
    private final FocusedShare focus;
    private final Subscription updateEvents;
    private final PauseTransition gather = new PauseTransition(Duration.millis(200)), settled = new PauseTransition(Duration.millis(150));
    private final AtomicBoolean telling = new AtomicBoolean();
    private final AtomicReference<Wish> asked = new AtomicReference<>();
    private final Object asking = new Object();
    /** The place whose companies are read for this window; guarded by {@link #asking}. */
    private Home read;
    private final Runnable heard = this::refreshLater;
    private final ChangeListener<ConnectionController.State> connected = (observable, before, now) -> Platform.runLater(this::refresh);

    private final Map<String, ShareRow> shares = new HashMap<>();
    private MarketMap market = MarketMap.empty();
    private Filter filter = Filter.ALL;
    /** What the windows linked with this one are narrowed to, as far as this one has heard or was told by the user. */
    private MarketScope scope = MarketScope.ALL;
    private final ObservableMap<MarketScope.Part, String> gaps = FXCollections.observableMap(new EnumMap<>(MarketScope.Part.class));
    private Show shown = Show.PLACES;
    /** The list that is shown, or was before the companies: that of the lines of business gives way to all indexes when somebody looks for one. */
    private LineTable current;
    /** Where the lines of business are measured. */
    private Home home;
    /** The row somebody asked for in a list, until it is there. */
    private final Map<LineTable, String> wanted = new IdentityHashMap<>();
    /** The index or the line of business whose companies stand in the window. */
    private String detailed;
    private Boolean beside, inline;
    /** Whether the user has asked for new lists, or for a watchlist of an index, and it is not there yet. */
    private boolean renewing, making;
    private boolean updating, listing, closed;
    private int looks;
    private long arranged;

    /** What has to be read for what is shown now; without a place or a row the part is null. */
    private record Wish(Home place, IndexEntry index, String branch) {
    }

    /** @param panelId the window it is shown in, which keeps its own choices; null without one */
    public IndexesView(DesktopContext context, FxWorkspace workspace, String panelId) {
        this.context = context;
        this.workspace = workspace;
        desk = IndexDesk.of(context);
        updates = desk.updates();
        ViewMemory memory = Optional.ofNullable(context.research()).flatMap(services -> services.find(ViewMemory.class)).orElseGet(() -> new ViewMemory(null, context.worker()));
        own = memory.window(panelId);
        getStyleClass().addAll("market-view", "indexes-view");
        IndexRows rows = new IndexRows();
        table = new IndexTable(context, desk.clock(), rows);
        branches = new BranchTable(context, desk.clock(), rows);
        current = table;
        companies = ShareTable.companies(context, desk.clock());
        detail = new IndexDetail(context, desk.clock());
        first = new FirstLoad(() -> {
            if (updates != null) updates.refreshNow(null);
        });

        for (Show one : Show.values()) show.add(one, one.label());
        spans();
        show.setId("index-show");
        show.setAccessibleText("Ansicht");
        show.setOnChosen(this::show);
        search.setId("market-search");
        search.textField().setAccessibleText("Suchen");
        search.textField().setTooltip(new Tooltip("Index, Land, Branche oder Unternehmen"));
        search.setMinWidth(70);
        search.textProperty().addListener((observable, before, text) -> filter(filter.withText(text)));
        search.textField().addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) (shown == Show.COMPANIES ? companies : current).requestFocus();
        });
        narrow.setId("index-filters");
        narrow.setOnAction(event -> {
            // Switched off, the choices are off: nothing that cannot be seen hides an index.
            if (!narrow.isSelected() && narrowed()) choose(Filter.ALL.withText(filter.text()));
            choices(narrow.isSelected());
        });
        chooser(regions, "market-region", "Region");
        chooser(countries, "market-country", "Land");
        chooser(sectors, "market-sector", "Branche");
        countries.setTooltip(new Tooltip("Land, bei Unternehmen das ihres Sitzes"));
        regions.valueProperty().addListener((observable, before, value) -> {
            if (updating) return;
            Filter next = filter.withRegion(value);
            if (next.country() != null && !market.countries(next.region()).contains(next.country())) next = next.withCountry(null);
            choose(next);
        });
        countries.valueProperty().addListener((observable, before, value) -> {
            if (!updating) choose(filter.withCountry(value));
        });
        sectors.valueProperty().addListener((observable, before, value) -> {
            if (!updating) choose(filter.withSector(value));
        });
        reset.getStyleClass().add("link-button");
        reset.setId("market-reset");
        reset.setMinWidth(USE_PREF_SIZE);
        reset.setOnAction(event -> choose(Filter.ALL.withText(filter.text())));
        choices.setAlignment(Pos.CENTER_LEFT);

        login.getStyleClass().add("link-button");
        login.setId("index-login");
        login.setTooltip(new Tooltip("Kurse und Veränderungen kommen von comdirect."));
        login.setOnAction(event -> context.connection().connect());
        offline.setAlignment(Pos.CENTER_LEFT);
        offline.setPadding(new Insets(1, 6, 1, 8));
        offline.getStyleClass().add("index-offline");

        table.setPlaceholder(empty);
        branches.setPlaceholder(nowhere);
        for (LineTable list : lists()) {
            list.setMinSize(140, 80);
            list.onShown(row -> {
                looks = 0;
                detail();
                settled.playFromStart();
            });
            list.onMarked(row -> {
                wanted.remove(list);
                own.keep(list.getId() + SELECTED, row.isin());
            });
            list.onOwnChart(this::ownChart);
            list.onFolded(() -> {
                own.put(list.getId() + OPEN, list.open().isEmpty() ? null : String.join("|", list.open()));
                moved();
            });
        }
        // An index is an instrument to a chart and its companies to a list.
        ListPick.in(table, workspace, LineTable::transfer).does((line, chart) -> {
            if (!(line instanceof Line.Entry entry)) return;
            choose(filter.withPlace(entry.index().entry().place()));
            pick(entry.index(), chart);
        }).also(line -> line instanceof Line.Entry entry && filter.index().filter(place -> place.index().equalsIgnoreCase(entry.index().isin())).isPresent());
        // A line of business is one to every list as well, and its index an instrument to a chart. A computed line is none.
        ListPick.in(branches, workspace, LineTable::transfer).does((line, chart) -> {
            if (line instanceof Line.Business business) choose(filter.withSector(business.branch().name()));
            if (LineTable.transfer(line) != null) pick(line.row(), chart);
        }).everyRow().by(line -> line.row() == null ? line : line.row().isin()).prefer(line -> line instanceof Line.Business)
                .also(line -> line instanceof Line.Business business && business.branch().name().equals(line()));
        companies.setPlaceholder(nobody);
        for (ShareTable list : List.of(companies, detail.table())) {
            ListPick.in(list, workspace, ShareRow::transfer).by(Quoted::isin);
            list.onOwnChart(this::ownChart);
        }
        detail.range().setOnChosen(range -> {
            own.put(RANGE, range.name());
            detail.chart().range(range);
        });
        detail.star().setId("index-star");
        detail.star().setOnAction(event -> {
            if (detail.shown() instanceof IndexRow index) watchlist(index.entry());
        });
        settled.setOnFinished(event -> fetch());
        gather.setOnFinished(event -> {
            telling.set(false);
            refresh();
        });
        // Whatever comes into view wants its price.
        addEventFilter(ScrollEvent.SCROLL, event -> moved());
        addEventFilter(MouseEvent.MOUSE_RELEASED, event -> moved());
        addEventFilter(KeyEvent.KEY_RELEASED, event -> moved());

        left.getChildren().addAll(table, branches);
        left.setMinSize(140, 80);
        turn(table);
        split.getStyleClass().add("market-split");
        places = new SplitPlaces(split, memory);
        progress.getStyleClass().add("index-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setMouseTransparent(true);
        StackPane.setAlignment(progress, Pos.TOP_LEFT);
        centre.getChildren().addAll(split, companies, progress, first);
        setCenter(centre);

        restore();
        arrange(true, true);
        widthProperty().addListener((observable, before, width) -> fit());
        heightProperty().addListener((observable, before, height) -> places.resized());
        live = new LivePrices(context, owner, this, this::running, this::arrived);
        focus = new FocusedShare(context, workspace, this::follow);
        if (context.connection() != null) context.connection().stateProperty().addListener(connected);
        desk.listen(heard);
        desk.show(owner);
        updateEvents = updates == null ? () -> { } : updates.observe(status -> Platform.runLater(() -> updated(status)));
        if (updates != null) updates.ensureCatalog();
        refresh();
        follow(focus.isin());
    }

    private void chooser(CompactComboBox<String> box, String id, String name) {
        box.setId(id);
        box.setAccessibleText(name);
        box.setTooltip(new Tooltip(name));
        box.setMinWidth(USE_PREF_SIZE);
    }

    /** Below the views stands how far back the small lines go, as in the menu of the watchlist. */
    private void spans() {
        ToggleGroup one = new ToggleGroup();
        for (LineSpan span : LineSpan.values()) {
            RadioMenuItem item = new RadioMenuItem(span.label());
            item.setToggleGroup(one);
            item.setOnAction(event -> {
                own.put(LINE, span.name());
                span(span);
            });
            spans.put(span, item);
        }
        show.commands(List.copyOf(spans.values()));
    }

    private void span(LineSpan span) {
        spans.get(span).setSelected(true);
        for (LineTable list : lists()) list.span(span);
        for (ShareTable list : List.of(companies, detail.table())) list.span(span);
    }

    /** What the window showed last. */
    private void restore() {
        shown = own.get(SHOWN).flatMap(name -> value(Show.values(), name)).orElse(Show.PLACES);
        show.setWanted(shown);
        for (LineTable list : lists()) {
            own.own(list.getId() + SELECTED).ifPresent(row -> wanted.put(list, row));
            own.get(list.getId() + OPEN).ifPresent(names -> list.open(Set.of(names.split("\\|"))));
        }
        span(own.get(LINE).flatMap(name -> value(LineSpan.values(), name)).orElse(LineSpan.MONTHS));
        Range range = own.get(RANGE).flatMap(name -> value(Range.values(), name)).orElse(Range.HALF);
        detail.range().setWanted(range);
        detail.chart().range(range);
    }

    private static <T extends Enum<T>> Optional<T> value(T[] values, String name) {
        for (T value : values) if (value.name().equals(name)) return Optional.of(value);
        return Optional.empty();
    }

    // ── What the user chooses ───────────────────────────────────

    void show(Show next) {
        shown = next;
        show.setWanted(next);
        own.put(SHOWN, next.name());
        // While somebody looked for a word the row chosen last may have been out of the list.
        for (LineTable list : lists()) own.own(list.getId() + SELECTED).ifPresent(row -> wanted.putIfAbsent(list, row));
        list();
        behindCompanies();
        settled.playFromStart();
    }

    private List<LineTable> lists() {
        return List.of(table, branches);
    }

    private void filter(Filter next) {
        if (next.equals(filter)) return;
        take(next);
        offer();
        list();
        if (shown != Show.COMPANIES) current.reveal();
        behindCompanies();
        // A region or a country needs to know where the indexes of single lines of business belong: their companies tell.
        if (updates != null && (filter.region() != null || filter.country() != null || filter.area().isPresent())) {
            List<String> unplaced = market.unplaced().stream().map(entry -> entry.index().isin()).toList();
            if (!unplaced.isEmpty()) work(() -> updates.ensureMembers(unplaced));
        }
    }

    /** What the lists are narrowed to from now on; a line of business chosen anew is the selected one among all others. */
    private void take(Filter next) {
        String before = line();
        filter = next;
        if (line() != null && !line().equals(before)) wanted.put(branches, BranchRow.key(line()));
    }

    /** The chosen line of business as the list has it: of what another window chose by a name unknown here the first it is made of. */
    private String line() {
        if (filter.sector() != null) return filter.sector();
        return filter.more().branch() == null ? null : BranchGuide.bundled().within(filter.more().branch()).stream().findFirst().orElse(null);
    }

    /** The user chose something here: it is shown at once and holds for the windows linked with this one. */
    private void choose(Filter next) {
        MarketScope before = OverviewScope.of(filter), chosen = OverviewScope.of(next);
        filter(next);
        // Kept here at once: new data can arrive before the workspace answers, and are shown for what was chosen last.
        if (!Objects.equals(before.place(), chosen.place())) {
            scope = scope.withPlace(chosen.place());
            if (workspace != null) workspace.showPlace(chosen.place());
        }
        if (!Objects.equals(before.branch(), chosen.branch())) {
            scope = scope.withBranch(chosen.branch());
            if (workspace != null) workspace.showBranch(chosen.branch());
        }
    }

    /**
     * What the windows linked with this one are narrowed to now. Only what is new changes the choice here, so a region
     * the user chose stays when another window chooses a line of business.
     */
    public void show(MarketScope next) {
        MarketScope before = scope;
        scope = next;
        OverviewScope words = new OverviewScope(market);
        Filter now = filter;
        if (!Objects.equals(before.place(), next.place())) now = words.show(now, next.place());
        if (!Objects.equals(before.branch(), next.branch())) now = words.show(now, next.branch());
        sayWhatIsMissing(words);
        filter(now);
        filter.index().ifPresent(place -> look(place.index()));
    }

    /** What the overview cannot be narrowed to as things stand, each with the reason. */
    public ObservableMap<MarketScope.Part, String> gaps() {
        return gaps;
    }

    private void sayWhatIsMissing(OverviewScope words) {
        Map<MarketScope.Part, String> missing = words.gaps(scope);
        gaps.keySet().retainAll(missing.keySet());
        gaps.putAll(missing);
    }

    /** Whether a region, a country or a line of business leaves indexes out; one whose companies are meant does not. */
    private boolean narrowed() {
        return filter.region() != null || filter.country() != null || filter.sector() != null || filter.area().isPresent() || filter.more().branch() != null;
    }

    /** The choices there are, with what is chosen. */
    private void offer() {
        updating = true;
        try {
            offer(regions, market.regions(), filter.area().map(MarketScope.Place::name).orElse(filter.region()));
            offer(countries, market.countries(filter), filter.country());
            offer(sectors, market.sectors(), filter.more().branch() == null ? filter.sector() : filter.more().branch().name());
            if (!search.getText().strip().equals(filter.text() == null ? "" : filter.text())) search.setText(filter.text() == null ? "" : filter.text());
        } finally {
            updating = false;
        }
        boolean on = narrowed();
        reset.setVisible(on);
        reset.setManaged(on);
        divide();
        if (on) choices(true);
    }

    /** @param selected stands at the end of the list where another window chose what has no name here */
    private static void offer(CompactComboBox<String> box, List<String> values, String selected) {
        List<String> items = new ArrayList<>();
        items.add(ALL);
        items.addAll(values);
        if (selected != null && !values.contains(selected)) items.add(selected);
        if (!box.getItems().equals(items)) box.getItems().setAll(items);
        box.setValue(selected == null ? ALL : selected);
    }

    /** In a narrow window the choices have a line of their own, which is there on request and while they leave something out. */
    private void choices(boolean on) {
        narrow.setSelected(on);
        boolean line = on && Boolean.FALSE.equals(inline);
        choices.setVisible(line);
        choices.setManaged(line);
    }

    // ── What is shown ───────────────────────────────────────────

    private void refreshLater() {
        if (telling.compareAndSet(false, true)) Platform.runLater(gather::playFromStart);
    }

    private void refresh() {
        if (closed) return;
        MarketMap next = desk.map();
        if (next != market) {
            market = next;
            // Which countries and lines of business there are, only the data tells.
            OverviewScope words = new OverviewScope(market);
            take(words.show(words.show(filter, scope.place()), scope.branch()));
            sayWhatIsMissing(words);
            offer();
            behindCompanies();
        }
        list();
        stand();
    }

    private void list() {
        if (closed || listing) return;
        listing = true;
        try {
            boolean none = market.isEmpty(), firms = shown == Show.COMPANIES;
            first.setVisible(none);
            if (none) first.show(updates == null ? null : updates.status());
            companies.setVisible(!none && firms);
            split.setVisible(!none && !firms);
            if (none) return;
            if (firms) firms();
            else if (shown != Show.SECTORS || !business()) indexes();
        } finally {
            listing = false;
        }
    }

    private void turn(LineTable next) {
        current = next;
        for (LineTable list : lists()) list.setVisible(list == next);
    }

    private void indexes() {
        turn(table);
        List<IndexEntry> found = market.indexes(filter);
        table.show(IndexBoard.of(found, IndexGuide.bundled()), filter.text() != null || narrowed(), desk.prices().orElse(null));
        arrive(table);
        if (found.isEmpty()) {
            int firms = market.companies(filter).size();
            boolean named = filter.text() != null, line = !named && line() != null;
            if (firms == 0) nothing(empty, "Kein Index gefunden.");
            else empty.show(Icons.SEARCH, (named ? "Kein Index heißt so" : line ? "Kein Index steht hier für diese Branche" : "Hier gibt es keinen Index") + ", aber " + (firms == 1 ? "ein" : number(firms)) + " Unternehmen.")
                    .action("Zeigen", () -> show(line ? Show.SECTORS : Show.COMPANIES));
        }
        detail();
    }

    /**
     * The lines of business of the chosen place.
     *
     * @return false when somebody looks for a word that none of them has: then it is looked for among all indexes
     */
    private boolean business() {
        Home place = desk.home(filter);
        Branches known = desk.branches(filter).orElse(null);
        List<BranchMeasure> found = known == null ? List.of() : known.measures();
        String text = filter.text();
        if (text != null && known != null) {
            found = found.stream().filter(measure -> BranchGuide.bundled().called(measure.shelf().name(), text)).toList();
            if (found.isEmpty()) return false;
        }
        turn(branches);
        if (!place.equals(home)) {
            home = place;
            settled.playFromStart();
        }
        boolean reading = desk.progress().filter(IndexesView::reading).isPresent() || desk.progress(home).filter(IndexesView::reading).isPresent();
        branches.show(home.name(), why(), known == null ? "" : unknown(known.board()), found, text != null, reading, desk.prices().orElse(null));
        arrive(branches);
        if (known == null) nowhere.loading("Die Branchen werden zusammengestellt …").action(null, null);
        else nothing(nowhere, "Hier gibt es weder einen Index noch ein Unternehmen.");
        detail();
        return true;
    }

    /** Why the lines of business are measured at this place and at no other. */
    private String why() {
        String chosen = filter.country() != null ? filter.country() : filter.area().map(MarketScope.Place::name).orElse(filter.region());
        if (home.name().equals(chosen) || filter.index().isPresent()) return "Alle Zahlen dieser Liste gelten für „" + home.name() + "“.";
        return home.countries().contains("US") ? "Alle Zahlen dieser Liste kommen aus den USA, dort sind die meisten Unternehmen. Ein anderes Land oder eine Region steht oben zur Wahl."
                : "Für „" + chosen + "“ allein hat comdirect keine Branchenindizes. Die Zahlen gelten für „" + home.name() + "“.";
    }

    /** Of many companies far away nobody has told the program what they do; empty where nearly all are known. */
    private static String unknown(BranchBoard board) {
        return board.unknown() * 20 < board.priced() || board.unknown() == 0 ? ""
                : "Von " + number(board.unknown()) + " der " + number(board.priced()) + " Unternehmen dort ist die Branche nicht bekannt. Sie fehlen in dieser Liste.";
    }

    /** The row somebody has asked for is selected as soon as the list has it. */
    private void arrive(LineTable list) {
        String row = wanted.get(list);
        if (row != null && list.select(row)) wanted.remove(list);
    }

    private void firms() {
        List<Company> found = desk.companies(filter);
        Map<String, StockFacts> known = desk.known();
        companies.show(found.stream().map(company -> row(company, known.get(company.isin()))).toList());
        if (!found.isEmpty()) return;
        boolean reading = updates != null && !market.withoutMembers(filter).isEmpty() && updates.status().loading();
        if (reading) nobody.loading("Die Listen werden gelesen …").action(null, null);
        else nothing(nobody, "Kein Unternehmen gefunden.");
    }

    private void nothing(EmptyState place, String text) {
        if (narrowed()) place.show(Icons.FILTER, text).action("Zurücksetzen", () -> choose(Filter.ALL.withText(filter.text())));
        else place.show(Icons.SEARCH, text).action(null, null);
    }

    /** A company is the same row wherever it stands, so its price is known in every list at once. */
    private ShareRow row(Company company, StockFacts facts) {
        ShareRow row = shares.computeIfAbsent(company.isin(), isin -> new ShareRow(company, desk.name(company), () -> desk.home(company)));
        row.company(company);
        row.stored(facts);
        return row;
    }

    /** The selected index or line of business with its companies. */
    private void detail() {
        Quoted row = current.selected().orElse(null);
        if (row instanceof IndexRow index) detail(index);
        else if (row instanceof BranchRow branch) detail(branch);
        else {
            detailed = null;
            detail.clear();
        }
    }

    private void detail(BranchRow branch) {
        MarketFacts prices = desk.prices(home, branch.name()).orElse(null);
        Map<String, StockFacts> known = prices == null ? desk.known() : Map.of();
        List<ShareRow> rows = branch.shelf().companies().stream()
                .map(company -> row(company, prices == null ? known.get(company.isin()) : prices.find(company.isin()).orElse(null))).toList();
        if (rows.isEmpty()) detail.empty().show(Icons.SEARCH, "Hier kennt das Programm kein Unternehmen dieser Branche.").action(null, null);
        boolean other = !branch.isin().equals(detailed);
        detailed = branch.isin();
        detail.show(branch, rows);
        if (other) moved();
    }

    private void detail(IndexRow index) {
        IndexEntry entry = index.entry();
        MarketFacts prices = desk.prices(entry).orElse(null);
        Map<String, StockFacts> known = prices == null ? desk.known() : Map.of();
        // By their numbers: two companies are compared with all their indexes otherwise, and those with all their companies.
        Map<String, ShareRow> members = new LinkedHashMap<>();
        for (IndexMember member : entry.members().map(IndexComposition::members).orElse(List.of())) {
            market.company(member.isin()).ifPresent(company -> members.computeIfAbsent(company.isin(),
                    isin -> row(company, prices == null ? known.get(isin) : prices.find(isin).orElse(null))));
        }
        List<ShareRow> rows = List.copyOf(members.values());
        boolean pending = updates != null && updates.pending(index.isin());
        String about = rows.isEmpty() && pending ? "Die Werte dieses Index werden gerade gelesen." : listed(entry.composition());
        if (rows.isEmpty()) {
            if (pending) detail.empty().loading("Die Werte werden gelesen …").action(null, null);
            else detail.empty().show(Icons.LINE_CHART, about).action("Chart", () -> pick(index, Chart.IN_FRONT));
        }
        boolean other = !index.isin().equals(detailed);
        detailed = index.isin();
        detail.show(index, rows, about);
        detail.listable(making ? "Die Liste entsteht gerade." : rows.isEmpty() ? about : online() ? "" : Offline.NEEDED);
        if (other) moved();
    }

    /** What the program knows about the companies in an index, in a sentence. */
    static String listed(IndexComposition list) {
        if (list == null) return "Die Werte dieses Index sind noch nicht gelesen.";
        int known = list.members().size();
        if (known == 0) {
            return list.status() == IndexComposition.Status.ERROR ? "Die Werte dieses Index waren zuletzt nicht zu lesen. Das Programm versucht es von selbst wieder."
                    : "comdirect nennt die Werte dieses Index nicht.";
        }
        String day = "Stand " + DAY.format(list.collectedAt());
        if (list.fragment()) return "comdirect nennt nur " + known + " der " + number(list.expectedCount()) + " Werte, " + day + ".";
        if (list.expectedCount() != null && known < list.expectedCount()) return number(known) + " Werte, " + day + ". comdirect zählt " + number(list.expectedCount()) + ".";
        return number(known) + " Werte, " + day + ".";
    }

    private static String number(int count) {
        return String.format(Locale.GERMANY, "%,d", count);
    }

    /** A thin line while prices are read, and a way to them where nobody has logged in yet. */
    private void stand() {
        Quoted row = current.selected().orElse(null);
        HistoryKeeper.Progress read = Stream.of(desk.progress(), current == branches && home != null ? desk.progress(home) : Optional.<HistoryKeeper.Progress>empty(),
                        row instanceof IndexRow index ? desk.progress(index.entry()) : row instanceof BranchRow branch ? desk.progress(home, branch.name()) : Optional.<HistoryKeeper.Progress>empty())
                .flatMap(Optional::stream).filter(IndexesView::reading).findFirst().orElse(null);
        IndexAutoUpdate.Status lists = renewing && updates != null ? updates.status() : IndexAutoUpdate.Status.IDLE;
        progress.setVisible(!market.isEmpty() && (read != null || lists.loading()));
        if (progress.isVisible()) progress.setProgress(lists.loading() ? lists.progress() < 0 ? ProgressBar.INDETERMINATE_PROGRESS : lists.progress() : read.share());
        boolean strange = !market.isEmpty() && context.connection() != null && context.connection().state() == ConnectionController.State.DISCONNECTED
                && desk.known().isEmpty();
        offline.setVisible(strange);
        offline.setManaged(strange);
    }

    private static boolean reading(HistoryKeeper.Progress progress) {
        return progress.state() == HistoryKeeper.State.LOADING && progress.share() < 0.97;
    }

    private boolean online() {
        return context.connection() != null && !Offline.is(context.connection());
    }

    // ── What has to be fetched for it ───────────────────────────

    /** The companies of the place and of the selected row and their days; whoever walks through the list only asks for the row he stops at. */
    private void fetch() {
        Quoted row = current.selected().orElse(null);
        asked.set(new Wish(shown == Show.SECTORS ? home : null, row instanceof IndexRow index ? index.entry() : null, row instanceof BranchRow branch ? branch.name() : null));
        work(() -> {
            // One after the other, so that the newest wish is the last one heard.
            synchronized (asking) {
                Wish now = asked.getAndSet(null);
                if (now == null || closed) return;
                if (!Objects.equals(read, now.place())) desk.show(owner, now.place());
                read = now.place();
                if (now.branch() != null && now.place() != null) desk.show(owner, now.place(), now.branch());
                if (now.index() == null) return;
                desk.show(owner, now.index());
                if (updates != null) updates.ensureMembers(now.index().index().isin());
            }
        });
    }

    /** The companies of the world are those of all indexes: what is missing or old is read, behind anything somebody looks at. */
    private void behindCompanies() {
        if (shown != Show.COMPANIES || market.isEmpty()) return;
        work(desk::showAll);
        if (updates == null) return;
        List<String> isins = market.behindCompanies(filter).stream().map(entry -> entry.index().isin()).toList();
        work(() -> updates.ensureMembers(isins));
    }

    private void work(Runnable task) {
        try {
            context.worker().execute(task);
        } catch (RejectedExecutionException ending) {
            // The program is closing.
        }
    }

    private void updated(IndexAutoUpdate.Status status) {
        if (closed) return;
        if (renewing && !status.loading()) {
            renewing = false;
            if (status.phase() == IndexAutoUpdate.Phase.FAILED) tell("Die Listen der Werte sind nicht erneuert", status.message());
        }
        if (market.isEmpty()) first.show(status);
        else if (shown != Show.COMPANIES) detail();
        stand();
    }

    // ── Running prices ──────────────────────────────────────────

    /** Other rows are in view now. */
    private void moved() {
        // Not yet there while the window is put together.
        if (live != null) live.soon();
    }

    /** The rows whose prices should run. */
    private Collection<Quoted> running() {
        Set<Quoted> rows = new LinkedHashSet<>();
        if (market.isEmpty()) return rows;
        if (shown == Show.COMPANIES) {
            rows.addAll(companies.visible());
            return rows;
        }
        Stream.concat(current.visible().stream(), current.selected().stream()).map(row -> row instanceof BranchRow branch ? branch.index() : row).filter(Objects::nonNull).forEach(rows::add);
        List<ShareRow> all = detail.table().all();
        rows.addAll(all.size() <= RUNNING ? all : detail.table().visible());
        return rows;
    }

    private void arrived() {
        current.arrived();
        detail.breadth().show(detail.table().all());
        long now = System.nanoTime();
        if (++looks > FIRST_LOOKS && now - arranged < NOW_AND_THEN) return;
        arranged = now;
        // Nothing moves away under the mouse.
        if (shown == Show.COMPANIES) {
            if (!companies.isHover()) companies.arrange();
            return;
        }
        if (!detail.table().isHover()) detail.table().arrange();
        if (current.sorted() && !current.isHover()) current.arrange();
    }

    // ── What the user picks ─────────────────────────────────────

    private void pick(Quoted row, Chart chart) {
        if (workspace == null) return;
        InstrumentTransfer transfer = row.transfer();
        if (transfer.resolved()) workspace.pick(transfer.instrument(), transfer.listing(), chart);
        else workspace.pick(transfer.instrumentId(), chart);
    }

    private void ownChart(Quoted row) {
        if (workspace == null) return;
        row.paper().ifPresentOrElse(paper -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.at(PanelKind.CHART, paper.instrument(), paper.listing())),
                () -> work(() -> demo.ui.fx.BrokerInstruments.byIsin(context.overview(), row.isin()).ifPresent(instrument ->
                        Platform.runLater(() -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, null))))));
    }

    /** An index somebody has picked in another window is shown here with its companies; anything else changes nothing. */
    private void follow(String isin) {
        if (isin != null && shown != Show.COMPANIES && market.index(isin).isPresent()) look(isin);
    }

    /** Selects an index; a word somebody has looked for gives way when it would hide it. */
    void look(String isin) {
        if (current.select(isin)) return;
        IndexEntry index = market.index(isin).orElse(null);
        if (filter.text() != null && index != null) {
            search.setText("");
            if (current.select(isin)) return;
        }
        wanted.put(table, isin);
        if (index != null && !index.sectors().isEmpty()) wanted.put(branches, isin);
    }

    /**
     * The index watchlist with every company, resolved through the broker: created on first use, brought in line with the
     * newest list afterwards.
     */
    private void watchlist(IndexEntry entry) {
        IndexWatchlistSupport.service(context).ifPresent(lists -> {
            making(true);
            work(() -> {
                String failed = null;
                try {
                    lists.synchronize(entry.index().isin(), IndexWatchlistSupport.resolver(context));
                } catch (RuntimeException failure) {
                    failed = failure.getMessage() == null ? "comdirect hat nicht geantwortet." : failure.getMessage();
                }
                String reason = failed;
                Platform.runLater(() -> {
                    if (closed) return;
                    making(false);
                    if (reason != null) tell("Die Watchlist „" + entry.name() + "“ ist nicht entstanden", reason);
                    else if (workspace != null) workspace.execute(new WorkspaceCommand.ShowTool("watchlist", true));
                });
            });
        });
    }

    private void making(boolean now) {
        making = now;
        detail();
    }

    private void tell(String title, String text) {
        if (context.research() == null) return;
        context.research().find(Notifications.class).ifPresent(notifications ->
                notifications.tell(new Notice("indexes", Notice.Kind.PROBLEM, title, text, null, Instant.now(desk.clock()), null)));
    }

    /** Entries for the menu of the window. */
    public List<MenuItem> options() {
        List<MenuItem> entries = new ArrayList<>();
        if (shown == Show.COMPANIES) {
            entries.add(companies.columns().menu());
        } else {
            entries.add(current.columns().menu());
            Menu below = detail.table().columns().menu();
            below.setText("Spalten der Werte");
            entries.add(below);
        }
        MenuItem renew = new MenuItem("Listen der Werte jetzt erneuern");
        renew.setDisable(updates == null || updates.status().loading());
        renew.setOnAction(event -> {
            renewing = true;
            updates.refreshNow(detail.shown() instanceof IndexRow index ? index.isin() : null);
            stand();
        });
        entries.add(renew);
        return entries;
    }

    // ── Room ────────────────────────────────────────────────────

    private void fit() {
        double width = getWidth();
        if (width <= 0) return;
        boolean side = width >= BESIDE, line = width >= INLINE;
        if (side != beside || line != inline) arrange(side, line);
        else places.resized();
        divide();
    }

    /** In a line of their own the choices share it, three beside each other or two. */
    private void divide() {
        double room = getWidth() - 12, each = (room - 8 - (reset.isManaged() ? reset.prefWidth(-1) + 4 : 0)) / 3;
        double wide = Boolean.TRUE.equals(inline) || room <= 0 ? USE_COMPUTED_SIZE : Math.floor(each >= 120 ? Math.min(170, each) : (room - 4) / 2);
        for (CompactComboBox<String> box : filters()) box.setPrefWidth(wide);
    }

    private void arrange(boolean side, boolean line) {
        beside = side;
        inline = line;
        // A control stands in one place only: out of the old bar first.
        for (Node node : List.of(show, search, narrow, regions, countries, sectors, reset, choices, offline)) if (node.getParent() instanceof Pane parent) parent.getChildren().remove(node);
        search.textField().setPromptText(line ? "Index oder Unternehmen" : "Suchen");
        search.setPrefWidth(line ? 190 : 100);
        HBox.setHgrow(search, line ? Priority.NEVER : Priority.ALWAYS);
        FitRow bar = new FitRow(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getChildren().addAll(show, search);
        if (line) bar.getChildren().addAll(regions, countries, sectors, reset);
        else bar.getChildren().add(narrow);
        choices.getChildren().clear();
        if (!line) choices.getChildren().addAll(regions, countries, sectors, reset);
        VBox top = new VBox(4, bar, choices);
        top.getStyleClass().add("market-bar");
        top.setPadding(new Insets(4, 6, 4, 6));
        setTop(new VBox(top, offline));
        choices(narrow.isSelected());
        split.getItems().clear();
        split.setOrientation(side ? Orientation.HORIZONTAL : Orientation.VERTICAL);
        split.getItems().setAll(left, detail);
        places.arranged(side ? "indexes-wide" : "indexes-narrow", this::usual);
    }

    /** Beside each other the list has what its usual columns need; below each other the companies get nearly half. */
    private double[] usual() {
        if (!Boolean.TRUE.equals(beside)) return new double[] {0.55};
        double all = Math.max(getWidth(), BESIDE);
        return new double[] {Math.max(320 / all, Math.min(0.5, 520 / all))};
    }

    // ── For the advisors ────────────────────────────────────────

    IndexDetail detailPart() {
        return detail;
    }

    /** The indexes by their countries. */
    IndexTable table() {
        return table;
    }

    /** The lines of business. */
    BranchTable branches() {
        return branches;
    }

    ShareTable companies() {
        return companies;
    }

    Show shown() {
        return shown;
    }

    /** Whether the choices are out of sight now. */
    boolean folded() {
        return !Boolean.TRUE.equals(inline) && !choices.isVisible();
    }

    List<CompactComboBox<String>> filters() {
        return List.of(regions, countries, sectors);
    }

    boolean loading() {
        return market.isEmpty() ? updates != null && updates.status().loading() : progress.isVisible();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        gather.stop();
        settled.stop();
        live.close();
        focus.close();
        detail.close();
        updateEvents.close();
        desk.forget(heard);
        if (context.connection() != null) context.connection().stateProperty().removeListener(connected);
        desk.hide(owner);
    }
}
