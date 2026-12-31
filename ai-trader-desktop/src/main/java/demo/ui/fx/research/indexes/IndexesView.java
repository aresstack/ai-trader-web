package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.OverviewScope;
import com.aresstack.aitrader.application.indexes.IndexBoard;
import com.aresstack.aitrader.application.indexes.IndexBoard.Order;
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
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.informer.IndexWatchlistSupport;
import demo.ui.fx.panel.ListPick;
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
import javafx.scene.control.SplitPane;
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
import java.util.LinkedHashMap;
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

/**
 * The indexes of the world with their prices, below headings by country or by line of business, and with the selected one the
 * companies in it, the winners of the day first. Opening it is enough: the lists come with the program and renew themselves
 * ({@link IndexAutoUpdate}), the stored days give every row a price at once and the running one follows.
 *
 * <p>Region, country and line of business, and an index the user picks, hold for the windows linked with this one, and
 * what is chosen in one of those holds here ({@link OverviewScope}); the text is the window's own.
 */
public final class IndexesView extends BorderPane implements AutoCloseable {
    /** What the list shows. */
    public enum Show {
        PLACES(Order.PLACE.label()), SECTORS(Order.SECTOR.label()), COMPANIES("Unternehmen");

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
    private static final String SHOWN = "index-show", SELECTED = "index-selected", OPEN = "index-open", RANGE = "index-range";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMAN).withZone(ZoneId.of("Europe/Berlin"));

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IndexDesk desk;
    private final IndexAutoUpdate updates;
    private final ViewMemory.Window own;
    private final String owner = "indexes-" + UUID.randomUUID();

    private final ChoiceMenu<Show> show = new ChoiceMenu<>("Ansicht");
    private final SearchField search = new SearchField("");
    private final ToggleIconButton narrow = new ToggleIconButton(Icons.FILTER, "Nach Region, Land und Branche filtern");
    private final CompactComboBox<String> regions = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Regionen" : value);
    private final CompactComboBox<String> countries = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Länder" : value);
    private final CompactComboBox<String> sectors = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Branchen" : value);
    private final Button reset = new Button("Zurücksetzen");
    private final FlowPane choices = new FlowPane(4, 4);
    private final Button login = new Button("Anmelden");
    private final HBox offline = new HBox(6, new Label("Noch keine Kurse"), login);

    private final IndexTable table;
    private final ShareTable companies;
    private final IndexDetail detail;
    private final EmptyState empty = new EmptyState(Icons.SEARCH, ""), nobody = new EmptyState(Icons.SEARCH, "");
    private final SplitPane split = new SplitPane();
    private final SplitPlaces places;
    private final ProgressBar progress = new ProgressBar();
    private final FirstLoad first;
    private final StackPane centre = new StackPane();
    private final LivePrices live;
    private final FocusedShare focus;
    private final Subscription updateEvents;
    private final PauseTransition gather = new PauseTransition(Duration.millis(200)), settled = new PauseTransition(Duration.millis(150));
    private final AtomicBoolean telling = new AtomicBoolean();
    private final AtomicReference<IndexEntry> asked = new AtomicReference<>();
    private final Object asking = new Object();
    private final Runnable heard = this::refreshLater;
    private final ChangeListener<ConnectionController.State> connected = (observable, before, now) -> Platform.runLater(this::refresh);

    private final Map<String, ShareRow> shares = new HashMap<>();
    private MarketMap market = MarketMap.empty();
    private Filter filter = Filter.ALL;
    /** What the windows linked with this one are narrowed to, as far as this one has heard or was told by the user. */
    private MarketScope scope = MarketScope.ALL;
    private final ObservableMap<MarketScope.Part, String> gaps = FXCollections.observableMap(new EnumMap<>(MarketScope.Part.class));
    private Show shown = Show.PLACES;
    /** The index somebody asked for, until it is in the list. */
    private String wanted;
    /** The index whose companies stand in the window. */
    private String detailed;
    private Boolean beside, inline;
    /** Whether the user has asked for new lists, or for a watchlist of an index, and it is not there yet. */
    private boolean renewing, making;
    private boolean updating, listing, closed;
    private int looks;
    private long arranged;

