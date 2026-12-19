package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.timesales.TimeAndSalesProjection;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * Time &amp; Sales of the group's listing: every delivered trade with time, price, size and tick
 * direction, newest first. Window and minimum size are panel settings; the venue can be switched
 * between the instrument's listings.
 */
final class TimeAndSalesPanel implements WorkspacePanel {
    static final List<BigDecimal> MINIMUM_SIZES = List.of(BigDecimal.ZERO, BigDecimal.valueOf(10),
            BigDecimal.valueOf(100), BigDecimal.valueOf(500), BigDecimal.valueOf(1000),
            BigDecimal.valueOf(5000), BigDecimal.valueOf(10000));
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZONE);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss").withZone(ZONE);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Time & Sales");
    private final VBox root = new VBox();
    private final Label notice = new Label();
    private final Label status = new Label();
    private final Label placeholder = new Label();
    private final TableView<TimeAndSalesView.Row> table = new TableView<>();
    private final CompactComboBox<TimeAndSalesWindow> windowChoice = new CompactComboBox<>(TimeAndSalesWindow::label);
    private final CompactComboBox<BigDecimal> sizeChoice = new CompactComboBox<>(TimeAndSalesPanel::sizeLabel);
    private final CompactComboBox<Listing> venueChoice = new CompactComboBox<>(InstrumentText::listing);
    private final ReadOnlyObjectWrapper<TimeAndSalesView> view = new ReadOnlyObjectWrapper<>();
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private PanelState state;
    private Instrument instrument;
    private Listing listing;
    private TimeAndSalesWindow window = TimeAndSalesWindow.TODAY;
    private BigDecimal minimumSize = BigDecimal.ZERO;
    private TickHistorySnapshot latest;
    private Subscription subscription;
    private long version;
    private long venueVersion;
    private boolean updatingControls;
    private boolean venuesLoaded;
    private String staleReason;
    private boolean closed;

    TimeAndSalesPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        windowChoice.getItems().setAll(TimeAndSalesWindow.values());
        sizeChoice.getItems().setAll(MINIMUM_SIZES);
        windowChoice.setTooltip(new javafx.scene.control.Tooltip("Zeitraum"));
        sizeChoice.setTooltip(new javafx.scene.control.Tooltip("Mindeststückzahl"));
        venueChoice.setTooltip(new javafx.scene.control.Tooltip("Handelsplatz"));
        venueChoice.setDisable(true);
        windowChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingControls && value != null && value != window) {
                workspace.execute(new WorkspaceCommand.ConfigureTimeAndSales(this.state.panelId(), value, null));
            }
        });
        sizeChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingControls && value != null && value.compareTo(minimumSize) != 0) {
                workspace.execute(new WorkspaceCommand.ConfigureTimeAndSales(this.state.panelId(), null, value));
            }
        });
        venueChoice.valueProperty().addListener((observable, oldValue, value) -> {
            if (!updatingControls && value != null && !value.equals(listing)) chooseVenue(value);
        });
        buildTable();
        notice.getStyleClass().add("caption");
        notice.setWrapText(true);
        notice.setManaged(false);
        notice.setVisible(false);
        notice.setPadding(new Insets(4, 8, 4, 8));
        status.getStyleClass().add("caption");
        status.setPadding(new Insets(3, 8, 3, 8));
        status.setMaxWidth(Double.MAX_VALUE);
        status.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(table, Priority.ALWAYS);
        root.getChildren().addAll(notice, table, status);
        context.connection().stateProperty().addListener(connectionListener);
        apply(state);
        showEmpty("Kein Instrument ausgewählt.");
    }

    private void buildTable() {
        placeholder.getStyleClass().add("placeholder");
        placeholder.setWrapText(true);
        table.setPlaceholder(placeholder);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> time = column("Zeit", 90, row ->
                time(row.time()) + (row.outOfOrder() ? " *" : ""));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> price = column("Kurs", 80, row -> price(row.price()));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> change = column("Änderung", 80, TimeAndSalesPanel::change);
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> size = column("Stück", 70,
                row -> row.size() == null ? "–" : size(row.size()));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> vwap = column("VWAP", 80,
                row -> row.vwap() == null ? "–" : price(row.vwap()));
        for (TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> numeric : List.of(price, change, size, vwap)) {
            numeric.setStyle("-fx-alignment: CENTER-RIGHT;");
        }
        table.getColumns().setAll(List.of(time, price, change, size, vwap));
        table.setSortPolicy(ignored -> false);
    }

    private static TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> column(
            String name, double width, Function<TimeAndSalesView.Row, String> text) {
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(TimeAndSalesView.Row row, boolean empty) {
                super.updateItem(row, empty);
                getStyleClass().removeAll("price-up", "price-down");
                if (empty || row == null) {
                    setText(null);
                    return;
                }
                setText(text.apply(row));
                if (!"Zeit".equals(name) && !"Stück".equals(name) && !"VWAP".equals(name)) {
                    if (row.direction() == TimeAndSalesView.Direction.UP) getStyleClass().add("price-up");
                    if (row.direction() == TimeAndSalesView.Direction.DOWN) getStyleClass().add("price-down");
                }
            }
        });
        return column;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<Node> headerControls() {
        return List.of(windowChoice, sizeChoice, venueChoice);
    }

    @Override public void refresh() {
        resubscribe();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        PanelSettings.TimeAndSalesSettings settings = updated.settings() instanceof PanelSettings.TimeAndSalesSettings value
                ? value : PanelSettings.TimeAndSalesSettings.defaults();
        boolean windowChanged = settings.window() != window;
        boolean sizeChanged = settings.minimumSize().compareTo(minimumSize) != 0;
        window = settings.window();
        minimumSize = settings.minimumSize();
        updatingControls = true;
        try {
            windowChoice.setValue(window);
            if (sizeChoice.getItems().stream().noneMatch(item -> item.compareTo(minimumSize) == 0)) {
                List<BigDecimal> items = new ArrayList<>(sizeChoice.getItems());
                items.add(minimumSize);
                items.sort(BigDecimal::compareTo);
                sizeChoice.getItems().setAll(items);
            }
            sizeChoice.getItems().stream().filter(item -> item.compareTo(minimumSize) == 0).findFirst()
                    .ifPresent(sizeChoice::setValue);
        } finally {
            updatingControls = false;
        }
        if (windowChanged) resubscribe();
        else if (sizeChanged && latest != null) render();
    }

    @Override public void selectionChanged(Selection selection) {
        Instrument nextInstrument = selection == null ? null : selection.instrument();
        Listing nextListing = selection == null ? null : selection.listing();
        boolean instrumentChanged = !Objects.equals(instrumentId(nextInstrument), instrumentId(instrument));
        instrument = nextInstrument;
        title.set(instrument == null ? "Time & Sales" : "Time & Sales – " + instrument.name());
        if (instrumentChanged) loadVenues();
        if (instrumentChanged || !Objects.equals(nextListing, listing)) {
            listing = nextListing;
            selectVenue(listing);
            resubscribe();
        }
    }

    /** Current projection, for tests and diagnostics. */
    TimeAndSalesView currentView() {
        return view.get();
    }

    TableView<TimeAndSalesView.Row> table() {
        return table;
    }

    String statusText() {
        return status.getText();
    }

    String noticeText() {
        return notice.getText();
    }

    String placeholderText() {
        return placeholder.getText();
    }

    private void chooseVenue(Listing chosen) {
        listing = chosen;
        resubscribe();
        // A linked panel moves its whole group to the venue, like the chart does.
        if (state.linked()) {
            workspace.execute(new WorkspaceCommand.SelectListing(state.group(), chosen, null, state.panelId()));
        }
    }

    private void loadVenues() {
        long request = ++venueVersion;
        venuesLoaded = false;
        updatingControls = true;
        try {
            venueChoice.getItems().clear();
            venueChoice.setDisable(true);
        } finally {
            updatingControls = false;
        }
        Instrument target = instrument;
        if (target == null || context.connection().state() != ConnectionController.State.CONNECTED) return;
        context.worker().execute(() -> {
            List<Listing> listings;
            try {
                listings = context.overview().listings(target);
            } catch (RuntimeException unavailable) {
                listings = List.of();
            }
            List<Listing> result = listings;
            Platform.runLater(() -> {
                if (closed || venueVersion != request) return;
                venuesLoaded = true;
                updatingControls = true;
                try {
                    venueChoice.getItems().setAll(result);
                    if (listing != null && !result.contains(listing)) venueChoice.getItems().add(0, listing);
                    venueChoice.setDisable(venueChoice.getItems().size() < 2);
                    venueChoice.setValue(listing);
                } finally {
                    updatingControls = false;
                }
            });
        });
    }

    private void selectVenue(Listing value) {
        updatingControls = true;
        try {
            if (value != null && !venueChoice.getItems().contains(value)) venueChoice.getItems().add(0, value);
            venueChoice.setValue(value);
        } finally {
            updatingControls = false;
        }
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        latest = null;
        staleReason = null;
        view.set(null);
        table.getItems().clear();
        setNotice("");
        status.setText("");
        if (instrument == null) {
            showEmpty("Kein Instrument ausgewählt.");
            return;
        }
        if (listing == null) {
            showEmpty("Handelsplatz wird ermittelt …");
            return;
        }
        if (context.timeAndSales() == null) {
            showEmpty("Time & Sales ist für diese Datenquelle nicht verfügbar.");
            return;
        }
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            showEmpty("Für Time & Sales mit dem Broker verbinden.");
            return;
        }
        if (!venuesLoaded) loadVenues();
        showEmpty("Umsätze werden geladen …");
        Listing target = listing;
        TimeAndSalesWindow range = window;
        context.worker().execute(() -> {
            try {
                Subscription created = context.timeAndSales().follow(target, range,
                        snapshot -> Platform.runLater(() -> { if (current(request, target)) show(snapshot); }),
                        error -> Platform.runLater(() -> { if (current(request, target)) failed(error); }));
                Platform.runLater(() -> {
                    if (closed || version != request) context.worker().execute(created::close);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (current(request, target)) failed(failure); });
            }
        });
    }

    /** Late answers of a former listing or window are dropped, never shown under the new one. */
    private boolean current(long request, Listing target) {
        return !closed && version == request && target.equals(listing);
    }

    /** A fresh update from the current subscription; it ends a previous interruption. */
    void show(TickHistorySnapshot snapshot) {
        latest = snapshot;
        staleReason = null;
        render();
    }

    /** Project the last list with the current filter; an interruption stays visible. */
    private void render() {
        TickHistorySnapshot snapshot = latest;
        TimeAndSalesView projected = TimeAndSalesProjection.project(snapshot, minimumSize);
        view.set(projected);
        table.getItems().setAll(projected.rows());
        if (projected.received() == 0) {
            placeholder.setText("Keine Umsätze im Zeitraum „" + window.label() + "“.");
        } else if (projected.rows().isEmpty()) {
            placeholder.setText("Keine Umsätze ab " + size(minimumSize) + " Stück – "
                    + projected.filtered() + " kleinere ausgeblendet.");
        }
        List<String> notes = new ArrayList<>();
        if (staleReason != null) notes.add("Aktualisierung unterbrochen, Anzeige veraltet: " + staleReason + ".");
        if (projected.limitReached()) {
            notes.add("Abfragegrenze von " + snapshot.request().limit()
                    + " Einträgen erreicht – ältere Umsätze im Zeitraum fehlen möglicherweise.");
        }
        if (projected.incomplete() > 0) {
            notes.add(projected.incomplete() + " Einträge ohne Zeit oder Kurs ausgelassen.");
        }
        if (projected.withoutSize() > 0) {
            notes.add(projected.withoutSize() + " Umsätze ohne Stückzahl, nicht im Volumen enthalten.");
        }
        if (projected.rows().stream().anyMatch(TimeAndSalesView.Row::outOfOrder)) {
            notes.add("* nach einem jüngeren Umsatz geliefert.");
        }
        setNotice(String.join(" ", notes));
        status.setText(summary(projected));
    }

    private void failed(Throwable failure) {
        String message = InstrumentText.failure(failure);
        if (latest == null) {
            showEmpty(message);
        } else {
            // Keep the last list but say plainly that it no longer updates.
            staleReason = message;
            render();
        }
    }

    /** A lost connection keeps the last list as outdated; any other change subscribes anew. */
    private void connectionChanged(ConnectionController.State connection) {
        if (connection != ConnectionController.State.CONNECTED && latest != null && latest.listing().equals(listing)) {
            retire();
            version++;
            if (staleReason == null) {
                staleReason = "Nicht verbunden";
                render();
            }
            return;
        }
        resubscribe();
    }

    private String summary(TimeAndSalesView projected) {
        List<String> parts = new ArrayList<>();
        parts.add(projected.received() + " Umsätze");
        if (projected.filtered() > 0) parts.add(projected.rows().size() + " angezeigt");
        parts.add("Volumen " + size(projected.volume()));
        projected.vwap().ifPresent(value -> parts.add("VWAP " + price(value)));
        projected.lastTrade().ifPresent(value -> parts.add("letzter Umsatz " + time(value)));
        parts.add("aktualisiert " + TIME.format(projected.receivedAt()));
        return String.join(" · ", parts);
    }

    private void showEmpty(String text) {
        placeholder.setText(text);
    }

    private void setNotice(String text) {
        notice.setText(text);
        boolean visible = text != null && !text.isBlank();
        notice.setVisible(visible);
        notice.setManaged(visible);
    }

    private static String instrumentId(Instrument value) {
        return value == null ? null : value.id();
    }

    private static String time(Instant value) {
        return LocalDate.ofInstant(value, ZONE).equals(LocalDate.now(ZONE)) ? TIME.format(value) : DAY_TIME.format(value);
    }

    private static String change(TimeAndSalesView.Row row) {
        return switch (row.direction()) {
            case FIRST -> "";
            case UP -> "▲ +" + price(row.change());
            case DOWN -> "▼ " + price(row.change());
            case UNCHANGED -> "= " + price(row.change());
        };
    }

    static String price(BigDecimal value) {
        return new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    static String size(BigDecimal value) {
        return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String sizeLabel(BigDecimal value) {
        return value.signum() == 0 ? "Alle Stück" : "ab " + size(value) + " Stück";
    }

    private void retire() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    @Override public void close() {
        closed = true;
        version++;
        venueVersion++;
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }
}
