package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketIndex;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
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
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Market overview on the collected Comdirect index data: indexes, sectors, regions and companies,
 * filtered together by text, region, country and sector. Opening it is enough: missing data is
 * loaded automatically, stored data shows at once and old data is refreshed in the background
 * ({@link IndexAutoUpdate}); the refresh button only forces an update now.
 */
public final class IndexBrowserView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy").withZone(ZoneId.systemDefault());
    private static final String ALL = "";

    /** What the centre shows. */
    public enum Mode {
        INDEXES("Indizes"), SECTORS("Branchen"), REGIONS("Regionen"), COMPANIES("Unternehmen"),
        /** Hits of a stored stock screener; independent of the index filters above. */
        SCREENER("Screener");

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
    private Mode mode = Mode.INDEXES;

    private final ObservableList<MarketMap.IndexEntry> indexRows = FXCollections.observableArrayList();
    private final TableView<MarketMap.IndexEntry> indexTable = new TableView<>();
    private final TableView<IndexMember> memberTable = new TableView<>();
    private final ObservableList<MarketMap.Company> companyRows = FXCollections.observableArrayList();
    private final TableView<MarketMap.Company> companyTable = new TableView<>();
    private final TreeTableView<TreeRow> sectorTree = new TreeTableView<>();
    private final TreeTableView<TreeRow> regionTree = new TreeTableView<>();
    private final SearchField search = new SearchField("Index, Land, Branche oder Unternehmen …");
    private final CompactComboBox<String> regionChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Regionen" : value);
    private final CompactComboBox<String> countryChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Länder" : value);
    private final CompactComboBox<String> sectorChoice = new CompactComboBox<>(value -> value.isEmpty() ? "Alle Branchen" : value);
    private final Button resetFilters = new Button("Zurücksetzen");
    private final ToggleGroup modes = new ToggleGroup();
    private final StackPane centre = new StackPane();
    private final demo.ui.fx.screener.ScreenerView screener;
    private final VBox marketBars = new VBox();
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
        this.screener = new demo.ui.fx.screener.ScreenerView(context, workspace);
        getStyleClass().add("market-overview");
        configureIndexTables();
        configureCompanyTable();
        configureTree(sectorTree, "sector-tree", "Branche");
        configureTree(regionTree, "region-tree", "Region / Land");

        IconButton refresh = new IconButton(Icons.REFRESH, "Jetzt aktualisieren (geschieht sonst automatisch im Hintergrund)");
        refresh.setId("market-refresh");
        refresh.setOnAction(event -> {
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
            setFilter(next);
        });
        countryChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingChoices) setFilter(filter.withCountry(value));
        });
        sectorChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingChoices) setFilter(filter.withSector(value));
        });
        resetFilters.getStyleClass().add("link-button");
        resetFilters.setId("market-reset");
        resetFilters.setOnAction(event -> {
            search.textProperty().set("");
            setFilter(MarketMap.Filter.ALL);
        });
        FlowPane filters = new FlowPane(6, 4, regionChoice, countryChoice, sectorChoice, resetFilters);
        filters.getStyleClass().add("market-filters");
        filters.setPadding(new Insets(4, 6, 4, 6));
        filters.setAlignment(Pos.CENTER_LEFT);

        FlowPane modeBar = new FlowPane(4, 3);
        modeBar.getStyleClass().add("market-modes");
        modeBar.setPadding(new Insets(0, 6, 4, 6));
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

        // The screener has its own profile and filters; the index search and filters step aside for it.
        marketBars.getChildren().addAll(toolbar, filters);
        setTop(new VBox(marketBars, modeBar, loading));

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
        screener.setVisible(false);
        setCenter(new StackPane(centre, screener));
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
        SortedList<MarketMap.IndexEntry> sorted = new SortedList<>(indexRows);
        sorted.comparatorProperty().bind(indexTable.comparatorProperty());
        indexTable.setItems(sorted);
        TableColumn<MarketMap.IndexEntry, String> name = column("Index", entry -> entry.index().name(), 170);
        name.setMinWidth(110);
        TableColumn<MarketMap.IndexEntry, String> geography = column("Land/Region", entry -> (entry.geographyDerived() ? "≈ " : "")
                + entry.geography(), 110);
        geography.setMinWidth(80);
        TableColumn<MarketMap.IndexEntry, String> sectors = column("Branche", entry -> String.join(", ", entry.sectors()), 100);
        TableColumn<MarketMap.IndexEntry, String> count = column("Werte", IndexBrowserView::memberCount, 52);
        count.setMinWidth(48);
        TableColumn<MarketMap.IndexEntry, String> stamp = column("Stand", this::stand, 86);
        stamp.setMinWidth(70);
        indexTable.getColumns().addAll(List.of(name, geography, sectors, count, stamp));
        indexTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        // A narrow slot shows name and count; geography, sector and date return with room.
        indexTable.widthProperty().addListener((observable, oldValue, width) -> {
            geography.setVisible(width.doubleValue() >= 340);
            sectors.setVisible(width.doubleValue() >= 520);
            stamp.setVisible(width.doubleValue() >= 430);
        });
        indexTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(MarketMap.IndexEntry item, boolean empty) {
                super.updateItem(item, empty);
                setTooltip(empty || item == null ? null : new Tooltip(indexTooltip(item)));
            }
        });
        indexTable.setPlaceholder(new Label("Keine Indizes"));
        indexTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> {
            showMembers(value);
            if (value != null && updates != null) updates.ensureMembers(value.index().isin());
            watchlist.setDisable(value == null);
        });
        watchlist.setDisable(true);

        memberTable.setId("index-members");
        TableColumn<IndexMember, String> memberName = memberColumn("Name", IndexMember::name, 170);
        memberName.setMinWidth(110);
        TableColumn<IndexMember, String> country = memberColumn("Land", member -> MarketGeography.countryOfIsin(member.isin())
                .map(MarketGeography.Country::name).orElse(member.isin().substring(0, Math.min(2, member.isin().length()))), 90);
        TableColumn<IndexMember, String> isin = memberColumn("ISIN", IndexMember::isin, 104);
        isin.setMinWidth(100);
        memberTable.getColumns().addAll(List.of(memberName, country, isin));
        memberTable.widthProperty().addListener((observable, oldValue, width) -> {
            country.setVisible(width.doubleValue() >= 300);
            isin.setVisible(width.doubleValue() >= 400);
        });
        memberTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        memberTable.setPlaceholder(new Label("Index auswählen"));
        memberTable.setOnMouseClicked(event -> {
            IndexMember member = memberTable.getSelectionModel().getSelectedItem();
            if (event.getClickCount() == 2 && member != null) select(member.isin(), member.name());
        });
        // A member goes into any instrument-bound window by drag-and-drop; the broker resolves its ISIN on drop.
        demo.ui.fx.dnd.InstrumentDrag.source(memberTable, () -> Optional.ofNullable(memberTable.getSelectionModel().getSelectedItem())
                .filter(member -> member.isin() != null && !member.isin().isBlank())
                .map(member -> demo.ui.fx.dnd.InstrumentTransfer.byId(member.isin(), member.name())));
    }

    private void configureCompanyTable() {
        companyTable.setId("market-companies");
        SortedList<MarketMap.Company> sorted = new SortedList<>(companyRows);
        sorted.comparatorProperty().bind(companyTable.comparatorProperty());
        companyTable.setItems(sorted);
        TableColumn<MarketMap.Company, String> name = companyColumn("Unternehmen", MarketMap.Company::name, 160);
        name.setMinWidth(110);
        TableColumn<MarketMap.Company, String> country = companyColumn("Land", MarketMap.Company::countryName, 90);
        TableColumn<MarketMap.Company, String> sector = companyColumn("Branche", company -> company.sectors().isEmpty() ? "–"
                : String.join(", ", company.sectors()), 110);
        TableColumn<MarketMap.Company, String> indexes = companyColumn("Indizes", company -> String.valueOf(company.indexes().size()), 52);
        indexes.setComparator((a, b) -> Integer.compare(Integer.parseInt(a), Integer.parseInt(b)));
        TableColumn<MarketMap.Company, String> isin = companyColumn("ISIN", MarketMap.Company::isin, 104);
        companyTable.getColumns().addAll(List.of(name, country, sector, indexes, isin));
        companyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        companyTable.widthProperty().addListener((observable, oldValue, width) -> {
            sector.setVisible(width.doubleValue() >= 360);
            indexes.setVisible(width.doubleValue() >= 460);
            isin.setVisible(width.doubleValue() >= 580);
        });
        companyTable.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(MarketMap.Company item, boolean empty) {
                super.updateItem(item, empty);
                setTooltip(empty || item == null ? null : new Tooltip(item.name() + "\n" + item.isin() + " · Sitzland laut ISIN: "
                        + item.countryName() + "\nBranche: " + (item.sectors().isEmpty() ? "in keinem Branchenindex" : String.join(", ", item.sectors()))
                        + "\nIn: " + String.join(", ", item.indexes().stream().map(entry -> entry.index().name()).limit(8).toList())
                        + (item.indexes().size() > 8 ? " …" : "")));
            }
        });
        companyTable.setPlaceholder(new Label("Keine Unternehmen für diese Auswahl"));
        companyTable.setOnMouseClicked(event -> {
            MarketMap.Company company = companyTable.getSelectionModel().getSelectedItem();
            if (event.getClickCount() == 2 && company != null) select(company.isin(), company.name());
        });
        demo.ui.fx.dnd.InstrumentDrag.source(companyTable, () -> Optional.ofNullable(companyTable.getSelectionModel().getSelectedItem())
                .filter(company -> company.isin() != null && !company.isin().isBlank())
                .map(company -> demo.ui.fx.dnd.InstrumentTransfer.byId(company.isin(), company.name())));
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
        tree.setOnMouseClicked(event -> {
            if (event.getClickCount() != 2) return;
            TreeItem<TreeRow> item = tree.getSelectionModel().getSelectedItem();
            if (item == null) return;
            TreeRow row = item.getValue();
            if (row.index() != null) showIndex(row.index().index().isin());
            else if (row.drill() != null) {
                setFilter(row.drill());
                selectMode(Mode.COMPANIES);
            }
        });
    }

    private static TableColumn<MarketMap.IndexEntry, String> column(String title, Function<MarketMap.IndexEntry, String> value, double width) {
        TableColumn<MarketMap.IndexEntry, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static TableColumn<IndexMember, String> memberColumn(String title, Function<IndexMember, String> value, double width) {
        TableColumn<IndexMember, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static TableColumn<MarketMap.Company, String> companyColumn(String title, Function<MarketMap.Company, String> value, double width) {
        TableColumn<MarketMap.Company, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static String memberCount(MarketMap.IndexEntry entry) {
        Integer expected = entry.index().constituentCount();
        if (entry.composition() == null) return expected == null ? "" : String.valueOf(expected);
        int collected = entry.composition().members().size();
        return expected != null && expected != collected ? collected + "/" + expected : String.valueOf(collected);
    }

    private String stand(MarketMap.IndexEntry entry) {
        if (updates != null && updates.pending(entry.index().isin())) return "lädt …";
        return entry.members().map(composition -> DAY.format(composition.collectedAt()) + statusMark(composition)).orElse("–");
    }

    private static String statusMark(IndexComposition composition) {
        return switch (composition.status()) {
            case COMPLETE -> "";
            case PARTIAL -> " · unvollständig";
            case UNAVAILABLE -> " · keine Mitglieder";
            case ERROR -> " · Fehler";
        };
    }

    private static String indexTooltip(MarketMap.IndexEntry entry) {
        StringBuilder text = new StringBuilder(entry.index().name()).append("\nISIN ").append(entry.index().isin());
        if (!entry.geography().isEmpty()) {
            text.append("\n").append(entry.geographyDerived() ? "Land/Region aus den Mitgliedern abgeleitet: " : "Land/Region: ")
                    .append(String.join(", ", entry.countries().isEmpty() ? entry.regions() : entry.countries()));
        }
        if (!entry.sectors().isEmpty()) text.append("\nBranche: ").append(String.join(", ", entry.sectors()));
        entry.members().ifPresent(composition -> text.append("\nMitglieder vom ").append(STAMP.format(composition.collectedAt()))
                .append(statusMark(composition)));
        return text.toString();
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

    private void refreshChoices() {
        updatingChoices = true;
        try {
            setChoices(regionChoice, market.regions(), filter.region());
            setChoices(countryChoice, market.countries(filter.region()), filter.country());
            setChoices(sectorChoice, market.sectors(), filter.sector());
            resetFilters.setVisible(filter.narrowing());
            resetFilters.setManaged(filter.narrowing());
        } finally {
            updatingChoices = false;
        }
    }

    private static void setChoices(CompactComboBox<String> box, List<String> values, String selected) {
        List<String> items = new ArrayList<>();
        items.add(ALL);
        items.addAll(values);
        if (!box.getItems().equals(items)) box.getItems().setAll(items);
        box.setValue(selected == null || !values.contains(selected) ? ALL : selected);
    }

    private void refreshViews() {
        String selected = selectedIndex().map(MarketIndex::isin).orElse(null);
        indexRows.setAll(market.indexes(filter));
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
        if (updates != null && (filter.region() != null || filter.country() != null)) {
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
                : String.valueOf(entry.composition().members().size()), entry, null));
    }

    private void updateCompaniesCaption() {
        List<MarketMap.IndexEntry> missing = market.withoutMembers(filter.withText(null));
        String text = NumberFormat.getIntegerInstance(Locale.GERMANY).format(companyRows.size()) + " Unternehmen";
        if (filter.sector() != null) text += " · Branche aus der Zugehörigkeit zu Branchenindizes";
        if (filter.country() != null || filter.region() != null) text += " · Land = Sitzland laut ISIN";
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
        status.setText((filter.narrowing() ? number.format(shown) + " von " : "") + number.format(total) + what
                + " · Indexliste vom " + STAMP.format(market.catalog().collectedAt()) + " · " + market.catalog().source());
    }

    /**
     * Companies need members: hand every index of the current selection to the update, which skips
     * fresh snapshots and fetches missing or old ones behind anything shown. The freshness check reads
     * stored snapshots, so it runs on the worker.
     */
    private void loadMissingMembers() {
        if (updates == null) return;
        List<String> isins = market.indexes(filter.withText(null)).stream().map(entry -> entry.index().isin()).toList();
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
        boolean screening = next == Mode.SCREENER;
        screener.setVisible(screening);
        centre.setVisible(!screening);
        marketBars.setVisible(!screening);
        marketBars.setManaged(!screening);
        status.setVisible(!screening);
        status.setManaged(!screening);
        if (!firstLoad.isVisible()) {
            for (Node child : centre.getChildren()) child.setVisible(child.getUserData() == next);
        }
        updateStatus();
        if (next == Mode.COMPANIES) loadMissingMembers();
    }

    /** Switch to the index list and select one index, clearing filters that would hide it. */
    private void showIndex(String isin) {
        if (market.indexes(filter).stream().noneMatch(entry -> entry.index().isin().equals(isin))) {
            search.textProperty().set("");
            setFilter(MarketMap.Filter.ALL);
        }
        selectMode(Mode.INDEXES);
        indexRows.stream().filter(entry -> entry.index().isin().equals(isin)).findFirst().ifPresent(entry -> {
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
            memberTable.setPlaceholder(new Label("Index auswählen"));
            return;
        }
        Optional<IndexComposition> composition = entry.members();
        memberTable.getItems().setAll(composition.map(IndexComposition::members).orElse(List.of()));
        String name = entry.index().name();
        if (composition.isEmpty()) {
            membersCaption.setText(name + (pending ? " · Mitglieder werden geladen …" : " · noch keine Mitglieder"));
            memberTable.setPlaceholder(new Label(pending ? "Mitglieder werden von Comdirect geladen …" : "Keine Mitglieder erfasst"));
            return;
        }
        IndexComposition value = composition.get();
        membersCaption.setText(name + " · " + value.members().size()
                + (value.expectedCount() == null ? "" : " von " + value.expectedCount()) + " Werte · Stand "
                + STAMP.format(value.collectedAt()) + statusMark(value)
                + (pending ? " · wird aktualisiert …" : "")
                + (value.error() == null ? "" : " · " + IndexAutoUpdate.describe(value.error())));
        memberTable.setPlaceholder(new Label(value.status() == IndexComposition.Status.UNAVAILABLE
                ? "Comdirect zeigt für diesen Index keine Mitglieder" : "Keine Mitglieder erfasst"));
    }

    // --------------------------------------------------------------------------------- actions

    /** Resolve a company through the broker search and open it in a new, independent chart window. */
    private void select(String isin, String name) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Kurse und Charts mit dem Broker verbinden.");
            return;
        }
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = context.overview().findInstruments(isin).instruments().stream().findFirst();
                Platform.runLater(() -> {
                    if (closed) return;
                    if (instrument.isEmpty()) status.setText(name + ": beim Broker nicht gefunden.");
                    else workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(
                            com.aresstack.aitrader.application.workspace.PanelKind.CHART, instrument.get(), null));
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
            status.setText("Für eine Watchlist mit Kursen mit dem Broker verbinden.");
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
        screener.close();
        events.close();
        updateEvents.close();
    }
}
