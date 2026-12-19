package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.ExchangeFilter;
import com.aresstack.aitrader.application.exchanges.ExchangeSort;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.util.Duration;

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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * All venues of the group's instrument side by side ("Alle Börsenplätze" of the former ProTrader):
 * bid/ask with sizes, spread, last price, currency, quote time and quality per listing. Prices are
 * sorted and marked as best only within one currency. Selecting a row moves the linked group to
 * that listing; a double-click opens or focuses the group's chart on it.
 */
final class ExchangesPanel implements WorkspacePanel {
    private static final String ALL_CURRENCIES = "";
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZONE);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZONE);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ExchangeComparison comparison;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.EXCHANGES.label());
    private final BorderPane root = new BorderPane();
    private final TableView<VenueQuote> table = new TableView<>();
    private final SearchField venueFilter = new SearchField("Börse filtern");
    private final CompactComboBox<String> currencyFilter =
            new CompactComboBox<>(value -> value.isEmpty() ? "Alle Währungen" : value);
    private final CheckMenuItem onlyCurrent = new CheckMenuItem("Nur aktuelle Kurse");
    private final Label status = new Label();
    private final Timeline freshnessTimer;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> restart();
    private PanelState state;
    private Instrument instrument;
    private ListingId groupListing;
    private ExchangeComparison.Session session;
    private ExchangeBoard board;
    private long version;
    private boolean updatingRows;
    private boolean closed;

    ExchangesPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        this.comparison = new ExchangeComparison(context.overview()::listings, context.overview()::subscribeMarketData);
        configureTable();
        venueFilter.textProperty().addListener((observable, oldValue, value) -> render());
        venueFilter.setPrefWidth(130);
        currencyFilter.getItems().setAll(ALL_CURRENCIES);
        currencyFilter.setValue(ALL_CURRENCIES);
        currencyFilter.valueProperty().addListener((observable, oldValue, value) -> render());
        onlyCurrent.setOnAction(event -> render());
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        root.setTop(new Toolbar(venueFilter, currencyFilter).grow(venueFilter));
        root.setCenter(table);
        root.setBottom(status);
        context.connection().stateProperty().addListener(connectionListener);
        freshnessTimer = new Timeline(new KeyFrame(Duration.seconds(5), event -> {
            ExchangeComparison.Session current = session;
            if (current != null) context.worker().execute(current::reevaluate);
        }));
        freshnessTimer.setCycleCount(Timeline.INDEFINITE);
        freshnessTimer.play();
        showStatus();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return List.of(onlyCurrent);
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        Instrument next = selection == null ? null : selection.instrument();
        groupListing = selection == null || selection.listing() == null ? null : selection.listing().id();
        title.set(next == null ? PanelKind.EXCHANGES.label() : PanelKind.EXCHANGES.label() + " – " + next.name());
        if (next == null || instrument == null || !next.id().equals(instrument.id())) {
            instrument = next;
            restart();
        } else {
            highlight(groupListing);
        }
    }

    @Override public void refresh() {
        restart();
    }

    // ── Subscription lifecycle ─────────────────────────────────

    private void restart() {
        retire();
        long request = ++version;
        board = null;
        table.getItems().clear();
        currencyFilter.getItems().setAll(ALL_CURRENCIES);
        currencyFilter.setValue(ALL_CURRENCIES);
        if (instrument == null || context.connection().state() != ConnectionController.State.CONNECTED) {
            showStatus();
            return;
        }
        status.setText("Handelsplätze werden geladen …");
        Instrument target = instrument;
        AtomicReference<ExchangeBoard> pending = new AtomicReference<>();
        context.worker().execute(() -> {
            try {
                ExchangeComparison.Session created = comparison.open(target, value -> {
                    // Coalesce bursts of ticks into one table update per pulse.
                    if (pending.getAndSet(value) == null) {
                        Platform.runLater(() -> {
                            ExchangeBoard latest = pending.getAndSet(null);
                            if (!closed && version == request && latest != null) show(latest);
                        });
                    }
                });
                Platform.runLater(() -> {
                    if (closed || version != request) context.worker().execute(created::close);
                    else session = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request) status.setText(InstrumentText.failure(failure));
                });
            }
        });
    }

    private void retire() {
        ExchangeComparison.Session previous = session;
        session = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    // ── Rendering ──────────────────────────────────────────────

    private void show(ExchangeBoard value) {
        board = value;
        List<String> currencies = new ArrayList<>();
        currencies.add(ALL_CURRENCIES);
        currencies.addAll(value.currencies());
        if (!currencies.equals(currencyFilter.getItems())) {
            String chosen = currencyFilter.getValue();
            currencyFilter.getItems().setAll(currencies);
            currencyFilter.setValue(currencies.contains(chosen) ? chosen : ALL_CURRENCIES);
        }
        render();
    }

    private void render() {
        if (board == null) return;
        VenueQuote selected = table.getSelectionModel().getSelectedItem();
        ListingId keep = selected == null ? groupListing : selected.listing().id();
        ExchangeFilter filter = new ExchangeFilter(venueFilter.getText(), currencyFilter.getValue(), onlyCurrent.isSelected());
        List<VenueQuote> rows = board.view(filter, sortKey(), sortDescending());
        updatingRows = true;
        try {
            table.getItems().setAll(rows);
            highlight(keep);
        } finally {
            updatingRows = false;
        }
        table.refresh();
        showStatus();
    }

    private void highlight(ListingId id) {
        if (id == null) return;
        boolean previous = updatingRows;
        updatingRows = true;
        try {
            table.getItems().stream().filter(row -> row.listing().id().equals(id)).findFirst()
                    .ifPresent(row -> table.getSelectionModel().select(row));
        } finally {
            updatingRows = previous;
        }
    }

    private void showStatus() {
        if (instrument == null) {
            status.setText("Kein Instrument ausgewählt.");
        } else if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Kurse aller Handelsplätze mit dem Broker verbinden.");
        } else if (board != null) {
            long quoted = board.rows().stream().filter(row -> row.freshness().usable()).count();
            String text = board.rows().size() + " Handelsplätze · " + quoted + " mit aktuellen Kursen";
            if (board.currencies().size() > 1) text += " · Preise nur innerhalb einer Währung verglichen";
            status.setText(text);
        }
    }

    // ── Table ──────────────────────────────────────────────────

    private void configureTable() {
        table.setId("exchange-comparison");
        table.getStyleClass().add("exchange-table");
        table.setPlaceholder(new Label("Keine Handelsplätze."));
        // Eleven columns: keep them readable and scroll horizontally in narrow windows.
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        TableColumn<VenueQuote, String> venue = text("Börse", row -> InstrumentText.listing(row.listing())
                .replace(" · " + row.currency(), ""), ExchangeSort.VENUE, false);
        venue.setPrefWidth(130);
        TableColumn<VenueQuote, String> currency = text("Währ.", VenueQuote::currency, ExchangeSort.CURRENCY, false);
        currency.setPrefWidth(52);
        TableColumn<VenueQuote, String> bid = price("Geld", row -> row.bid().map(Quote::price), ExchangeSort.BID, true);
        TableColumn<VenueQuote, String> bidSize = text("Stk.", row -> size(row.bid()), null, true);
        TableColumn<VenueQuote, String> ask = price("Brief", row -> row.ask().map(Quote::price), ExchangeSort.ASK, false);
        TableColumn<VenueQuote, String> askSize = text("Stk.", row -> size(row.ask()), null, true);
        TableColumn<VenueQuote, String> spread = text("Spread", row -> row.spread().map(ExchangesPanel::number).orElse("–"),
                ExchangeSort.SPREAD, true);
        TableColumn<VenueQuote, String> spreadPercent = text("Spr. %", row -> row.spreadPercent()
                .map(value -> new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value))
                .orElse("–"), ExchangeSort.SPREAD_PERCENT, true);
        TableColumn<VenueQuote, String> last = text("Letzter", row -> row.last().map(quote -> number(quote.price())).orElse("–"),
                ExchangeSort.LAST, true);
        TableColumn<VenueQuote, String> time = text("Zeit", row -> row.quoteTime().map(ExchangesPanel::time).orElse("–"),
                ExchangeSort.FRESHNESS, true);
        TableColumn<VenueQuote, String> quality = text("Qualität", ExchangesPanel::qualityText, ExchangeSort.FRESHNESS, false);
        quality.setPrefWidth(130);
        for (var column : List.of(bid, ask, last)) column.setPrefWidth(80);
        for (var column : List.of(bidSize, askSize)) column.setPrefWidth(52);
        spread.setPrefWidth(62);
        spreadPercent.setPrefWidth(58);
        time.setPrefWidth(70);
        table.getColumns().addAll(List.of(venue, currency, bid, bidSize, ask, askSize, spread, spreadPercent,
                last, time, quality));
        table.setSortPolicy(ignored -> {
            render();
            return true;
        });
        table.setRowFactory(ignored -> new TableRow<>() {
            @Override protected void updateItem(VenueQuote item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("venue-inactive");
                if (!empty && item != null && !item.freshness().usable()) getStyleClass().add("venue-inactive");
                setTooltip(!empty && item != null && item.error().isPresent() ? new Tooltip(item.error().get()) : null);
            }
        });
        table.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) openChart();
        });
        table.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) openChart();
        });
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, row) -> {
            if (!updatingRows && row != null && table.isFocused()) followSelection(row.listing());
        });
    }

    /** A user-picked venue moves the linked group, so charts and quotes of that group follow. */
    private void followSelection(Listing listing) {
        if (!state.linked() || instrument == null) return;
        if (listing.id().equals(groupListing)) return;
        // The workspace does not echo a selection back to its source panel; remember it here.
        groupListing = listing.id();
        workspace.execute(new WorkspaceCommand.SelectListing(state.group(), listing, null, state.panelId()));
    }

    /** Open or focus the group's chart on the chosen listing. */
    private void openChart() {
        VenueQuote row = table.getSelectionModel().getSelectedItem();
        if (row == null || instrument == null) return;
        String group = state.groupIfLinked().orElse(WorkspaceState.DEFAULT_GROUP);
        if (state.linked()) groupListing = row.listing().id();
        workspace.execute(WorkspaceCommand.SelectInstrument.of(group, instrument, row.listing()).from(state.panelId()));
        workspace.execute(new WorkspaceCommand.OpenPanel(PanelKind.CHART, group, null, true));
    }

    private ExchangeSort sortKey() {
        if (table.getSortOrder().isEmpty()) return ExchangeSort.VENUE;
        Object key = table.getSortOrder().get(0).getUserData();
        return key instanceof ExchangeSort sort ? sort : ExchangeSort.VENUE;
    }

    private boolean sortDescending() {
        return !table.getSortOrder().isEmpty()
                && table.getSortOrder().get(0).getSortType() == TableColumn.SortType.DESCENDING;
    }

    private TableColumn<VenueQuote, String> text(String name, Function<VenueQuote, String> value,
                                                ExchangeSort sort, boolean right) {
        TableColumn<VenueQuote, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(value.apply(cell.getValue())));
        column.setUserData(sort);
        column.setSortable(sort != null);
        if (right) column.setStyle("-fx-alignment: CENTER_RIGHT;");
        return column;
    }

    /** Price column; the best bid or ask of a currency is emphasised. */
    private TableColumn<VenueQuote, String> price(String name, Function<VenueQuote, Optional<BigDecimal>> value,
                                                 ExchangeSort sort, boolean bidSide) {
        TableColumn<VenueQuote, String> column = text(name, row -> value.apply(row).map(ExchangesPanel::number).orElse("–"),
                sort, true);
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().remove("best-price");
                VenueQuote row = empty || getTableRow() == null ? null : getTableRow().getItem();
                if (row != null && board != null && (bidSide ? board.isBestBid(row) : board.isBestAsk(row))) {
                    getStyleClass().add("best-price");
                }
            }
        });
        return column;
    }

    private static String qualityText(VenueQuote row) {
        String freshness = row.freshness().label();
        return row.quality().filter(value -> !value.isBlank() && !"unknown".equals(value))
                .map(value -> value + " · " + freshness).orElse(freshness);
    }

    private static String size(Optional<Quote> quote) {
        return quote.map(Quote::size).map(value -> new DecimalFormat("#,##0",
                DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value)).orElse("–");
    }

    static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    static String time(Instant instant) {
        return LocalDate.ofInstant(instant, ZONE).equals(LocalDate.now(ZONE)) ? TIME.format(instant) : DATE_TIME.format(instant);
    }

    @Override public void close() {
        closed = true;
        version++;
        freshnessTimer.stop();
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }
}
