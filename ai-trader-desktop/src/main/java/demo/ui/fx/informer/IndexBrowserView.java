package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Orientation;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Index browser on the collected Informer data: catalog on top, members of the selected index
 * below, with status and collection time. Collections run on the worker; the view only shows
 * what was really collected and marks incomplete snapshots as such.
 */
public final class IndexBrowserView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IndexDirectory directory;
    private final ObservableList<MarketIndex> indexes = FXCollections.observableArrayList();
    private final FilteredList<MarketIndex> filtered = new FilteredList<>(indexes);
    private final TableView<MarketIndex> indexTable = new TableView<>(filtered);
    private final TableView<IndexMember> memberTable = new TableView<>();
    private final SearchField filter = new SearchField("Index oder Region filtern …");
    private final Label status = new Label();
    private final Label membersCaption = new Label();
    private final Subscription events;
    private boolean closed;
    private boolean busy;

    public IndexBrowserView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        this.directory = context.indices();
        configureTables();
        IconButton refresh = new IconButton(Icons.REFRESH, "Vom Comdirect Informer aktualisieren");
        ContextMenu refreshMenu = new ContextMenu();
        MenuItem catalog = new MenuItem("Indexkatalog aktualisieren");
        catalog.setOnAction(event -> refreshCatalog());
        MenuItem members = new MenuItem("Mitglieder des gewählten Index aktualisieren");
        members.setOnAction(event -> selectedIndex().ifPresent(index -> refreshMembers(List.of(index.isin()))));
        MenuItem all = new MenuItem("Mitglieder aller Indizes aktualisieren");
        all.setOnAction(event -> refreshMembers(indexes.stream().map(MarketIndex::isin).toList()));
        refreshMenu.getItems().addAll(catalog, members, all);
        refresh.setOnAction(event -> refreshMenu.show(refresh, javafx.geometry.Side.BOTTOM, 0, 0));
        IconButton watchlist = new IconButton(Icons.STAR, "Mitglieder als Watchlist anlegen (Brokerverbindung nötig)");
        watchlist.setOnAction(event -> selectedIndex().ifPresent(this::createWatchlist));
        filter.textProperty().addListener((observable, oldValue, value) -> applyFilter(value));
        setTop(new Toolbar(filter, refresh, watchlist).grow(filter));
        membersCaption.getStyleClass().add("caption");
        BorderPane memberPane = new BorderPane(memberTable);
        memberPane.setTop(membersCaption);
        SplitPane split = new SplitPane(indexTable, memberPane);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.5);
        setCenter(split);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);
        events = directory == null ? () -> { } : directory.observe(event -> Platform.runLater(() -> onEvent(event)));
        reload();
    }

    private void configureTables() {
        indexTable.setId("index-catalog");
        TableColumn<MarketIndex, String> name = column("Index", MarketIndex::name, 180);
        name.setMinWidth(120);
        TableColumn<MarketIndex, String> region = column("Region", index -> index.region() == null ? "" : index.region(), 90);
        region.setMinWidth(80);
        TableColumn<MarketIndex, String> count = column("Anzahl", index -> index.constituentCount() == null ? "" : String.valueOf(index.constituentCount()), 56);
        count.setMinWidth(56);
        TableColumn<MarketIndex, String> stamp = column("Stand", index -> directory == null ? "" : directory.composition(index.isin())
                .map(composition -> STAMP.format(composition.collectedAt()) + statusMark(composition)).orElse("–"), 150);
        stamp.setMinWidth(120);
        indexTable.getColumns().addAll(List.of(name, region, count, stamp));
        indexTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        // A narrow slot shows name and count; region and collection time return with room (details stay in the caption).
        indexTable.widthProperty().addListener((observable, oldValue, width) -> {
            boolean wide = width.doubleValue() >= 460;
            region.setVisible(wide);
            stamp.setVisible(wide);
        });
        indexTable.setPlaceholder(new Label(directory == null ? "Informer-Datenerhebung nicht verfügbar"
                : "Kein Indexkatalog. Über Aktualisieren vom Comdirect Informer laden."));
        indexTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, value) -> showMembers(value));
        memberTable.setId("index-members");
        TableColumn<IndexMember, String> memberName = memberColumn("Name", IndexMember::name, 180);
        memberName.setMinWidth(110);
        TableColumn<IndexMember, String> isin = memberColumn("ISIN", IndexMember::isin, 104);
        isin.setMinWidth(100);
        TableColumn<IndexMember, String> notation = memberColumn("Notation", member -> member.notationId() == null ? "" : member.notationId(), 80);
        notation.setMinWidth(72);
        memberTable.getColumns().addAll(List.of(memberName, isin, notation));
        memberTable.widthProperty().addListener((observable, oldValue, width) -> notation.setVisible(width.doubleValue() >= 360));
        memberTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        memberTable.setPlaceholder(new Label("Keine Mitglieder erfasst"));
        memberTable.setOnMouseClicked(event -> {
            IndexMember member = memberTable.getSelectionModel().getSelectedItem();
            if (event.getClickCount() == 2 && member != null) select(member);
        });
    }

    private static String statusMark(IndexComposition composition) {
        return switch (composition.status()) {
            case COMPLETE -> "";
            case PARTIAL -> " · unvollständig";
            case UNAVAILABLE -> " · keine Daten";
            case ERROR -> " · Fehler";
        };
    }

    private TableColumn<MarketIndex, String> column(String title, Function<MarketIndex, String> value, double width) {
        TableColumn<MarketIndex, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private TableColumn<IndexMember, String> memberColumn(String title, Function<IndexMember, String> value, double width) {
        TableColumn<IndexMember, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private void applyFilter(String text) {
        String needle = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        filtered.setPredicate(index -> needle.isEmpty() || index.name().toLowerCase(Locale.ROOT).contains(needle)
                || (index.region() != null && index.region().toLowerCase(Locale.ROOT).contains(needle))
                || index.sectors().stream().anyMatch(sector -> sector.toLowerCase(Locale.ROOT).contains(needle)));
    }

    private Optional<MarketIndex> selectedIndex() {
        return Optional.ofNullable(indexTable.getSelectionModel().getSelectedItem());
    }

    /** Catalog from the store; nothing is fetched until the user asks. */
    private void reload() {
        if (directory == null) return;
        IndexCatalog catalog = directory.catalog();
        MarketIndex selected = indexTable.getSelectionModel().getSelectedItem();
        indexes.setAll(catalog.indexes());
        if (selected != null) catalog.byIsin(selected.isin()).ifPresent(index -> indexTable.getSelectionModel().select(index));
        status.setText(catalog.isEmpty() ? "" : catalog.indexes().size() + " Indizes · Katalog vom " + STAMP.format(catalog.collectedAt())
                + " · " + catalog.source());
    }

    private void showMembers(MarketIndex index) {
        if (index == null || directory == null) {
            memberTable.getItems().clear();
            membersCaption.setText("");
            return;
        }
        Optional<IndexComposition> composition = directory.composition(index.isin());
        memberTable.getItems().setAll(composition.map(IndexComposition::members).orElse(List.of()));
        membersCaption.setText(composition.map(value -> value.indexName() + " · " + value.members().size()
                + (value.expectedCount() == null ? "" : " von " + value.expectedCount()) + " Mitglieder · "
                + STAMP.format(value.collectedAt()) + statusMark(value)
                + (value.error() == null ? "" : " · " + value.error()))
                .orElse(index.name() + " · noch nicht erfasst"));
    }

    private void onEvent(IndexDirectory.Event event) {
        if (closed) return;
        switch (event) {
            case IndexDirectory.Event.CatalogUpdated updated -> {
                busy = false;
                reload();
            }
            case IndexDirectory.Event.CompositionUpdated updated -> {
                busy = false;
                indexTable.refresh();
                selectedIndex().filter(index -> index.isin().equals(updated.composition().indexIsin())).ifPresent(this::showMembers);
                updated.change().ifPresent(change -> status.setText(updated.composition().indexName() + ": "
                        + change.added().size() + " neu, " + change.removed().size() + " entfernt seit " + STAMP.format(change.from())));
            }
            case IndexDirectory.Event.Progress progress -> status.setText(progress.step() + "/" + progress.total() + " · " + progress.label());
            case IndexDirectory.Event.Failed failed -> {
                busy = false;
                status.setText(failed.message());
            }
        }
    }

    private void refreshCatalog() {
        if (directory == null || busy) return;
        busy = true;
        status.setText("Indexkatalog wird vom Comdirect Informer gelesen …");
        context.worker().execute(() -> {
            try {
                directory.refreshCatalog();
            } catch (RuntimeException ignored) {
                // Reported through the Failed event.
            }
        });
    }

    private void refreshMembers(List<String> isins) {
        if (directory == null || busy || isins.isEmpty()) return;
        busy = true;
        status.setText("Mitglieder werden gelesen …");
        context.worker().execute(() -> {
            int failures = directory.refreshCompositions(isins);
            Platform.runLater(() -> {
                busy = false;
                if (!closed && isins.size() > 1) status.setText(isins.size() - failures + " von " + isins.size() + " Indizes aktualisiert");
            });
        });
    }

    /** Resolve the member through the broker search and make it the group's selection. */
    private void select(IndexMember member) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Kurse und Charts mit dem Broker verbinden.");
            return;
        }
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = context.overview().findInstruments(member.isin()).instruments().stream().findFirst();
                Platform.runLater(() -> {
                    if (closed) return;
                    if (instrument.isEmpty()) status.setText(member.name() + ": beim Broker nicht gefunden.");
                    else workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument.get()));
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage()));
            }
        });
    }

    /** A watchlist with every member, resolved through the broker; unresolved members are reported, not invented. */
    private void createWatchlist(MarketIndex index) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für eine Watchlist mit Kursen mit dem Broker verbinden.");
            return;
        }
        Optional<IndexComposition> composition = directory == null ? Optional.empty() : directory.composition(index.isin());
        if (composition.isEmpty() || composition.get().members().isEmpty()) {
            status.setText("Zuerst die Mitglieder dieses Index erfassen.");
            return;
        }
        List<IndexMember> members = composition.get().members();
        status.setText("Watchlist „" + index.name() + "“ wird angelegt …");
        context.worker().execute(() -> {
            Watchlist list = context.watchlists().create(index.name());
            int resolved = 0;
            for (IndexMember member : members) {
                try {
                    Optional<Instrument> instrument = context.overview().findInstruments(member.isin()).instruments().stream().findFirst();
                    if (instrument.isEmpty()) continue;
                    Optional<Listing> listing = context.listingPreference().choose(instrument.get(), context.overview().listings(instrument.get()));
                    if (listing.isEmpty()) continue;
                    context.watchlists().add(list.id(), new WatchlistEntry(instrument.get().name(), listing.get(), "",
                            instrument.get().isin(), instrument.get().wkn()));
                    resolved++;
                } catch (RuntimeException ignored) {
                    // The member stays missing from the watchlist; the count below tells the user.
                }
                int done = resolved;
                Platform.runLater(() -> status.setText("Watchlist „" + index.name() + "“: " + done + " von " + members.size() + " Werten"));
            }
            int total = resolved;
            Platform.runLater(() -> {
                status.setText("Watchlist „" + index.name() + "“ angelegt: " + total + " von " + members.size() + " Werten aufgelöst");
                workspace.execute(new WorkspaceCommand.ShowTool("watchlist", true));
            });
        });
    }

    @Override public void close() {
        closed = true;
        events.close();
    }
}