    /** @param panelId the window it is shown in, which keeps its own choices; null without one */
    public IndexesView(DesktopContext context, FxWorkspace workspace, String panelId) {
        this.context = context;
        this.workspace = workspace;
        desk = IndexDesk.of(context);
        updates = desk.updates();
        ViewMemory memory = Optional.ofNullable(context.research()).flatMap(services -> services.find(ViewMemory.class)).orElseGet(() -> new ViewMemory(null, context.worker()));
        own = memory.window(panelId);
        getStyleClass().addAll("market-view", "indexes-view");
        table = new IndexTable(context, desk.clock());
        companies = ShareTable.companies(context, desk.clock());
        detail = new IndexDetail(context, desk.clock());
        first = new FirstLoad(() -> {
            if (updates != null) updates.refreshNow(null);
        });

        for (Show one : Show.values()) show.add(one, one.label());
        show.setId("index-show");
        show.setAccessibleText("Ansicht");
        show.setOnChosen(this::show);
        search.setId("market-search");
        search.textField().setAccessibleText("Suchen");
        search.textField().setTooltip(new Tooltip("Index, Land, Branche oder Unternehmen"));
        search.setMinWidth(70);
        search.textProperty().addListener((observable, before, text) -> filter(filter.withText(text)));
        search.textField().addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.DOWN) (shown == Show.COMPANIES ? companies : table).requestFocus();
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
        table.setMinSize(140, 80);
        table.onShown(index -> {
            looks = 0;
            detail();
            settled.playFromStart();
        });
        table.onMarked(index -> {
            wanted = null;
            own.keep(SELECTED, index.isin());
        });
        table.onOwnChart(this::ownChart);
        table.onFolded(() -> {
            own.put(OPEN, table.open().isEmpty() ? null : String.join("|", table.open()));
            moved();
        });
        // An index is an instrument to a chart and its companies to a list.
        ListPick.in(table, workspace, IndexTable::transfer).does((line, chart) -> {
            if (!(line instanceof Line.Entry entry)) return;
            choose(filter.withPlace(entry.index().entry().place()));
            pick(entry.index(), chart);
        }).also(line -> line instanceof Line.Entry entry && filter.index().filter(place -> place.index().equalsIgnoreCase(entry.index().isin())).isPresent());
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
        detail.star().setOnAction(event -> table.selected().ifPresent(index -> watchlist(index.entry())));
        settled.setOnFinished(event -> fetch());
        gather.setOnFinished(event -> {
            telling.set(false);
            refresh();
        });
        // Whatever comes into view wants its price.
        addEventFilter(ScrollEvent.SCROLL, event -> moved());
        addEventFilter(MouseEvent.MOUSE_RELEASED, event -> moved());
        addEventFilter(KeyEvent.KEY_RELEASED, event -> moved());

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

    /** What the window showed last. */
    private void restore() {
        shown = own.get(SHOWN).flatMap(name -> value(Show.values(), name)).orElse(Show.PLACES);
        show.setWanted(shown);
        wanted = own.own(SELECTED).orElse(null);
        own.get(OPEN).ifPresent(names -> table.open(Set.of(names.split("\\|"))));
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
        // Not every index stands for a line of business; the one chosen last comes back with the others.
        if (wanted == null) wanted = own.own(SELECTED).orElse(null);
        lists();
        behindCompanies();
    }

