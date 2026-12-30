package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.OverviewScope;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand.PickInstrument.Chart;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Market overview on the collected Comdirect index data: indexes, sectors, regions and companies,
 * filtered together by text, region, country and sector. Opening it is enough: missing data is
 * loaded automatically, stored data shows at once and old data is refreshed in the background
 * ({@link IndexAutoUpdate}); the refresh button only forces an update now.
 *
 * <p>Region, country and sector, and an index the user picks, hold for the windows linked with this one, and
 * what is chosen in one of those holds here ({@link OverviewScope}); the text is the window's own.
 */
public final class IndexBrowserView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy").withZone(ZoneId.systemDefault());
    private static final String ALL = "";

    /** What the centre shows. */
    public enum Mode {
        INDEXES("Indizes"), SECTORS("Branchen"), REGIONS("Regionen"), COMPANIES("Unternehmen");

        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    /** One line of the sector or region tree: a heading or an index. */
    record TreeRow(String name, String indexes, String companies, MarketMap.IndexEntry index, MarketMap.Filter drill) { }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IndexDirectory directory;
    private final IndexAutoUpdate updates;
    private MarketMap market = MarketMap.empty();
    private MarketMap.Filter filter = MarketMap.Filter.ALL;
    /** What the windows linked with this one are narrowed to, as far as this one has heard or was told by the user. */
    private MarketScope scope = MarketScope.ALL;
    private final ObservableMap<MarketScope.Part, String> gaps = FXCollections.observableMap(new EnumMap<>(MarketScope.Part.class));
    private Mode mode = Mode.INDEXES;

    private final ObservableList<MarketMap.IndexEntry> indexRows = FXCollections.observableArrayList();
    private final TableView<MarketMap.IndexEntry> indexTable = new TableView<>();
    private final TableView<IndexMember> memberTable = new TableView<>();
    private final EmptyState noMembers = new EmptyState(Icons.SEARCH, "Oben einen Index wählen.");
    private final ObservableList<MarketMap.Company> companyRows = FXCollections.observableArrayList();
    private final TableView<MarketMap.Company> companyTable = new TableView<>();
    private final TreeTableView<TreeRow> sectorTree = new TreeTableView<>();
    private final TreeTableView<TreeRow> regionTree = new TreeTableView<>();
    private final SearchField search = new SearchField("Index, Land, Branche oder Unternehmen …");
    private final CompactComboBox<String> regionChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Regionen" : value);
    private final CompactComboBox<String> countryChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Länder" : value);
    private final CompactComboBox<String> sectorChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Branchen" : value);
    private final Button resetFilters = new Button("Zurücksetzen");
    private final ToggleGroup modes = AdvisorMay.name(new ToggleGroup(), "Ansicht");
    private final StackPane centre = new StackPane();
    private final HBox loading = new HBox(6);
    private final ProgressBar loadingBar = new ProgressBar();
    private final Label loadingText = new Label();
    private final Button retry = new Button("Erneut versuchen");
    private final Button firstRetry = new Button("Erneut versuchen");
    private final Label status = new Label();
    private final Label membersCaption = new Label();
    private final ProgressIndicator membersBusy = new ProgressIndicator();
    private final Label companiesCaption = new Label();
    private final VBox firstLoad = new VBox(8);
    private final Label firstLoadText = new Label();
    private final ProgressBar firstLoadBar = new ProgressBar();
    private final IconButton watchlist = new IconButton(Icons.STAR, "Mitglieder als Index-Watchlist anlegen oder abgleichen (Brokerverbindung nötig)");
    private final Subscription events;
    private final Subscription updateEvents;
    private boolean updatingChoices;
    private boolean rebuildRunning;
    private boolean rebuildAgain;
    private boolean closed;

    public IndexBrowserView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        this.directory = context.indices();
        this.updates = MarketDataUpdates.of(context).orElse(null);
        getStyleClass().add("market-overview");
        configureIndexTables();
        configureCompanyTable();
        configureTree(sectorTree, "sector-tree", "Branche");
        configureTree(regionTree, "region-tree", "Region / Land");

        IconButton refresh = new IconButton(Icons.REFRESH, "Jetzt aktualisieren (geschieht sonst automatisch im Hintergrund)");
        refresh.setId("market-refresh");
        AdvisorMay.press(refresh).setOnAction(event -> {
            if (updates != null) updates.refreshNow(mode == Mode.INDEXES ? selectedIndex().map(MarketIndex::isin).orElse(null) : null);
        });
        watchlist.setOnAction(event -> selectedIndex().ifPresent(this::createWatchlist));
        search.setId("market-search");
        search.textProperty().addListener((observable, oldValue, value) -> setFilter(filter.withText(value)));
        Toolbar toolbar = new Toolbar(search, refresh, watchlist).grow(search);

        regionChoice.setId("market-region");
        countryChoice.setId("market-country");
        sectorChoice.setId("market-sector");
        regionChoice.setTooltip(new Tooltip("Region"));
        countryChoice.setTooltip(new Tooltip("Land (bei Unternehmen: Sitzland laut ISIN)"));
        sectorChoice.setTooltip(new Tooltip("Branche"));
        regionChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (updatingChoices) return;
            MarketMap.Filter next = filter.withRegion(value);
            if (next.country() != null && !market.countries(next.region()).contains(next.country())) next = next.withCountry(null);
            choose(next);
        });
        countryChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingChoices) choose(filter.withCountry(value));
        });
        sectorChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingChoices) choose(filter.withSector(value));
        });
        resetFilters.getStyleClass().add("link-button");
        resetFilters.setId("market-reset");
        resetFilters.setOnAction(event -> {
            search.textProperty().set("");
            choose(MarketMap.Filter.ALL);
        });
        FlowPane filters = new FlowPane(4, 4, regionChoice, countryChoice, sectorChoice, resetFilters);
        filters.getStyleClass().add("market-filters");
        filters.setPadding(new Insets(4, 4, 4, 6));
        filters.setAlignment(Pos.CENTER_LEFT);

        // In a narrow side window the last ones go into a second line instead of out of it.
        FlowPane modeBar = new FlowPane(4, 4);
        modeBar.getStyleClass().add("market-modes");
        modeBar.setPadding(new Insets(0, 4, 4, 6));
        for (Mode value : Mode.values()) {
            ToggleButton button = new ToggleButton(value.label);
            button.setId("market-mode-" + value.name().toLowerCase(Locale.ROOT));
            button.getStyleClass().add("pill");
            button.setToggleGroup(modes);
            button.setUserData(value);
            button.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            modeBar.getChildren().add(button);
            if (value == mode) button.setSelected(true);
        }
        modes.selectedToggleProperty().addListener((observable, oldValue, value) -> {
            if (value == null) {
                oldValue.setSelected(true);
                return;
            }
            showMode((Mode) value.getUserData());
        });

        loading.getStyleClass().add("market-loading");
        loading.setAlignment(Pos.CENTER_LEFT);
        loading.setPadding(new Insets(2, 6, 3, 6));
        loadingBar.setPrefWidth(70);
        loadingBar.setPrefHeight(6);
        loadingText.setId("market-loading-text");
        loadingText.setWrapText(true);
        loadingText.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(loadingText, Priority.ALWAYS);
        retry.getStyleClass().add("link-button");
        retry.setOnAction(event -> {
            if (updates != null) updates.refreshNow(selectedIndex().map(MarketIndex::isin).orElse(null));
        });
        loading.getChildren().addAll(loadingBar, loadingText, retry);
        loading.setVisible(false);
        loading.setManaged(false);

        setTop(new VBox(toolbar, filters, modeBar, loading));

        membersCaption.getStyleClass().add("caption");
        membersCaption.setId("index-members-caption");
        membersBusy.setPrefSize(12, 12);
        membersBusy.setMaxSize(12, 12);
        membersBusy.setVisible(false);
        membersBusy.setManaged(false);
        HBox memberHeader = new HBox(6, membersBusy, membersCaption);
        memberHeader.setAlignment(Pos.CENTER_LEFT);
        memberHeader.setPadding(new Insets(2, 6, 2, 6));
        BorderPane memberPane = new BorderPane(memberTable);
        memberPane.setTop(memberHeader);
        SplitPane indexSplit = new SplitPane(indexTable, memberPane);
        indexSplit.setOrientation(Orientation.VERTICAL);
        indexSplit.setDividerPositions(0.55);
        indexSplit.setUserData(Mode.INDEXES);

        companiesCaption.getStyleClass().add("caption");
        companiesCaption.setPadding(new Insets(2, 6, 2, 6));
        companiesCaption.setWrapText(true);
        BorderPane companyPane = new BorderPane(companyTable);
        companyPane.setTop(companiesCaption);
        companyPane.setUserData(Mode.COMPANIES);
        sectorTree.setUserData(Mode.SECTORS);
        regionTree.setUserData(Mode.REGIONS);

        firstLoad.getStyleClass().add("market-first-load");
        firstLoad.setAlignment(Pos.CENTER);
        firstLoad.setPadding(new Insets(16));
        firstLoadText.setWrapText(true);
        firstLoadText.setId("market-first-load-text");
        firstLoadText.setMaxWidth(320);
        firstLoadText.setAlignment(Pos.CENTER);
        firstLoadBar.setPrefWidth(220);
        firstRetry.setId("market-retry");
        firstRetry.setOnAction(retry.getOnAction());
        firstLoad.getChildren().addAll(firstLoadText, firstLoadBar, firstRetry);
        firstLoad.setVisible(false);

        centre.getChildren().addAll(indexSplit, sectorTree, regionTree, companyPane, firstLoad);
        setCenter(centre);
        status.getStyleClass().add("panel-status");
        status.setId("market-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);

        events = directory == null ? () -> { } : directory.observe(event -> {
            if (event instanceof IndexDirectory.Event.CatalogUpdated || event instanceof IndexDirectory.Event.CompositionUpdated) {
                Platform.runLater(this::rebuild);
            }
        });
        updateEvents = updates == null ? () -> { } : updates.observe(value -> Platform.runLater(() -> showUpdate(value)));
        showMode(mode);
        rebuild();
        if (updates != null) updates.ensureCatalog();
        else showFirstLoad("Die Datenerhebung für Indizes ist nicht verfügbar.", false);
    }

    // ----------------------------------------------------------------------------------- tables

    private void configureIndexTables() {
        indexTable.setId("index-catalog");
        indexTable.setAccessibleText("Indizes");
        SortedList<MarketMap.IndexEntry> sorted = new SortedList<>(indexRows);
        sorted.comparatorProperty().bind(indexTable.comparatorProperty());
        indexTable.setItems(sorted);
        TableColumn<MarketMap.IndexEntry, String> name = column("Index", entry -> entry.index().name());
        TableColumn<MarketMap.IndexEntry, String> geography = column("Land/Region", MarketMap.IndexEntry::geography);
        TableColumn<MarketMap.IndexEntry, String> sectors = column("Branche", entry -> String.join(", ", entry.sectors()));
        TableColumn<MarketMap.IndexEntry, String> count = column("Werte", IndexBrowserView::memberCount);
        count.setComparator(Comparator.comparingInt(IndexBrowserView::leadingNumber));
        TableColumn<MarketMap.IndexEntry, String> stamp = column("Stand", this::stand);
        indexTable.getColumns().addAll(List.of(name, geography, sectors, count, stamp));
        TableColumns.of(indexTable, "index-catalog").fills(name, 200).optional(count, geography).numbers(count).offAtFirst(sectors, stamp)
                .explain(count, "So viele Werte des Index nennt Comdirect.").explain(stamp, "Von diesem Tag ist die Liste der Werte. Sie erneuert sich jede Woche von selbst.")
                .install();
        indexTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(MarketMap.IndexEntry item, boolean empty) {
                super.updateItem(item, empty);
                setTooltip(empty || item == null ? null : new Tooltip(indexTooltip(item)));
            }
        });
        // An index is an instrument to a chart and its companies to a list.
        ListPick.in(indexTable, workspace, entry -> transfer(entry.index().isin(), entry.index().name())).does((entry, chart) -> {
            choose(entry);
            pick(entry.index().isin(), entry.index().name(), chart);
        }).also(this::narrowedTo);
        indexTable.setPlaceholder(new EmptyState(Icons.SEARCH, "Kein Index passt zu dieser Auswahl."));
        indexTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> {
            showMembers(value);
            if (value != null && updates != null) updates.ensureMembers(value.index().isin());
            watchlist.setDisable(value == null);
        });
        watchlist.setDisable(true);

        memberTable.setId("index-members");
        memberTable.setAccessibleText("Werte im Index");
        TableColumn<IndexMember, String> memberName = memberColumn("Name", IndexMember::name);
        TableColumn<IndexMember, String> country = memberColumn("Land", member -> MarketGeography.countryOfIsin(member.isin())
                .map(MarketGeography.Country::name).orElse(member.isin().substring(0, Math.min(2, member.isin().length()))));
        TableColumn<IndexMember, String> isin = memberColumn("ISIN", IndexMember::isin);
        memberTable.getColumns().addAll(List.of(memberName, country, isin));
        TableColumns.of(memberTable, "index-members").fills(memberName, 200).optional(country, isin).install();
        memberTable.setPlaceholder(noMembers);
        ListPick.in(memberTable, workspace, member -> transfer(member.isin(), member.name())).does((member, chart) -> pick(member.isin(), member.name(), chart));
        // A member goes into any instrument-bound window by drag-and-drop; the broker resolves its ISIN on drop.
        InstrumentDrag.source(memberTable, () -> Optional.ofNullable(memberTable.getSelectionModel().getSelectedItem()).map(member -> transfer(member.isin(), member.name())));
    }

    private static InstrumentTransfer transfer(String isin, String name) {
        return isin == null || isin.isBlank() ? null : InstrumentTransfer.byId(isin, name);
    }

    private void configureCompanyTable() {
        companyTable.setId("market-companies");
        SortedList<MarketMap.Company> sorted = new SortedList<>(companyRows);
        sorted.comparatorProperty().bind(companyTable.comparatorProperty());
        companyTable.setItems(sorted);
        TableColumn<MarketMap.Company, String> name = companyColumn("Unternehmen", MarketMap.Company::name);
        TableColumn<MarketMap.Company, String> country = companyColumn("Land", MarketMap.Company::countryName);
        TableColumn<MarketMap.Company, String> sector = companyColumn("Branche", company -> company.sectors().isEmpty() ? "–"
                : String.join(", ", company.sectors()));
        TableColumn<MarketMap.Company, String> indexes = companyColumn("Indizes", company -> String.valueOf(company.indexes().size()));
        indexes.setComparator(Comparator.comparingInt(IndexBrowserView::leadingNumber));
        TableColumn<MarketMap.Company, String> isin = companyColumn("ISIN", MarketMap.Company::isin);
        companyTable.getColumns().addAll(List.of(name, country, sector, indexes, isin));
        TableColumns.of(companyTable, "market-companies").fills(name, 200).optional(country, sector, indexes, isin).numbers(indexes)
                .explain(indexes, "In so vielen Indizes ist das Unternehmen.").install();
        companyTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(MarketMap.Company item, boolean empty) {
                super.updateItem(item, empty);
                setTooltip(empty || item == null ? null : new Tooltip(item.name() + "\n" + item.isin() + " · Sitzland laut ISIN: "
                        + item.countryName() + "\nBranche: " + (item.sectors().isEmpty() ? "in keinem Branchenindex" : String.join(", ", item.sectors()))
                        + "\nIn: " + String.join(", ", item.indexes().stream().map(entry -> entry.index().name()).limit(8).toList())
                        + (item.indexes().size() > 8 ? " …" : "")));
            }
        });
        companyTable.setPlaceholder(new EmptyState(Icons.SEARCH, "Kein Unternehmen passt zu dieser Auswahl."));
        ListPick.in(companyTable, workspace, company -> transfer(company.isin(), company.name())).does((company, chart) -> pick(company.isin(), company.name(), chart));
        InstrumentDrag.source(companyTable, () -> Optional.ofNullable(companyTable.getSelectionModel().getSelectedItem()).map(company -> transfer(company.isin(), company.name())));
    }

    private void configureTree(TreeTableView<TreeRow> tree, String id, String title) {
        tree.setId(id);
        tree.setShowRoot(false);
        TreeTableColumn<TreeRow, String> name = new TreeTableColumn<>(title);
        name.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getValue().name()));
        name.setPrefWidth(190);
        TreeTableColumn<TreeRow, String> indexes = new TreeTableColumn<>("Indizes");
        indexes.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getValue().indexes()));
        indexes.setPrefWidth(56);
        indexes.setMinWidth(50);
        TreeTableColumn<TreeRow, String> companies = new TreeTableColumn<>("Unternehmen");
        companies.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getValue().companies()));
        companies.setPrefWidth(84);
        companies.setMinWidth(60);
        tree.getColumns().addAll(List.of(name, indexes, companies));
        tree.setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tree.widthProperty().addListener((observable, oldValue, width) -> indexes.setVisible(width.doubleValue() >= 300));
        tree.setPlaceholder(new Label("Keine Einträge für diese Auswahl"));
        tree.setRowFactory(table -> new TreeTableRow<>() {
            @Override protected void updateItem(TreeRow item, boolean empty) {
                super.updateItem(item, empty);
                setTooltip(empty || item == null ? null : new Tooltip(item.index() != null
                        ? indexTooltip(item.index()) + "\nDoppelklick: Mitglieder zeigen"
                        : "Doppelklick: Unternehmen dieser Auswahl zeigen"));
            }
        });
        ListPick.in(tree, workspace, row -> row.index() == null ? null : transfer(row.index().index().isin(), row.name()))
                .by(row -> row.index() == null ? row.name() : row.index().index().isin()).everyRow().does((row, chart) -> {
                    if (row.index() != null) {
                        showIndex(row.index());
                        pick(row.index().index().isin(), row.name(), chart);
                    } else {
                        choose(row.drill());
                        selectMode(Mode.COMPANIES);
                    }
                }).also(row -> row.index() != null ? narrowedTo(row.index()) : tree == sectorTree ? row.name().equals(filter.sector())
                        : row.name().equals(filter.country() == null ? filter.region() : filter.country()));
    }

    /** Whether the companies of this index are what the linked lists are narrowed to. */
    private boolean narrowedTo(MarketMap.IndexEntry entry) {
        return filter.index().filter(place -> place.index().equalsIgnoreCase(entry.index().isin())).isPresent();
    }

    private static TableColumn<MarketMap.IndexEntry, String> column(String title, Function<MarketMap.IndexEntry, String> value) {
        TableColumn<MarketMap.IndexEntry, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private static TableColumn<IndexMember, String> memberColumn(String title, Function<IndexMember, String> value) {
        TableColumn<IndexMember, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    private static TableColumn<MarketMap.Company, String> companyColumn(String title, Function<MarketMap.Company, String> value) {
        TableColumn<MarketMap.Company, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        return column;
    }

    /** The known members; "4 von 575" only where a real part is missing. */
    private static String memberCount(MarketMap.IndexEntry entry) {
        IndexComposition list = entry.composition();
        if (list == null || list.members().isEmpty()) return "–";
        return list.members().size() + (list.fragment() ? " von " + list.expectedCount() : "");
    }

    private static int leadingNumber(String text) {
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) end++;
        return end == 0 ? -1 : Integer.parseInt(text.substring(0, end));
    }

    private String stand(MarketMap.IndexEntry entry) {
        if (updates != null && updates.pending(entry.index().isin())) return "lädt …";
        return entry.members().filter(list -> !list.members().isEmpty()).map(list -> DAY.format(list.collectedAt())).orElse("–");
    }

    /** What the program knows about the members of an index, in a sentence. */
    static String membersText(IndexComposition list) {
        if (list == null) return "Die Werte dieses Index sind noch nicht gelesen.";
        int known = list.members().size();
        if (known == 0) {
            return list.status() == IndexComposition.Status.ERROR ? "Die Werte dieses Index waren zuletzt nicht zu lesen. Das Programm versucht es von selbst wieder."
                    : "Comdirect nennt die Werte dieses Index nicht.";
        }
        String day = "Stand " + DAY.format(list.collectedAt());
        if (list.fragment()) return "Comdirect nennt nur " + known + " der " + list.expectedCount() + " Werte, " + day + ".";
        if (list.expectedCount() != null && known < list.expectedCount()) return known + " Werte, " + day + ". Comdirect zählt " + list.expectedCount() + ".";
        return known + " Werte, " + day + ".";
    }

    private static String indexTooltip(MarketMap.IndexEntry entry) {
        StringBuilder text = new StringBuilder(entry.index().name()).append("\nISIN ").append(entry.index().isin());
        if (!entry.geography().isEmpty()) {
            text.append("\n").append(entry.geographyDerived() ? "Die meisten Werte: " : "Land/Region: ")
                    .append(String.join(", ", entry.countries().isEmpty() ? entry.regions() : entry.countries()));
        }
        if (!entry.sectors().isEmpty()) text.append("\nBranche: ").append(String.join(", ", entry.sectors()));
        return text.append("\n").append(membersText(entry.composition())).toString();
    }

    // ------------------------------------------------------------------------------- data flow

    /** Rebuild the market map off the FX thread; the store reads files. Calls during a rebuild coalesce. */
    private void rebuild() {
        if (directory == null || closed) return;
        if (rebuildRunning) {
            rebuildAgain = true;
            return;
        }
        rebuildRunning = true;
        context.worker().execute(() -> {
            MarketMap next;
            try {
                next = MarketMap.of(directory.catalog(), directory::composition);
            } catch (RuntimeException failure) {
                next = null;
            }
            MarketMap built = next;
            Platform.runLater(() -> {
                rebuildRunning = false;
                if (closed) return;
                if (built != null) apply(built);
                if (rebuildAgain) {
                    rebuildAgain = false;
                    rebuild();
                }
            });
        });
    }

    private void apply(MarketMap next) {
        market = next;
        // Which countries and sectors there are, only the data tells.
        OverviewScope words = new OverviewScope(market);
        filter = words.show(words.show(filter, scope.place()), scope.branch());
        sayWhatIsMissing(words);
        refreshChoices();
        refreshViews();
        showUpdate(updates == null ? IndexAutoUpdate.Status.IDLE : updates.status());
    }

    private void setFilter(MarketMap.Filter next) {
        if (next.equals(filter)) return;
        filter = next;
        refreshChoices();
        refreshViews();
    }

    // -------------------------------------------------------------------------- linked windows

    /** The user chose something here: it is shown at once and holds for the windows linked with this one. */
    private void choose(MarketMap.Filter next) {
        MarketScope before = OverviewScope.of(filter);
        MarketScope chosen = OverviewScope.of(next);
        setFilter(next);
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

    /** An index the user picked: its companies are meant. */
    private void choose(MarketMap.IndexEntry entry) {
        MarketIndex index = entry.index();
        String name = context.overview() == null ? index.name()
                : context.overview().commonName(new Instrument(index.isin(), index.name(), "", "", index.isin(), "", null, List.of()));
        choose(filter.withPlace(entry.place(name)));
    }

    /**
     * What the windows linked with this one are narrowed to now. Only what is new changes the choice here, so a region
     * the user chose stays when another window chooses a line of business.
     */
    public void show(MarketScope next) {
        MarketScope before = scope;
        scope = next;
        OverviewScope words = new OverviewScope(market);
        MarketMap.Filter shown = filter;
        if (!Objects.equals(before.place(), next.place())) shown = words.show(shown, next.place());
        if (!Objects.equals(before.branch(), next.branch())) shown = words.show(shown, next.branch());
        sayWhatIsMissing(words);
        setFilter(shown);
        filter.index().ifPresent(place -> select(place.index()));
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

    private void refreshChoices() {
        updatingChoices = true;
        try {
            setChoices(regionChoice, market.regions(), filter.area().map(MarketScope.Place::name).orElse(filter.region()));
            setChoices(countryChoice, market.countries(filter), filter.country());
            setChoices(sectorChoice, market.sectors(), filter.more().branch() == null ? filter.sector() : filter.more().branch().name());
            resetFilters.setVisible(filter.narrowing());
            resetFilters.setManaged(filter.narrowing());
        } finally {
            updatingChoices = false;
        }
    }

    /** @param selected stands at the end of the list where another window chose what has no name here */
    private static void setChoices(CompactComboBox<String> box, List<String> values, String selected) {
        List<String> items = new ArrayList<>();
        items.add(ALL);
        items.addAll(values);
        if (selected != null && !values.contains(selected)) items.add(selected);
        if (!box.getItems().equals(items)) box.getItems().setAll(items);
        box.setValue(selected == null ? ALL : selected);
    }

    private void refreshViews() {
        String selected = selectedIndex().map(MarketIndex::isin).orElse(null);
        List<MarketMap.IndexEntry> rows = market.indexes(filter);
        if (!rows.equals(indexRows)) indexRows.setAll(rows);
        if (selected != null) {
            indexRows.stream().filter(entry -> entry.index().isin().equals(selected)).findFirst()
                    .ifPresentOrElse(entry -> indexTable.getSelectionModel().select(entry), () -> showMembers(null));
        }
        companyRows.setAll(market.companies(filter));
        fillSectorTree();
        fillRegionTree();
        updateCompaniesCaption();
        updateStatus();
        if (mode == Mode.COMPANIES) loadMissingMembers();
        // A region or country choice needs to know where sector indexes belong: their members tell.
        if (updates != null && (filter.region() != null || filter.country() != null || filter.area().isPresent())) {
            List<String> unplaced = market.unplaced().stream().map(entry -> entry.index().isin()).toList();
            if (!unplaced.isEmpty()) context.worker().execute(() -> updates.ensureMembers(unplaced));
        }
    }

    private void fillSectorTree() {
        TreeItem<TreeRow> root = new TreeItem<>();
        for (MarketMap.Group group : market.bySector(filter)) {
            TreeItem<TreeRow> sector = new TreeItem<>(new TreeRow(group.name(), String.valueOf(group.indexes().size()),
                    String.valueOf(group.companies().size()), null, filter.withSector(group.name())));
            group.indexes().forEach(entry -> sector.getChildren().add(indexLeaf(entry)));
            root.getChildren().add(sector);
        }
        sectorTree.setRoot(root);
    }

    private void fillRegionTree() {
        TreeItem<TreeRow> root = new TreeItem<>();
        for (MarketMap.RegionGroup group : market.byRegion(filter)) {
            int indexes = group.indexes().size() + group.countries().stream().mapToInt(country -> country.indexes().size()).sum();
            TreeItem<TreeRow> region = new TreeItem<>(new TreeRow(group.name(), String.valueOf(indexes),
                    String.valueOf(group.companies().size()), null, filter.withRegion(group.name()).withCountry(null)));
            group.indexes().forEach(entry -> region.getChildren().add(indexLeaf(entry)));
            for (MarketMap.Group country : group.countries()) {
                TreeItem<TreeRow> item = new TreeItem<>(new TreeRow(country.name(), String.valueOf(country.indexes().size()),
                        String.valueOf(country.companies().size()), null, filter.withRegion(group.name()).withCountry(country.name())));
                country.indexes().forEach(entry -> item.getChildren().add(indexLeaf(entry)));
                region.getChildren().add(item);
            }
            region.setExpanded(filter.region() != null || filter.country() != null);
            root.getChildren().add(region);
        }
        regionTree.setRoot(root);
    }

    private TreeItem<TreeRow> indexLeaf(MarketMap.IndexEntry entry) {
        return new TreeItem<>(new TreeRow(entry.index().name(), "", entry.composition() == null ? "–"
                : memberCount(entry), entry, null));
    }

    private void updateCompaniesCaption() {
        List<MarketMap.IndexEntry> missing = market.withoutMembers(filter);
        String text = NumberFormat.getIntegerInstance(Locale.GERMANY).format(companyRows.size()) + " Unternehmen";
        if (filter.sector() != null || filter.more().branch() != null) text += " · Branche aus der Zugehörigkeit zu Branchenindizes";
        if (filter.country() != null || filter.region() != null || filter.area().isPresent()) text += " · Land = Sitzland laut ISIN";
        if (!missing.isEmpty()) text += " · Mitglieder von " + missing.size() + " Indizes fehlen noch";
        companiesCaption.setText(text);
    }

    private void updateStatus() {
        if (market.isEmpty()) {
            status.setText("");
            return;
        }
        NumberFormat number = NumberFormat.getIntegerInstance(Locale.GERMANY);
        int shown = mode == Mode.COMPANIES ? companyRows.size() : indexRows.size();
        int total = mode == Mode.COMPANIES ? market.companies().size() : market.indexes().size();
        String what = mode == Mode.COMPANIES ? " Unternehmen" : " Indizes";
        status.setText((shown < total ? number.format(shown) + " von " : "") + number.format(total) + what
                + " · Indexliste vom " + STAMP.format(market.catalog().collectedAt()) + " · " + market.catalog().source());
    }

    /**
     * Companies need members: hand every index of the current selection to the update, which skips
     * fresh snapshots and fetches missing or old ones behind anything shown. The freshness check reads
     * stored snapshots, so it runs on the worker.
     */
    private void loadMissingMembers() {
        if (updates == null) return;
        List<String> isins = market.behindCompanies(filter).stream().map(entry -> entry.index().isin()).toList();
        context.worker().execute(() -> updates.ensureMembers(isins));
    }

    private void showUpdate(IndexAutoUpdate.Status update) {
        if (closed) return;
        boolean empty = market.isEmpty();
        switch (update.phase()) {
            case LOADING -> {
                if (empty) {
                    showFirstLoad(update.message() + (update.total() > 0 ? "\nSchritt " + update.step() + " von " + update.total() : "")
                            + "\nDas dauert beim ersten Mal einige Minuten; danach sind die Daten sofort da.", true);
                    firstLoadBar.setProgress(update.progress() < 0 ? ProgressBar.INDETERMINATE_PROGRESS : update.progress());
                    banner(false, null, 0);
                } else {
                    hideFirstLoad();
                    banner(true, update.message() + (update.total() > 0 ? " (" + update.step() + "/" + update.total() + ")" : ""),
                            update.progress());
                }
                retry.setVisible(false);
                retry.setManaged(false);
            }
            case FAILED -> {
                if (empty) {
                    showFirstLoad(update.message(), false);
                    banner(false, null, 0);
                } else {
                    hideFirstLoad();
                    banner(true, update.message(), 0);
                    loadingBar.setVisible(false);
                    loadingBar.setManaged(false);
                }
                loading.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("failed"), true);
                retry.setVisible(true);
                retry.setManaged(true);
            }
            case IDLE -> {
                banner(false, null, 0);
                if (empty && updates != null && directory != null && !directory.catalog().isEmpty()) return;
                if (empty) showFirstLoad("Noch keine Indexdaten. Sie werden automatisch geladen.", false);
                else hideFirstLoad();
            }
        }
        if (update.phase() != IndexAutoUpdate.Phase.FAILED) loading.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("failed"), false);
        indexTable.refresh();
        selectedIndex().ifPresent(index -> market.index(index.isin()).ifPresent(this::showMembers));
    }

    private void banner(boolean visible, String text, double progress) {
        loading.setVisible(visible);
        loading.setManaged(visible);
        if (!visible) return;
        loadingText.setText(text);
        loadingBar.setVisible(true);
        loadingBar.setManaged(true);
        loadingBar.setProgress(progress < 0 ? ProgressBar.INDETERMINATE_PROGRESS : progress);
    }

    private void showFirstLoad(String text, boolean busy) {
        firstLoadText.setText(text);
        firstLoadBar.setVisible(busy);
        firstLoadBar.setManaged(busy);
        boolean failed = !busy && updates != null && updates.status().phase() == IndexAutoUpdate.Phase.FAILED;
        firstRetry.setVisible(failed);
        firstRetry.setManaged(failed);
        firstLoad.setVisible(true);
        for (Node child : centre.getChildren()) if (child != firstLoad) child.setVisible(false);
    }

    private void hideFirstLoad() {
        if (!firstLoad.isVisible()) return;
        firstLoad.setVisible(false);
        showMode(mode);
    }

    // ----------------------------------------------------------------------------------- modes

    private void selectMode(Mode next) {
        modes.getToggles().stream().filter(toggle -> toggle.getUserData() == next).findFirst().ifPresent(toggle -> toggle.setSelected(true));
    }

    private void showMode(Mode next) {
        mode = next;
        if (!firstLoad.isVisible()) {
            for (Node child : centre.getChildren()) child.setVisible(child.getUserData() == next);
        }
        updateStatus();
        if (next == Mode.COMPANIES) loadMissingMembers();
    }

    /** The user wants to see the members of one index: in the index list, where it is selected. */
    private void showIndex(MarketMap.IndexEntry entry) {
        choose(entry);
        selectMode(Mode.INDEXES);
        select(entry.index().isin());
    }

    /** Selects an index in the list; a text the user searched for gives way when it would hide it. */
    private void select(String isin) {
        if (selectedIndex().filter(index -> index.isin().equalsIgnoreCase(isin)).isPresent()) return;
        if (filter.text() != null && indexRows.stream().noneMatch(entry -> entry.index().isin().equalsIgnoreCase(isin))) search.textProperty().set("");
        indexRows.stream().filter(entry -> entry.index().isin().equalsIgnoreCase(isin)).findFirst().ifPresent(entry -> {
            indexTable.getSelectionModel().select(entry);
            indexTable.scrollTo(entry);
        });
    }

    private Optional<MarketIndex> selectedIndex() {
        return Optional.ofNullable(indexTable.getSelectionModel().getSelectedItem()).map(MarketMap.IndexEntry::index);
    }

    private void showMembers(MarketMap.IndexEntry entry) {
        boolean pending = entry != null && updates != null && updates.pending(entry.index().isin());
        membersBusy.setVisible(pending);
        membersBusy.setManaged(pending);
        if (entry == null) {
            memberTable.getItems().clear();
            membersCaption.setText("");
            membersCaption.setTooltip(null);
            noMembers.show(Icons.SEARCH, "Oben einen Index wählen.").action(null, null);
            return;
        }
        MarketIndex index = entry.index();
        List<IndexMember> members = entry.members().map(IndexComposition::members).orElse(List.of());
        memberTable.getItems().setAll(members);
        membersCaption.setText(index.name() + (members.isEmpty() ? "" : " · " + memberCount(entry) + " Werte"));
        membersCaption.setTooltip(new Tooltip(membersText(entry.composition())));
        if (!members.isEmpty()) return;
        if (pending) noMembers.loading("Die Werte werden geladen.").action(null, null);
        else noMembers.show(Icons.SEARCH, membersText(entry.composition())).action("Chart öffnen", () -> pick(index.isin(), index.name(), Chart.IN_FRONT));
    }

    // --------------------------------------------------------------------------------- actions

    /** Resolve an index or a company through the broker search and show it in the linked windows. */
    private void pick(String isin, String name, Chart chart) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText(Offline.after("Kurse und Charts"));
            return;
        }
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = context.overview().findInstruments(isin).instruments().stream().findFirst();
                Platform.runLater(() -> {
                    if (closed) return;
                    if (instrument.isEmpty()) status.setText(name + ": beim Broker nicht gefunden.");
                    else workspace.pick(instrument.get(), null, chart);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage()));
            }
        });
    }

    /**
     * The index watchlist with every member, resolved through the broker: created on first use,
     * brought in line with the latest snapshot afterwards. Unresolved members are reported, not invented.
     */
    private void createWatchlist(MarketIndex index) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText(Offline.after("Eine Watchlist mit Kursen"));
            return;
        }
        Optional<IndexComposition> composition = directory == null ? Optional.empty() : directory.composition(index.isin());
        if (composition.isEmpty() || composition.get().members().isEmpty()) {
            status.setText("Die Mitglieder dieses Index werden noch geladen.");
            if (updates != null) updates.ensureMembers(index.isin());
            return;
        }
        status.setText("Index-Watchlist „" + index.name() + "“ wird abgeglichen …");
        IndexWatchlistSupport.service(context).ifPresent(lists -> context.worker().execute(() -> {
            String message;
            try {
                message = lists.synchronize(index.isin(), IndexWatchlistSupport.resolver(context)).summary();
            } catch (RuntimeException failure) {
                message = failure.getMessage() == null ? "Watchlist konnte nicht angelegt werden." : failure.getMessage();
            }
            String text = message;
            Platform.runLater(() -> {
                if (closed) return;
                status.setText(text);
                workspace.execute(new WorkspaceCommand.ShowTool("watchlist", true));
            });
        }));
    }

    @Override public void close() {
        closed = true;
        events.close();
        updateEvents.close();
    }
}
