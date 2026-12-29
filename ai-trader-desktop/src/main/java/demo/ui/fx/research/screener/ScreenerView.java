package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.research.screener.EarningsMerge;
import com.aresstack.aitrader.application.research.screener.ScreenerEvents;
import com.aresstack.aitrader.application.research.screener.ScreenerRequests;
import com.aresstack.aitrader.application.research.screener.Screeners;
import com.aresstack.aitrader.application.research.screener.SymbolMatcher;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsInfo;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The hits of a stored screener profile: profile, active filters, hit count and the time of the
 * last valid run on top, the hit list with its earnings dates below. The list is the provider's
 * own result in the provider's order; quotes, charts and news come from the broker through the
 * assigned instrument. Selecting a hit sets the instrument of the linked windows.
 */
public final class ScreenerView extends BorderPane implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault());
    private static final DecimalFormat PRICE = new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    /** Columns shown in their own way; everything else of a run can be added on request. */
    private static final Set<String> STANDARD = Set.of("no.", "no", "#", "ticker", "symbol", "earnings", "earnings date");

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ScreenerDesk desk;
    private final Screeners screeners;
    private final ScreenerRequests requests = new ScreenerRequests();
    private final CompactComboBox<ScreenerProfile> profileChoice = new CompactComboBox<>(ScreenerProfile::name);
    private final Label filters = new Label();
    private final Label mode = new Label();
    private final Label warning = new Label();
    private final Label status = new Label();
    private final ObservableList<Hit> rows = FXCollections.observableArrayList();
    private final TableView<Hit> table = new TableView<>();
    private final MenuButton columns = new MenuButton("Spalten");
    private final MenuButton watchlist = new MenuButton("Zur Watchlist");
    private final Button refresh = new Button("Aktualisieren");
    private final Button open = new Button("Bei Finviz öffnen");
    private Runnable progressSubscription = () -> { };
    /** Id of the profile a computed run is under way for; null when none is. */
    private String computing;
    private final List<TableColumn<Hit, ?>> fixedColumns = new ArrayList<>();
    private final ChangeListener<ConnectionController.State> connectionListener;
    private ScreenerRun shown;
    private boolean updatingProfiles;
    private long resolveGeneration;
    private boolean closed;
    private Subscription boardSubscription;

    /** One row of the list: the screener's row plus what the broker knows about it. */
    public static final class Hit {
        private final ScreenerRow row;
        private SymbolLink link;
        private List<Instrument> candidates = List.of();
        private boolean searched;
        private Listing listing;
        private EarningsInfo earnings;
        private String exDividend = "";
        private HitIndustry industryInfo = HitIndustry.NONE;
        private String quote = "";
        private String quoteDetail = "";

        Hit(ScreenerRow row) {
            this.row = row;
        }

        public ScreenerRow row() {
            return row;
        }

        public Optional<SymbolLink> link() {
            return Optional.ofNullable(link);
        }

        public EarningsInfo earnings() {
            return earnings;
        }

        /** Industry of the stock from the sector comparison; empty when no board lists it. */
        public String industry() {
            return industryInfo.industry();
        }

        /** Day return of the stock minus that of its industry, e.g. "−3,5 PP"; "k. A." without a comparable pair. */
        public String industryGap() {
            return industryInfo.gap();
        }

        /** The next ex-dividend day from the event calendar as text; empty when none is known. */
        public String exDividend() {
            return exDividend;
        }

        public List<Instrument> candidates() {
            return candidates;
        }

        String name() {
            if (link != null) return link.name().isEmpty() ? link.instrumentId() : link.name();
            String prefix = row.company().isEmpty() ? "" : row.company() + " · ";
            if (!searched) return prefix + "noch nicht zugeordnet";
            if (candidates.size() > 1) return prefix + "mehrdeutig – bitte zuordnen";
            return prefix + "bei comdirect nicht gefunden – bitte zuordnen";
        }
    }

    public ScreenerView(DesktopContext context, FxWorkspace workspace) {
        this(context, workspace, ScreenerDesk.get());
    }

    public ScreenerView(DesktopContext context, FxWorkspace workspace, ScreenerDesk desk) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        this.screeners = desk.screeners();
        getStyleClass().add("screener-view");
        // A sector board arriving later fills the two industry columns of the hits already shown.
        if (context != null && context.research() != null) {
            boardSubscription = context.research().find(SectorBoards.class).map(boards -> boards.observe(view -> Platform.runLater(() -> {
                if (closed) return;
                rows.forEach(this::industry);
                table.refresh();
            }))).orElse(null);
        }

        profileChoice.setId("screener-profile");
        profileChoice.setTooltip(new Tooltip("Gespeichertes Screener-Profil"));
        profileChoice.setMaxWidth(Double.MAX_VALUE);
        profileChoice.valueProperty().addListener((observable, oldValue, profile) -> {
            if (!updatingProfiles) showProfile(profile);
        });

        refresh.setId("screener-refresh");
        refresh.getStyleClass().add("link-button");
        refresh.setOnAction(event -> refresh());
        open.setId("screener-open");
        open.getStyleClass().add("link-button");
        open.setTooltip(new Tooltip("Das Profil mit seinen Filtern im Browser anzeigen"));
        open.setOnAction(event -> selectedProfile().ifPresent(profile -> browse(screeners.port(profile).link(profile))));
        watchlist.setId("screener-watchlist");
        watchlist.getStyleClass().add("link-button");
        watchlist.setTooltip(new Tooltip("Ausgewählte Treffer vormerken. Ein späterer Abruf entfernt nichts aus der Watchlist."));
        watchlist.setOnShowing(event -> fillWatchlistMenu());
        watchlist.getItems().add(new MenuItem("…"));
        columns.setId("screener-columns");
        columns.getStyleClass().add("link-button");
        columns.setTooltip(new Tooltip("Weitere Spalten des Screeners einblenden"));
        MenuButton more = new MenuButton("Profil");
        more.setId("screener-menu");
        more.getStyleClass().add("link-button");
        more.getItems().addAll(item("Tabelle einfügen …", this::showImportDialog), new SeparatorMenuItem(),
                item("Neues Profil aus Finviz-Link …", this::showLinkDialog),
                item("Profil kopieren und Filter ändern …", () -> showProfileDialog(true)),
                item("Profil selbst berechnen (Kopie ohne Finviz)", this::copyAsComputed),
                item("Profil bearbeiten …", () -> showProfileDialog(false)),
                item("Profil löschen", this::deleteProfile), new SeparatorMenuItem(),
                item("Finviz-Exportzugang …", this::showAccessDialog));
        FlowPane actions = new FlowPane(6, 2, refresh, open, watchlist, columns, more);
        actions.setAlignment(Pos.CENTER_LEFT);

        filters.setId("screener-filters");
        filters.getStyleClass().add("caption");
        filters.setWrapText(true);
        mode.setId("screener-mode");
        mode.getStyleClass().add("caption");
        mode.setWrapText(true);
        warning.setId("screener-warning");
        warning.getStyleClass().addAll("caption", "price-down");
        warning.setWrapText(true);
        warning.setVisible(false);
        warning.setManaged(false);
        VBox top = new VBox(3, profileChoice, actions, filters, mode, warning);
        top.setPadding(new Insets(4, 6, 4, 6));
        top.setFillWidth(true);
        setTop(top);

        configureTable();
        setCenter(table);
        status.setId("screener-status");
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setWrapText(true);
        setBottom(status);

        connectionListener = (observable, oldValue, state) -> {
            if (state == ConnectionController.State.CONNECTED) resolve();
        };
        if (context != null && context.connection() != null) context.connection().stateProperty().addListener(connectionListener);
        // A computed run reads several hundred price histories; the status line shows how far it is.
        progressSubscription = desk.onProgress(update -> Platform.runLater(() -> {
            if (closed || computing == null || update.done() >= update.total()) return;
            if (!selectedProfile().map(ScreenerProfile::id).filter(computing::equals).isPresent()) return;
            status.setText("Kurshistorien werden gelesen: " + (update.done() + 1) + " von " + update.total() + " · " + update.label());
        }));
        loadProfiles(null);
        // A KeePass database unlocked later switches the screener to direct access without a restart.
        if (desk.access() != null) desk.access().onChange(() -> Platform.runLater(this::updateMode));
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    // ----------------------------------------------------------------------------------- table

    private void configureTable() {
        table.setId("screener-hits");
        SortedList<Hit> sorted = new SortedList<>(rows);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setPlaceholder(new Label("Noch kein Stand. „Aktualisieren“ übernimmt die Treffer."));

        TableColumn<Hit, Number> rank = new TableColumn<>("#");
        rank.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().row.rank()));
        rank.setPrefWidth(34);
        TableColumn<Hit, String> ticker = text("Ticker", hit -> hit.row.symbol(), 58);
        TableColumn<Hit, String> name = text("Unternehmen", Hit::name, 180);
        name.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                Hit hit = empty || getTableRow() == null ? null : getTableRow().getItem();
                setText(empty ? null : value);
                setTooltip(hit == null ? null : new Tooltip(hit.link == null
                        ? "Rechtsklick: „Instrument zuordnen …“. Ohne Zuordnung gibt es keinen Chart und keine Nachrichten."
                        : hit.link.name() + " · ISIN " + hit.link.isin() + " · " + hit.link.origin().label()));
            }
        });
        TableColumn<Hit, Hit> earnings = new TableColumn<>("Earnings");
        earnings.setId("screener-earnings");
        earnings.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        earnings.setComparator(Comparator.comparing((Hit hit) -> hit.earnings == null ? null : hit.earnings.date(),
                Comparator.nullsLast(Comparator.naturalOrder())));
        earnings.setPrefWidth(430);
        earnings.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(Hit hit, boolean empty) {
                super.updateItem(hit, empty);
                if (empty || hit == null || hit.earnings == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                String ex = hit.exDividend;
                setText(EarningsMerge.describe(hit.earnings, today()) + (ex.isEmpty() ? "" : " · " + ex));
                setTooltip(new Tooltip(EarningsMerge.explain(hit.earnings, today())
                        + (ex.isEmpty() ? "" : "\n" + ex + ": Ab diesem Tag wird die Aktie ohne Dividende gehandelt.")));
            }
        });
        TableColumn<Hit, String> quote = text("Kurs (comdirect)", hit -> hit.quote, 190);
        quote.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                Hit hit = empty || getTableRow() == null ? null : getTableRow().getItem();
                setText(empty ? null : value);
                setTooltip(hit == null || hit.quoteDetail.isEmpty() ? null : new Tooltip(hit.quoteDetail));
            }
        });
        TableColumn<Hit, String> industry = text("Branche", hit -> hit.industryInfo.industry(), 150);
        industry.setId("screener-industry");
        TableColumn<Hit, Hit> gap = new TableColumn<>("Abstand zur Branche");
        gap.setId("screener-industry-gap");
        gap.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        gap.setComparator(Comparator.comparing((Hit hit) -> hit.industryInfo.points(), Comparator.nullsLast(Comparator.naturalOrder())));
        gap.setPrefWidth(130);
        gap.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(Hit hit, boolean empty) {
                super.updateItem(hit, empty);
                setText(empty || hit == null ? null : hit.industryInfo.gap());
                setTooltip(empty || hit == null || hit.industryInfo.detail().isEmpty() ? null : new Tooltip(hit.industryInfo.detail()));
            }
        });
        fixedColumns.addAll(List.of(rank, ticker, name, earnings, quote, industry, gap));
        table.getColumns().setAll(fixedColumns);

        table.setRowFactory(view -> {
            TableRow<Hit> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && row.getItem() != null) {
                    openPanel(row.getItem(), PanelKind.CHART);
                }
            });
            MenuItem chart = item("Chart öffnen", () -> Optional.ofNullable(row.getItem()).ifPresent(hit -> openPanel(hit, PanelKind.CHART)));
            MenuItem news = item("Nachrichten öffnen", () -> Optional.ofNullable(row.getItem()).ifPresent(hit -> openPanel(hit, PanelKind.NEWS)));
            MenuItem assign = item("Instrument zuordnen …", () -> Optional.ofNullable(row.getItem()).ifPresent(this::showAssignDialog));
            MenuItem unassign = item("Zuordnung lösen", () -> Optional.ofNullable(row.getItem()).ifPresent(this::unassign));
            row.setContextMenu(new ContextMenu(chart, news, new SeparatorMenuItem(), assign, unassign));
            return row;
        });
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, hit) -> {
            // One selected hit sets the instrument of the linked windows: chart, news and finders follow.
            if (hit != null && hit.link != null && workspace != null && table.getSelectionModel().getSelectedItems().size() == 1) {
                workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, hit.link.instrumentId()));
            }
            // The other research views (sectors, map, calendar) follow the selected stock.
            if (hit != null && context != null && context.research() != null) context.research().focus().symbol(hit.row.symbol());
        });
        InstrumentDrag.source(table, () -> Optional.ofNullable(table.getSelectionModel().getSelectedItem())
                .filter(hit -> hit.link != null).map(hit -> InstrumentTransfer.byId(hit.link.instrumentId(), hit.link.name())));
    }

    private static TableColumn<Hit, String> text(String title, Function<Hit, String> value, double width) {
        TableColumn<Hit, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    /** The run's other columns the profile asks for, and the menu to choose them. */
    private void rebuildExtraColumns() {
        ScreenerProfile profile = selectedProfile().orElse(null);
        List<String> available = shown == null ? List.of()
                : shown.columns().stream().filter(column -> !STANDARD.contains(column.toLowerCase(Locale.ROOT))).toList();
        List<TableColumn<Hit, ?>> all = new ArrayList<>(fixedColumns);
        // A computed run's own figures are what the list is about: they follow the company name.
        // Without a broker symbol such a row is listed under its ISIN, which needs more room.
        boolean computed = shown != null && shown.mode() == com.aresstack.aitrader.domain.research.screener.ScreenerTable.Access.COMPUTED;
        fixedColumns.get(1).setPrefWidth(computed ? 112 : 58);
        fixedColumns.get(3).setPrefWidth(computed ? 240 : 430);
        int[] insertAt = {computed ? 3 : -1};
        columns.getItems().clear();
        for (String column : available) {
            boolean visible = profile != null && profile.extraColumns().contains(column);
            CheckMenuItem toggle = new CheckMenuItem(column);
            toggle.setSelected(visible);
            toggle.setOnAction(event -> toggleColumn(column, toggle.isSelected()));
            columns.getItems().add(toggle);
            if (visible) {
                TableColumn<Hit, String> extra = text(column, hit -> hit.row.cells().getOrDefault(column, ""), computed ? 118 : 76);
                extra.setId("screener-extra-" + column);
                if (insertAt[0] < 0) all.add(extra);
                else all.add(insertAt[0]++, extra);
            }
        }
        if (available.isEmpty()) {
            MenuItem none = new MenuItem("Der Stand enthält keine weiteren Spalten");
            none.setDisable(true);
            columns.getItems().add(none);
        }
        table.getColumns().setAll(all);
    }

    private void toggleColumn(String column, boolean visible) {
        selectedProfile().ifPresent(profile -> {
            List<String> extra = new ArrayList<>(profile.extraColumns());
            extra.remove(column);
            if (visible) extra.add(column);
            ScreenerProfile updated = screeners.save(profile.withExtraColumns(extra));
            loadProfiles(updated.id());
        });
    }

    // -------------------------------------------------------------------------------- profiles

    private Optional<ScreenerProfile> selectedProfile() {
        return Optional.ofNullable(profileChoice.getValue());
    }

    /** Reload the stored profiles and select one; the first when the id is unknown. */
    private void loadProfiles(String selectId) {
        List<ScreenerProfile> profiles = screeners.profiles();
        String wanted = selectId != null ? selectId : selectedProfile().map(ScreenerProfile::id).orElse(null);
        updatingProfiles = true;
        profileChoice.getItems().setAll(profiles);
        ScreenerProfile next = profiles.stream().filter(profile -> profile.id().equals(wanted)).findFirst()
                .orElse(profiles.isEmpty() ? null : profiles.get(0));
        profileChoice.setValue(next);
        updatingProfiles = false;
        showProfile(next);
    }

    private void showProfile(ScreenerProfile profile) {
        requests.select(profile == null ? "" : profile.id());
        warn("");
        if (profile == null) {
            filters.setText("Kein Profil. Über „Profil“ lässt sich eines aus einem Finviz-Link anlegen.");
            mode.setText("");
            show(null);
            return;
        }
        ScreenerPort.Description description = screeners.port(profile).describe(profile);
        filters.setText("Filter (" + description.filters().size() + ", gelten gemeinsam): " + String.join(" · ", description.filters())
                + (description.view().isEmpty() ? "" : "\nAnsicht: " + description.view())
                + (description.order().isEmpty() ? "" : " · Sortierung: " + description.order()));
        updateMode();
        show(screeners.latest(profile.id()).orElse(null));
    }

    private void updateMode() {
        ScreenerPort port = screeners.port(selectedProfile().orElse(null));
        open.setVisible(port.hasPage());
        open.setManaged(port.hasPage());
        open.setText("Bei " + port.providerName() + " öffnen");
        if (!port.hasPage()) {
            mode.setText("Eigene Berechnung: Indexmitglieder aus der Marktübersicht, Tageskurse über die Brokerverbindung, ohne Finviz. "
                    + "Der erste Lauf liest die Kurshistorien aller Mitglieder und dauert einige Minuten, spätere Läufe nur die neuen Tage.");
            refresh.setTooltip(new Tooltip("Treffer aus den Tageskursen neu berechnen"));
            return;
        }
        boolean direct = port.directAccess();
        mode.setText(direct ? "Direkter Abruf über den Finviz-Export."
                : "Manueller Modus: „Aktualisieren“ öffnet das Profil im Browser; die kopierte Tabelle wird hier eingefügt.");
        refresh.setTooltip(new Tooltip(direct ? "Treffer über den Finviz-Export neu abrufen"
                : "Profil im Browser öffnen und die kopierte Ergebnistabelle einfügen"));
    }

    /** A new profile from a screener link; the link's personal preset is not stored. */
    void createProfileFromLink(String name, String link) {
        try {
            loadProfiles(screeners.createFromLink(name, link).id());
        } catch (RuntimeException invalid) {
            warn(invalid.getMessage() == null ? "Der Link konnte nicht gelesen werden." : invalid.getMessage());
        }
    }

    /** Store the selected profile's screener under a new name with other filters, or change it in place. */
    void saveProfile(boolean copy, String name, String filterCodes) {
        selectedProfile().ifPresent(profile -> {
            List<String> codes = Arrays.stream(filterCodes.split("[,;\\s]+")).filter(code -> !code.isBlank()).toList();
            try {
                ScreenerProfile saved = copy ? screeners.createFrom(profile, name, codes)
                        : screeners.save(profile.rename(name).withFilters(codes));
                loadProfiles(saved.id());
            } catch (RuntimeException invalid) {
                warn(invalid.getMessage() == null ? "Das Profil konnte nicht gespeichert werden." : invalid.getMessage());
            }
        });
    }

    private void deleteProfile() {
        selectedProfile().ifPresent(profile -> {
            screeners.delete(profile.id());
            loadProfiles(null);
        });
    }

    // ------------------------------------------------------------------------------------ runs

    /** Direct access runs right away; otherwise the profile opens in the browser and the table is pasted. */
    public void refresh() {
        Optional<ScreenerProfile> profile = selectedProfile();
        if (profile.isEmpty()) return;
        ScreenerPort port = screeners.port(profile.get());
        if (!port.hasPage()) {
            run(profile.get(), () -> screeners.refresh(profile.get()), "Treffer werden berechnet …", desk.computing(), true);
            return;
        }
        if (!port.directAccess()) {
            browse(port.link(profile.get()));
            showImportDialog();
            return;
        }
        run(profile.get(), () -> screeners.refresh(profile.get()), "Treffer werden bei Finviz abgerufen …");
    }

    /** The selected profile's filters as a profile the application computes itself. */
    void copyAsComputed() {
        selectedProfile().ifPresent(profile -> {
            try {
                String name = profile.name().replace(" (eigene Berechnung)", "") + " (eigene Berechnung)";
                loadProfiles(screeners.createFor(com.aresstack.aitrader.analysis.research.screener.LocalScreener.PROVIDER, profile, name).id());
            } catch (RuntimeException invalid) {
                warn(invalid.getMessage() == null ? "Das Profil lässt sich nicht selbst berechnen." : invalid.getMessage());
            }
        });
    }

    /** Take over tables copied from the provider's page for the selected profile. */
    public void importText(String text, boolean confirmedEmpty) {
        selectedProfile().ifPresent(profile -> run(profile, () -> screeners.importTable(profile, text, confirmedEmpty),
                "Eingefügte Tabelle wird gelesen …"));
    }

    private void run(ScreenerProfile profile, java.util.function.Supplier<Screeners.Outcome> work, String progress) {
        run(profile, work, progress, context.worker(), false);
    }

    private void run(ScreenerProfile profile, java.util.function.Supplier<Screeners.Outcome> work, String progress,
                     java.util.concurrent.Executor executor, boolean computed) {
        ScreenerRequests.Ticket ticket = requests.begin(profile.id());
        status.setText(progress);
        refresh.setDisable(true);
        if (computed) computing = profile.id();
        executor.execute(() -> {
            Screeners.Outcome outcome;
            try {
                outcome = work.get();
            } catch (RuntimeException failure) {
                outcome = new Screeners.Outcome(false, screeners.latest(profile.id()),
                        "Der Abruf ist fehlgeschlagen. Der letzte gültige Stand bleibt erhalten.");
            }
            Screeners.Outcome result = outcome;
            Platform.runLater(() -> {
                // A run that ends after the user moved on belongs to its own profile, not to this view.
                if (closed) return;
                refresh.setDisable(false);
                if (profile.id().equals(computing)) computing = null;
                if (!requests.current(ticket)) {
                    // The run belongs to a profile that is no longer shown; the line of this one comes back.
                    updateStatus();
                    return;
                }
                if (result.accepted()) {
                    warn("");
                    show(result.current().orElse(null));
                } else {
                    warn(result.message());
                    updateStatus();
                }
            });
        });
    }

    private void warn(String message) {
        boolean visible = message != null && !message.isBlank();
        warning.setText(visible ? "⚠ " + message : "");
        warning.setVisible(visible);
        warning.setManaged(visible);
    }

    /** The shared event calendar, when the events feature is installed. */
    private Optional<EventCalendar> calendar() {
        return context == null || context.research() == null ? Optional.empty() : context.research().find(EventCalendar.class);
    }

    /**
     * The report date of a row. With the event calendar it is the calendar's view across all sources, so that
     * screener and calendar show the same event; without it the broker's date and the screener's value are merged here.
     */
    private EarningsInfo earnings(ScreenerRow row, String isin, Optional<EarningsDate> broker) {
        EarningsInfo own = EarningsMerge.merge(broker, desk.brokerEarnings().sourceName(), row.earnings(),
                screeners.port(selectedProfile().orElse(null)).providerName(), today());
        if (broker.isPresent()) return own;
        try {
            String raw = row.earnings() == null ? "" : row.earnings().raw();
            return calendar().flatMap(calendar -> ScreenerEvents.fromCalendar(calendar, row.symbol(), isin, raw, desk.clock().instant()))
                    .orElse(own);
        } catch (RuntimeException unavailable) {
            return own;
        }
    }

    /** Industry and the gap to it, when the sector comparison is installed and one of its boards lists the stock. */
    private void industry(Hit hit) {
        try {
            hit.industryInfo = context == null || context.research() == null ? HitIndustry.NONE
                    : context.research().find(SectorBoards.class).map(boards -> HitIndustry.of(boards, hit.row.symbol())).orElse(HitIndustry.NONE);
        } catch (RuntimeException unavailable) {
            // The list works without the sector comparison; the two columns stay empty.
            hit.industryInfo = HitIndustry.NONE;
        }
    }

    /**
     * The trading day a row's figures belong to. A computed row states the day of its bar, which
     * may lie before the run when stored prices were used; otherwise the day of the run counts.
     */
    private LocalDate tradingDay(ScreenerRow row) {
        String session = row.cells().get(com.aresstack.aitrader.analysis.research.screener.LocalScreener.SESSION);
        if (shown != null && shown.mode() == com.aresstack.aitrader.domain.research.screener.ScreenerTable.Access.COMPUTED && session != null) {
            try {
                return LocalDate.parse(session, DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            } catch (RuntimeException unreadable) {
                return null;
            }
        }
        return shown == null ? null : ScreenerEvents.tradingDayOf(shown.retrievedAt());
    }

    private String exDividend(ScreenerRow row, String isin) {
        try {
            LocalDate day = tradingDay(row);
            return calendar().map(calendar -> ScreenerEvents.exDividendOn(calendar, row.symbol(), isin, row.company(), desk.clock().instant(), day))
                    .orElse("");
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    private void show(ScreenerRun run) {
        shown = run;
        List<Hit> hits = new ArrayList<>();
        if (run != null) {
            for (ScreenerRow row : run.rows()) {
                Hit hit = new Hit(row);
                hit.link = screeners.link(row).orElse(null);
                // A computed row knows its ISIN before it is assigned to a broker instrument.
                String isin = hit.link == null ? row.cells().getOrDefault("ISIN", "") : hit.link.isin();
                hit.earnings = earnings(row, isin, Optional.empty());
                hit.exDividend = exDividend(row, isin);
                industry(hit);
                hits.add(hit);
            }
        }
        table.getSortOrder().clear();
        rows.setAll(hits);
        table.setPlaceholder(new Label(run == null ? "Noch kein Stand. „Aktualisieren“ übernimmt die Treffer."
                : "Der Screener hatte bei der letzten Übernahme keine Treffer."));
        rebuildExtraColumns();
        updateStatus();
        resolve();
    }

    private void updateStatus() {
        if (shown == null) {
            status.setText("Noch kein übernommener Stand.");
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append(shown.rows().size()).append(" Treffer · übernommen ").append(STAMP.format(shown.retrievedAt()))
                .append(" · ").append(shown.mode().label()).append(" · ")
                .append(shown.dataAsOf().isEmpty() ? "Datenstand von " + screeners.port(selectedProfile().orElse(null)).providerName() + " nicht angegeben" : "Datenstand " + shown.dataAsOf());
        long open = rows.stream().filter(hit -> hit.link == null).count();
        if (open > 0) text.append(" · ").append(open).append(" ohne Zuordnung");
        selectedProfile().filter(profile -> !profile.filters().equals(shown.filters()))
                .ifPresent(profile -> text.append(" · Stand stammt von anderen Filtern als das Profil jetzt"));
        for (String note : shown.notes()) text.append(" · ").append(note);
        status.setText(text.toString());
    }

    private LocalDate today() {
        return LocalDate.now(desk.clock().withZone(EarningsDate.US_MARKET));
    }

    // ------------------------------------------------------------------------------ instruments

    private boolean connected() {
        return context != null && context.overview() != null && context.connection() != null
                && context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /**
     * Assign hits to broker instruments and load the broker's quote and earnings date for them.
     * Runs on the worker; a newer run or profile makes an older pass stop.
     */
    private void resolve() {
        long generation = ++resolveGeneration;
        if (!connected() || rows.isEmpty()) return;
        List<Hit> hits = List.copyOf(rows);
        Optional<ScreenerProfile> profile = selectedProfile();
        context.worker().execute(() -> {
            Set<String> universe = profile.map(this::universe).orElse(Set.of());
            for (Hit hit : hits) {
                if (closed || generation != resolveGeneration) return;
                try {
                    resolve(hit, universe);
                } catch (RuntimeException failure) {
                    // One unresolved hit must not hide the others; it stays open for manual assignment.
                }
                Platform.runLater(() -> {
                    if (generation != resolveGeneration) return;
                    table.refresh();
                    updateStatus();
                });
            }
        });
    }

    private void resolve(Hit hit, Set<String> universe) {
        SymbolLink link = hit.link;
        List<Instrument> candidates = hit.candidates;
        if (link == null) {
            SymbolMatcher.Match match = SymbolMatcher.match(hit.row, context.overview().findInstruments(hit.row.symbol()).instruments(), universe);
            candidates = match.candidates();
            if (match.link().isPresent()) {
                link = match.link().get();
                screeners.assign(link);
            }
        }
        Listing listing = null;
        String quote = "";
        String detail = "";
        EarningsInfo earnings = hit.earnings;
        String exDividend = hit.exDividend;
        if (link != null) {
            Optional<Instrument> instrument = context.overview().instrument(link.instrumentId());
            if (instrument.isPresent()) {
                listing = context.listingPreference().choose(instrument.get(), context.overview().listings(instrument.get())).orElse(null);
            }
            if (listing != null) {
                try {
                    MarketDataSnapshot snapshot = context.overview().marketData(listing);
                    if (snapshot != null && snapshot.last().isPresent()) {
                        MarketDataSnapshot.Quote last = snapshot.last().get();
                        quote = price(last.price()) + " " + listing.currency() + (last.time() == null ? "" : " · " + TIME.format(last.time()));
                        detail = "Letzter Kurs an " + listing + (last.time() == null ? ", Kurszeit unbekannt" : ", Kurszeit " + STAMP.format(last.time()))
                                + "\nKursqualität laut comdirect: " + snapshot.quality()
                                + "\nDer Kurs kam nach dem Screener-Lauf; er ändert die Trefferliste nicht.";
                    }
                } catch (RuntimeException unavailable) {
                    quote = "kein Kurs";
                }
            }
            String isin = link.isin();
            if (!isin.isBlank()) {
                earnings = earnings(hit.row, isin, desk.brokerEarnings().earnings(isin));
                exDividend = exDividend(hit.row, isin);
            }
        }
        SymbolLink assigned = link;
        List<Instrument> offered = candidates;
        Listing chosen = listing;
        String quoteText = quote;
        String quoteDetail = detail;
        EarningsInfo merged = earnings;
        String exDay = exDividend;
        Platform.runLater(() -> {
            hit.searched = true;
            if (hit.link == null) hit.link = assigned;
            hit.candidates = offered;
            hit.listing = chosen;
            hit.quote = quoteText;
            hit.quoteDetail = quoteDetail;
            hit.earnings = merged;
            hit.exDividend = exDay;
        });
    }

    /** ISINs of the index the profile is restricted to, from the collected index members. */
    private Set<String> universe(ScreenerProfile profile) {
        String name = compact(screeners.port(profile).describe(profile).universe());
        if (name.isEmpty() || context.indices() == null) return Set.of();
        Optional<MarketIndex> index = context.indices().catalog().indexes().stream()
                .filter(candidate -> compact(candidate.name()).startsWith(name))
                .min(Comparator.comparingInt(candidate -> candidate.name().length()));
        Set<String> isins = new HashSet<>();
        index.flatMap(value -> context.indices().composition(value.isin())).map(IndexComposition::members).orElse(List.of())
                .stream().map(IndexMember::isin).forEach(isin -> isins.add(isin.toUpperCase(Locale.ROOT)));
        return isins;
    }

    private static String compact(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String price(BigDecimal value) {
        synchronized (PRICE) {
            return PRICE.format(value);
        }
    }

    private void openPanel(Hit hit, PanelKind kind) {
        if (hit.link == null) {
            status.setText(hit.row.symbol() + " ist noch keinem comdirect-Instrument zugeordnet (Rechtsklick: „Instrument zuordnen …“).");
            return;
        }
        if (workspace != null) workspace.execute(new WorkspaceCommand.OpenInstrumentPanel(kind, null, null, hit.link.instrumentId()));
    }

    /** The user's choice; it replaces an automatic assignment and is kept for later runs. */
    void assign(Hit hit, Instrument instrument) {
        SymbolLink link = SymbolMatcher.link(hit.row, instrument, SymbolLink.Origin.MANUAL);
        screeners.assign(link);
        hit.link = link;
        hit.listing = null;
        table.refresh();
        updateStatus();
        resolve();
    }

    private void unassign(Hit hit) {
        screeners.unassign(hit.row);
        hit.link = null;
        hit.listing = null;
        hit.quote = "";
        hit.quoteDetail = "";
        table.refresh();
        updateStatus();
    }

    // -------------------------------------------------------------------------------- watchlist

    private void fillWatchlistMenu() {
        watchlist.getItems().clear();
        if (context == null || context.watchlists() == null) return;
        for (Watchlist list : context.watchlists().all()) {
            if (list.index().isPresent()) continue;
            watchlist.getItems().add(item(list.name(), () -> addToWatchlist(list.id())));
        }
        watchlist.getItems().add(new SeparatorMenuItem());
        watchlist.getItems().add(item("Neue Watchlist „Screener“", () -> addToWatchlist(context.watchlists().create("Screener").id())));
    }

    /**
     * Add the selected hits to a watchlist. Entries are only ever added: a later run that no
     * longer contains a hit leaves the watchlist as it is.
     */
    void addToWatchlist(String watchlistId) {
        List<Hit> chosen = List.copyOf(table.getSelectionModel().getSelectedItems());
        if (chosen.isEmpty()) {
            status.setText("Bitte zuerst einen oder mehrere Treffer auswählen.");
            return;
        }
        if (!connected()) {
            status.setText("Für die Watchlist mit dem Broker verbinden: Der Handelsplatz kommt von comdirect.");
            return;
        }
        context.worker().execute(() -> {
            int added = 0, present = 0, skipped = 0;
            for (Hit hit : chosen) {
                SymbolLink link = hit.link;
                if (link == null) {
                    skipped++;
                    continue;
                }
                try {
                    Listing listing = hit.listing;
                    if (listing == null) {
                        Optional<Instrument> instrument = context.overview().instrument(link.instrumentId());
                        listing = instrument.flatMap(value -> context.listingPreference().choose(value, context.overview().listings(value))).orElse(null);
                    }
                    if (listing == null) {
                        skipped++;
                        continue;
                    }
                    context.watchlists().add(watchlistId, new WatchlistEntry(link.name(), listing, "", link.isin(), link.wkn()));
                    added++;
                } catch (IllegalArgumentException alreadyThere) {
                    present++;
                } catch (RuntimeException failure) {
                    skipped++;
                }
            }
            String name = context.watchlists().find(watchlistId).map(Watchlist::name).orElse("Watchlist");
            String text = added + " zur Watchlist „" + name + "“ hinzugefügt" + (present > 0 ? ", " + present + " bereits enthalten" : "")
                    + (skipped > 0 ? ", " + skipped + " ohne Zuordnung oder Handelsplatz übersprungen" : "") + ".";
            Platform.runLater(() -> {
                if (!closed) status.setText(text);
            });
        });
    }

    // --------------------------------------------------------------------------------- dialogs

    private void showImportDialog() {
        if (selectedProfile().isEmpty()) return;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Tabelle einfügen (manueller Modus)");
        Label hint = new Label("So geht es: Im Browser die Ergebnistabelle von der Kopfzeile (No., Ticker, …) bis zur letzten Zeile markieren, "
                + "kopieren und hier einfügen. Bei mehreren Ergebnisseiten jede Seite nacheinander einfügen. "
                + "Die Zeile mit der Trefferzahl (z. B. „#1 / 4 Total“) darf mitkopiert werden; dann wird die Vollständigkeit geprüft.");
        hint.setWrapText(true);
        hint.setMaxWidth(560);
        TextArea text = new TextArea();
        text.setId("screener-paste");
        text.setPromptText("Kopierte Tabelle mit Kopfzeile");
        text.setPrefRowCount(12);
        Button paste = new Button("Aus Zwischenablage einfügen");
        paste.setOnAction(event -> {
            String content = Clipboard.getSystemClipboard().getString();
            if (content != null) text.appendText((text.getText().isEmpty() || text.getText().endsWith("\n") ? "" : "\n") + content);
        });
        CheckBox empty = new CheckBox("Der Screener zeigt aktuell keine Treffer");
        empty.setId("screener-confirm-empty");
        VBox box = new VBox(8, hint, text, paste, empty);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ((Button) dialog.getDialogPane().lookupButton(ButtonType.OK)).setText("Übernehmen");
        Dialogs.decorate(dialog);
        if (getScene() != null) dialog.initOwner(getScene().getWindow());
        dialog.showAndWait().filter(button -> button == ButtonType.OK).ifPresent(button -> importText(text.getText(), empty.isSelected()));
    }

    private void showLinkDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Neues Profil aus Finviz-Link");
        TextField name = new TextField();
        name.setPromptText("Name des Profils");
        TextField link = new TextField();
        link.setPromptText("https://finviz.com/screener/stocks?f=…");
        link.setPrefColumnCount(48);
        Label hint = new Label("Übernommen werden Filter, Ansicht und Sortierung. Eine persönliche Preset-Nummer im Link wird nicht gespeichert.");
        hint.setWrapText(true);
        hint.setMaxWidth(520);
        VBox box = new VBox(8, name, link, hint);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (getScene() != null) dialog.initOwner(getScene().getWindow());
        dialog.showAndWait().filter(button -> button == ButtonType.OK).ifPresent(button -> createProfileFromLink(name.getText(), link.getText()));
    }

    private void showProfileDialog(boolean copy) {
        Optional<ScreenerProfile> profile = selectedProfile();
        if (profile.isEmpty()) return;
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(copy ? "Profil kopieren und Filter ändern" : "Profil bearbeiten");
        TextField name = new TextField(copy ? profile.get().name() + " (Kopie)" : profile.get().name());
        TextArea codes = new TextArea(String.join("\n", profile.get().filters()));
        codes.setPrefRowCount(7);
        Label hint = new Label("Ein Finviz-Filtercode je Zeile, alle gelten gemeinsam. Beispiel: ta_rsi_os30 statt ta_rsi_os40 "
                + "für RSI unter 30. Die Codes stehen im Link des Screeners hinter „f=“.");
        hint.setWrapText(true);
        hint.setMaxWidth(520);
        VBox box = new VBox(8, name, codes, hint);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (getScene() != null) dialog.initOwner(getScene().getWindow());
        dialog.showAndWait().filter(button -> button == ButtonType.OK).ifPresent(button -> saveProfile(copy, name.getText(), codes.getText()));
    }

    private void showAccessDialog() {
        if (desk.access() == null) return;
        FinvizAccessSettings settings = desk.access();
        FinvizAccess current = settings.get();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Finviz-Exportzugang");
        Label hint = new Label("Nur mit Finviz Elite: Das persönliche Token steht bei Finviz unter „API and Exports“. "
                + "Ohne Token arbeitet der Screener im manuellen Modus mit der im Browser kopierten Tabelle; ein Abonnement ist nicht nötig. "
                + "Das Token liegt ausschließlich in KeePass, als Passwort des genannten Eintrags. Hier eingetragen, wird es dort gespeichert; "
                + "du kannst den Eintrag auch selbst in KeePass anlegen und das Feld leer lassen. "
                + "Gesendet wird es nur an die Export-Adresse.");
        hint.setWrapText(true);
        hint.setMaxWidth(520);
        TextField address = new TextField(current.exportAddress());
        TextField entry = new TextField(settings.entry());
        entry.setId("finviz-keepass-entry");
        PasswordField token = new PasswordField();
        token.setId("finviz-token");
        token.setPromptText(current.available() ? "In KeePass vorhanden (leer = unverändert)" : "Token (leer = aus dem KeePass-Eintrag lesen)");
        javafx.scene.control.Hyperlink tokenPage = demo.ui.fx.ui.KeyPage.link();
        tokenPage.setId("finviz-token-page");
        tokenPage.setMaxWidth(520);
        demo.ui.fx.ui.KeyPage.show(tokenPage, current.available() ? java.util.Optional.empty() : java.util.Optional.of(demo.ui.fx.ui.KeyPage.FINVIZ));
        VBox box = new VBox(8, hint, new Label("Export-Adresse"), address, new Label("KeePass-Eintrag"), entry, new Label("Token"), token, tokenPage);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Dialogs.decorate(dialog);
        if (getScene() != null) dialog.initOwner(getScene().getWindow());
        dialog.showAndWait().filter(button -> button == ButtonType.OK)
                .ifPresent(button -> saveAccess(address.getText(), entry.getText(), token.getText()));
    }

    /** Store the access off the UI thread, because KeePass is asked. */
    void saveAccess(String address, String entry, String token) {
        Thread thread = new Thread(() -> {
            String problem = "";
            try {
                desk.access().save(address, entry, token);
            } catch (RuntimeException failure) {
                problem = failure.getMessage() == null ? "Der Zugang konnte nicht gespeichert werden." : failure.getMessage();
            }
            String message = problem;
            Platform.runLater(() -> {
                updateMode();
                if (!message.isEmpty()) status.setText(message);
            });
        }, "finviz-access-save");
        thread.setDaemon(true);
        thread.start();
    }

    private record Choice(Instrument instrument) {
        @Override public String toString() {
            return instrument.name() + (instrument.isin().isBlank() ? "" : " · " + instrument.isin())
                    + (instrument.wkn().isBlank() ? "" : " · WKN " + instrument.wkn()) + (instrument.type().isBlank() ? "" : " · " + instrument.type());
        }
    }

    private void showAssignDialog(Hit hit) {
        if (!connected()) {
            status.setText("Für die Zuordnung mit dem Broker verbinden.");
            return;
        }
        TextInputDialog query = new TextInputDialog(hit.row.company().isEmpty() ? hit.row.symbol() : hit.row.company());
        query.setTitle(hit.row.symbol() + " zuordnen");
        query.setHeaderText("Suchbegriff für die comdirect-Suche (Name, WKN oder ISIN)");
        Dialogs.decorate(query);
        if (getScene() != null) query.initOwner(getScene().getWindow());
        Optional<String> text = query.showAndWait().filter(value -> !value.isBlank());
        if (text.isEmpty()) return;
        context.worker().execute(() -> {
            List<Instrument> found;
            try {
                found = context.overview().findInstruments(text.get().strip()).instruments();
            } catch (RuntimeException failure) {
                found = List.of();
            }
            List<Instrument> results = found;
            Platform.runLater(() -> {
                if (closed) return;
                if (results.isEmpty()) {
                    status.setText("Die comdirect-Suche nach „" + text.get() + "“ hat nichts gefunden.");
                    return;
                }
                List<Choice> choices = results.stream().map(Choice::new).toList();
                ChoiceDialog<Choice> dialog = new ChoiceDialog<>(choices.get(0), choices);
                dialog.setTitle(hit.row.symbol() + " zuordnen");
                dialog.setHeaderText("Welches Instrument ist " + hit.row.symbol() + "?");
                Dialogs.decorate(dialog);
                if (getScene() != null) dialog.initOwner(getScene().getWindow());
                dialog.showAndWait().ifPresent(choice -> assign(hit, choice.instrument()));
            });
        });
    }

    /** Open the provider's page in the system browser; nothing happens without a desktop. */
    private static void browse(String url) {
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (Exception ignored) {
                // Without a browser the paste dialog still explains what to do.
            }
        }, "screener-browse");
        opener.setDaemon(true);
        opener.start();
    }

    @Override public void close() {
        closed = true;
        if (boardSubscription != null) boardSubscription.close();
        resolveGeneration++;
        if (context != null && context.connection() != null) context.connection().stateProperty().removeListener(connectionListener);
        progressSubscription.run();
    }
}