    private void filter(Filter next) {
        if (next.equals(filter)) return;
        filter = next;
        offer();
        lists();
        behindCompanies();
        // A region or a country needs to know where the indexes of single lines of business belong: their companies tell.
        if (updates != null && (filter.region() != null || filter.country() != null || filter.area().isPresent())) {
            List<String> unplaced = market.unplaced().stream().map(entry -> entry.index().isin()).toList();
            if (!unplaced.isEmpty()) work(() -> updates.ensureMembers(unplaced));
        }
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
            filter = words.show(words.show(filter, scope.place()), scope.branch());
            sayWhatIsMissing(words);
            offer();
            behindCompanies();
        }
        lists();
        stand();
    }

    private void lists() {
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
            else indexes();
        } finally {
            listing = false;
        }
    }

    private void indexes() {
        // A word is looked for among all indexes, also among those that stand for no line of business.
        Order order = shown == Show.SECTORS && filter.text() == null ? Order.SECTOR : Order.PLACE;
        List<IndexEntry> found = market.indexes(filter);
        MarketFacts prices = desk.prices().orElse(null);
        List<IndexBoard.Shelf> shelves = IndexBoard.of(found, order, IndexGuide.bundled());
        table.show(shelves, filter.text() != null || narrowed(), prices);
        if (wanted != null && table.select(wanted)) wanted = null;
        if (shelves.isEmpty() && !found.isEmpty()) {
            empty.show(Icons.FILTER, "Kein Index steht hier für eine einzelne Branche, aber " + (found.size() == 1 ? "einer" : number(found.size())) + " für den ganzen Markt.")
                    .action("Zeigen", () -> show(Show.PLACES));
        } else if (found.isEmpty()) {
            int firms = filter.text() == null ? 0 : market.companies(filter).size();
            if (firms > 0) empty.show(Icons.SEARCH, "Kein Index heißt so, aber " + (firms == 1 ? "ein" : number(firms)) + " Unternehmen.").action("Zeigen", () -> show(Show.COMPANIES));
            else nothing(empty, "Kein Index gefunden.");
        }
        detail();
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

    /** The selected index and its companies. */
    private void detail() {
        IndexRow index = table.selected().orElse(null);
        if (index == null) {
            detailed = null;
            detail.show(null, List.of(), "");
            return;
        }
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
            else detail.empty().show(Icons.LINE_CHART, about).action("Chart öffnen", () -> pick(index, Chart.IN_FRONT));
        }
        boolean other = !index.isin().equals(detailed);
        detailed = index.isin();
        detail.show(index, rows, about);
        detail.listable(making ? "Die Liste entsteht gerade." : rows.isEmpty() ? about : online() ? "" : "Dafür muss das Programm bei comdirect angemeldet sein.");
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
        HistoryKeeper.Progress read = desk.progress().filter(IndexesView::reading)
                .or(() -> table.selected().flatMap(index -> desk.progress(index.entry())).filter(IndexesView::reading)).orElse(null);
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
        return context.connection() != null && context.connection().state() == ConnectionController.State.CONNECTED;
    }

    // ── What has to be fetched for it ───────────────────────────

    /** The companies of the selected index and their days; whoever walks through the list only asks for the index he stops at. */
    private void fetch() {
        table.selected().map(IndexRow::entry).ifPresent(entry -> {
            asked.set(entry);
            work(() -> {
                // One after the other, so that the newest wish is the last one heard.
                synchronized (asking) {
                    IndexEntry now = asked.getAndSet(null);
                    if (now == null || closed) return;
                    desk.show(owner, now);
                    if (updates != null) updates.ensureMembers(now.index().isin());
                }
            });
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
        List<Quoted> rows = new ArrayList<>();
        if (market.isEmpty()) return rows;
        if (shown == Show.COMPANIES) {
            rows.addAll(companies.visible());
            return rows;
        }
        rows.addAll(table.visible());
        table.selected().filter(index -> !rows.contains(index)).ifPresent(rows::add);
        List<ShareRow> all = detail.table().all();
        rows.addAll(all.size() <= RUNNING ? all : detail.table().visible());
        return rows;
    }

    private void arrived() {
        table.arrived();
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
        if (table.sorted() && !table.isHover()) table.arrange();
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
        if (table.select(isin)) return;
        if (filter.text() != null && market.index(isin).isPresent()) {
            search.setText("");
            table.select(isin);
        } else {
            wanted = isin;
        }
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
            entries.add(table.columns().menu());
            Menu below = detail.table().columns().menu();
            below.setText("Spalten der Werte");
            entries.add(below);
        }
        MenuItem renew = new MenuItem("Listen der Werte jetzt erneuern");
        renew.setDisable(updates == null || updates.status().loading());
        renew.setOnAction(event -> {
            renewing = true;
            updates.refreshNow(table.selected().map(Quoted::isin).orElse(null));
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
        split.getItems().setAll(table, detail);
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

    IndexTable table() {
        return table;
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
