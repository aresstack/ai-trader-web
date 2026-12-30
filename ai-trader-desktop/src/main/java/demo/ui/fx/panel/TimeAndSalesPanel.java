package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.timesales.TimeAndSalesProjection;
import com.aresstack.aitrader.application.timesales.TimeAndSalesView;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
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
import javafx.scene.control.Tooltip;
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
    private final Tooltip details = new Tooltip();
    private final EmptyState empty = new EmptyState(Icons.CLOCK, "Noch kein Wert gewählt.");
    private final TableView<TimeAndSalesView.Row> table = new TableView<>();
    private final CompactComboBox<TimeAndSalesWindow> windowChoice = new CompactComboBox<>(TimeAndSalesWindow::label);
    private final CompactComboBox<BigDecimal> sizeChoice = new CompactComboBox<>(TimeAndSalesPanel::sizeLabel);
    private final VenueChoice venueChoice;
    private final ReadOnlyObjectWrapper<TimeAndSalesView> view = new ReadOnlyObjectWrapper<>();
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private PanelState state;
    private Listing listing;
    private TimeAndSalesWindow window = TimeAndSalesWindow.TODAY;
    private BigDecimal minimumSize = BigDecimal.ZERO;
    private TickHistorySnapshot latest;
    private Subscription subscription;
    private long version;
    private boolean chosen;
    private boolean updatingControls;
    private String staleReason;
    private boolean closed;

    TimeAndSalesPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> {
            listing = venue;
            resubscribe();
        });
        windowChoice.getItems().setAll(TimeAndSalesWindow.values());
        sizeChoice.getItems().setAll(MINIMUM_SIZES);
        windowChoice.setTooltip(new Tooltip("Zeitraum"));
        sizeChoice.setTooltip(new Tooltip("Kleinere Umsätze ausblenden"));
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
        details.setWrapText(true);
        details.setMaxWidth(420);
        VBox.setVgrow(table, Priority.ALWAYS);
        root.getChildren().addAll(notice, table, status);
        context.connection().stateProperty().addListener(connectionListener);
        apply(state);
    }

    private void buildTable() {
        table.setPlaceholder(empty);
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> time = column("Zeit", false, row ->
                time(row.time()) + (row.outOfOrder() ? " *" : ""));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> price = column("Kurs", true, row -> price(row.price()));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> change = column("Änderung", true, TimeAndSalesPanel::change);
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> size = column("Stück", false,
                row -> row.size() == null ? "–" : size(row.size()));
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> vwap = column("VWAP", false,
                row -> row.vwap() == null ? "–" : price(row.vwap()));
        table.getColumns().setAll(List.of(time, price, change, size, vwap));
        table.setSortPolicy(ignored -> false);
        TableColumns.of(table, "time-and-sales").always(time, price, size).optional(change, vwap).numbers(price, change, size, vwap)
                .explain(change, "Veränderung gegenüber dem Umsatz davor")
                .explain(vwap, "Durchschnittskurs aller Umsätze bis hierher, nach Stückzahl gewichtet")
                .install();
    }

    private static TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> column(
            String name, boolean coloured, Function<TimeAndSalesView.Row, String> text) {
        TableColumn<TimeAndSalesView.Row, TimeAndSalesView.Row> column = new TableColumn<>(name);
        column.setSortable(false);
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
                if (coloured) {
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
        title.set(selection == null ? "Time & Sales" : "Time & Sales – " + selection.instrument().name());
        Listing next = selection == null ? null : selection.listing();
        boolean other = chosen != (selection != null) || !Objects.equals(next, listing);
        chosen = selection != null;
        listing = next;
        venueChoice.show(selection);
        if (other) resubscribe();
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
        return empty.text();
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        // What was there of the same listing stays, greyed, until the new list has arrived.
        boolean kept = latest != null && latest.listing().equals(listing);
        if (!kept) {
            latest = null;
            staleReason = null;
            view.set(null);
            table.getItems().clear();
            setNotice("");
            setStatus("", "");
        }
        StaleData.mark(table, kept);
        empty.action(null, null);
        if (!chosen) {
            empty.show(Icons.CLOCK, "Noch kein Wert gewählt.");
            return;
        }
        if (context.timeAndSales() == null) {
            empty.show(Icons.CLOCK, "Diese Datenquelle liefert keine einzelnen Umsätze.");
            return;
        }
        if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Umsätze");
            if (kept) outdated("Nicht verbunden");
            return;
        }
        if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
            return;
        }
        empty.loading("Umsätze werden geladen …");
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
        StaleData.mark(table, staleReason != null);
        if (projected.received() == 0) {
            empty.show(Icons.CLOCK, "Keine Umsätze im Zeitraum „" + window.label() + "“.").action(null, null);
        } else if (projected.rows().isEmpty()) {
            empty.show(Icons.FILTER, "Keine Umsätze ab " + size(minimumSize) + " Stück.")
                    .action("Alle zeigen", () -> sizeChoice.setValue(sizeChoice.getItems().get(0)));
        }
        setNotice(staleReason == null ? "" : "Die Anzeige ist veraltet: " + staleReason);
        List<String> notes = new ArrayList<>();
        projected.lastTrade().ifPresent(value -> notes.add("Letzter Umsatz " + time(value) + ", aktualisiert " + TIME.format(projected.receivedAt()) + "."));
        if (projected.limitReached()) {
            notes.add("Es werden höchstens " + snapshot.request().limit() + " Umsätze geladen, ältere fehlen.");
        }
        if (projected.filtered() > 0) notes.add(projected.filtered() + " kleinere Umsätze sind ausgeblendet.");
        if (projected.incomplete() > 0) notes.add(projected.incomplete() + " Einträge kamen ohne Zeit oder Kurs und fehlen.");
        if (projected.withoutSize() > 0) notes.add(projected.withoutSize() + " Umsätze kamen ohne Stückzahl und zählen nicht zum Volumen.");
        if (projected.rows().stream().anyMatch(TimeAndSalesView.Row::outOfOrder)) {
            notes.add("Ein * hinter der Zeit heißt: erst nach einem jüngeren Umsatz geliefert.");
        }
        setStatus(projected.received() == 0 ? "" : summary(projected), String.join("\n", notes));
    }

    private void failed(Throwable failure) {
        String message = InstrumentText.failure(failure);
        if (latest == null) {
            empty.show(Icons.ALERT, "Die Umsätze konnten nicht geladen werden.").reason(message).action("Erneut versuchen", this::resubscribe);
        } else {
            outdated(message);
        }
    }

    /** The last list stays, but it says plainly that it no longer updates. */
    private void outdated(String reason) {
        staleReason = reason;
        render();
    }

    /** A lost connection keeps the last list as outdated; any other change subscribes anew. */
    private void connectionChanged(ConnectionController.State connection) {
        if (connection != ConnectionController.State.CONNECTED && latest != null && latest.listing().equals(listing)) {
            retire();
            version++;
            if (staleReason == null) outdated("Nicht verbunden");
            return;
        }
        resubscribe();
    }

    private String summary(TimeAndSalesView projected) {
        List<String> parts = new ArrayList<>();
        parts.add(projected.filtered() > 0 ? projected.rows().size() + " von " + projected.received() + " Umsätzen"
                : projected.received() == 1 ? "1 Umsatz" : projected.received() + " Umsätze");
        parts.add("Volumen " + size(projected.volume()));
        projected.vwap().ifPresent(value -> parts.add("VWAP " + price(value)));
        return String.join(" · ", parts);
    }

    private void setStatus(String text, String explained) {
        status.setText(text);
        details.setText(explained);
        status.setTooltip(explained.isEmpty() ? null : details);
    }

    private void setNotice(String text) {
        notice.setText(text);
        boolean visible = text != null && !text.isBlank();
        notice.setVisible(visible);
        notice.setManaged(visible);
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
        venueChoice.close();
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }
}
