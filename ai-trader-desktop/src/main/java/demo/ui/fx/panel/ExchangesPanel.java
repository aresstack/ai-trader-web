package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.ExchangeFilter;
import com.aresstack.aitrader.application.exchanges.ExchangeSort;
import com.aresstack.aitrader.application.exchanges.Freshness;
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
import demo.ui.fx.connection.Offline;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.TableColumns;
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
 * sorted and marked as best only within one currency. The window has its own instrument (chosen in
 * it or dropped onto it), so several venue windows for different instruments can stay open side
 * by side. Selecting a row moves an explicitly linked group to that listing; a double-click opens a
 * new chart window on that venue.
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
    private final EmptyState empty = new EmptyState(Icons.EXCHANGE, "Noch kein Wert gewählt.");
    private final Label status = new Label();
    private final Tooltip details = new Tooltip();
    private final Timeline freshnessTimer;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, value) -> connectionChanged(value);
    private PanelState state;
    private Instrument instrument;
    /** The instrument whose prices are in the table. */
    private String shown;
    private ListingId groupListing;
    private ExchangeComparison.Session session;
    private ExchangeBoard board;
    /** What was there before loading again; its prices fill in, as outdated, until an exchange has delivered new ones. */
    private ExchangeBoard before;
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
        offerCurrencies(List.of());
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
        restart();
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

    private void connectionChanged(ConnectionController.State value) {
        if (value == ConnectionController.State.RECONNECTING && board != null) {
            StaleData.mark(table, true);
            status.setText(StaleData.NOTICE);
        } else {
            restart();
        }
    }

    private void restart() {
        retire();
        long request = ++version;
        // The prices of the same instrument stay, greyed, until new ones arrive.
        boolean kept = board != null && instrument != null && instrument.id().equals(shown);
        before = kept ? board : null;
        if (!kept) {
            board = null;
            table.getItems().clear();
            offerCurrencies(List.of());
        }
        StaleData.mark(table, kept);
        empty.action(null, null);
        showStatus();
        if (instrument == null) {
            empty.show(Icons.EXCHANGE, "Noch kein Wert gewählt.");
            return;
        }
        if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Kurse aller Handelsplätze");
            if (kept) status.setText("Nicht verbunden · die Kurse sind veraltet");
            return;
        }
        empty.loading("Handelsplätze werden geladen …");
        shown = instrument.id();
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
                Platform.runLater(() -> { if (!closed && version == request) failed(failure); });
            }
        });
    }

    private void failed(Throwable failure) {
        String reason = InstrumentText.failure(failure);
        empty.show(Icons.ALERT, "Die Handelsplätze konnten nicht geladen werden.").reason(reason).action("Erneut versuchen", this::restart);
        if (board != null) status.setText("Die Anzeige ist veraltet: " + reason);
    }

    private void retire() {
        ExchangeComparison.Session previous = session;
        session = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    // ── Rendering ──────────────────────────────────────────────

    private void show(ExchangeBoard value) {
        board = before == null ? value : over(before, value);
        if (value.rows().stream().noneMatch(row -> row.freshness() == Freshness.WAITING)) before = null;
        StaleData.mark(table, false);
        offerCurrencies(value.currencies());
        render();
    }

    private static ExchangeBoard over(ExchangeBoard before, ExchangeBoard now) {
        List<VenueQuote> rows = now.rows().stream().map(row -> row.freshness() != Freshness.WAITING ? row
                : before.row(row.listing().id()).filter(old -> old.snapshot().isPresent())
                .map(old -> new VenueQuote(old.listing(), old.snapshot(), Freshness.STALE, Optional.empty())).orElse(row)).toList();
        return new ExchangeBoard(now.instrument(), rows, now.asOf());
    }

    /** With one currency there is nothing to choose: the choice is grey and says why. */
    private void offerCurrencies(java.util.Collection<String> found) {
        List<String> currencies = new ArrayList<>();
        currencies.add(ALL_CURRENCIES);
        currencies.addAll(found);
        if (!currencies.equals(currencyFilter.getItems())) {
            String chosen = currencyFilter.getValue();
            currencyFilter.getItems().setAll(currencies);
            currencyFilter.setValue(chosen != null && currencies.contains(chosen) ? chosen : ALL_CURRENCIES);
        }
        currencyFilter.setDisable(found.size() < 2);
        currencyFilter.setTooltip(new Tooltip(found.size() == 1 ? "Alle Handelsplätze dieses Werts rechnen in " + found.iterator().next() + "."
                : "Nur Handelsplätze mit dieser Währung zeigen"));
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
        if (rows.isEmpty()) {
            if (board.rows().isEmpty()) empty.show(Icons.EXCHANGE, "Für diesen Wert kennt der Broker keinen Handelsplatz.").action(null, null);
            else empty.show(Icons.FILTER, "Kein Handelsplatz passt zum Filter.").action("Alle zeigen", () -> {
                onlyCurrent.setSelected(false);
                currencyFilter.setValue(ALL_CURRENCIES);
                venueFilter.setText("");
                render();
            });
        }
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
        long quoted = board == null ? 0 : board.rows().stream().filter(row -> row.freshness().usable()).count();
        int all = board == null ? 0 : board.rows().size();
        status.setText(all == 0 ? "" : (all == 1 ? "1 Handelsplatz" : all + " Handelsplätze") + " · " + quoted + " mit aktuellen Kursen");
        details.setText("Fett: der beste Geld- und der beste Briefkurs." + (board != null && board.currencies().size() > 1
                ? " Verglichen wird nur innerhalb einer Währung." : "") + "\nGrau: kein aktueller Kurs.");
        status.setTooltip(all == 0 ? null : details);
    }

    // ── Table ──────────────────────────────────────────────────

    private void configureTable() {
        table.setId("exchange-comparison");
        table.getStyleClass().add("exchange-table");
        table.setPlaceholder(empty);
        TableColumn<VenueQuote, String> venue = text("Börse", row -> row.listing().venue(), ExchangeSort.VENUE);
        TableColumn<VenueQuote, String> currency = text("Währung", VenueQuote::currency, ExchangeSort.CURRENCY);
        TableColumn<VenueQuote, String> bid = price("Geld", row -> row.bid().map(Quote::price), ExchangeSort.BID, true);
        TableColumn<VenueQuote, String> bidSize = text("Stück", row -> size(row.bid()), null);
        bidSize.setId("bid-size");
        TableColumn<VenueQuote, String> ask = price("Brief", row -> row.ask().map(Quote::price), ExchangeSort.ASK, false);
        TableColumn<VenueQuote, String> askSize = text("Stück", row -> size(row.ask()), null);
        askSize.setId("ask-size");
        TableColumn<VenueQuote, String> spread = text("Spread", row -> row.spread().map(ExchangesPanel::number).orElse("–"), ExchangeSort.SPREAD);
        TableColumn<VenueQuote, String> spreadPercent = text("Spread %", row -> row.spreadPercent()
                .map(value -> new DecimalFormat("0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value))
                .orElse("–"), ExchangeSort.SPREAD_PERCENT);
        TableColumn<VenueQuote, String> last = text("Letzter", row -> row.last().map(quote -> number(quote.price())).orElse("–"), ExchangeSort.LAST);
        TableColumn<VenueQuote, String> time = text("Zeit", row -> row.quoteTime().map(ExchangesPanel::time).orElse("–"), ExchangeSort.FRESHNESS);
        TableColumn<VenueQuote, String> quality = text("Aktualität", ExchangesPanel::qualityText, null);
        table.getColumns().addAll(List.of(venue, currency, bid, bidSize, ask, askSize, spread, spreadPercent, last, time, quality));
        TableColumns.of(table, "exchanges").fills(venue, 150).always(bid, ask, last)
                .optional(time, spreadPercent).together(bidSize, askSize).optional(currency, quality, spread)
                .numbers(bid, bidSize, ask, askSize, spread, spreadPercent, last, time)
                .explain(bid, "Zu diesem Kurs kannst du verkaufen").explain(ask, "Zu diesem Kurs kannst du kaufen")
                .explain(bidSize, "Stückzahl zum Geldkurs").explain(askSize, "Stückzahl zum Briefkurs")
                .explain(spread, "Abstand zwischen Geld und Brief").explain(spreadPercent, "Abstand zwischen Geld und Brief in Prozent")
                .explain(last, "Kurs des letzten Umsatzes").explain(time, "Zeitpunkt des jüngsten Kurses")
                .install();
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

    /** A new, independent chart window of this instrument on the chosen venue; no other window changes. */
    private void openChart() {
        VenueQuote row = table.getSelectionModel().getSelectedItem();
        if (row == null || instrument == null) return;
        workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument, row.listing()));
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

    private TableColumn<VenueQuote, String> text(String name, Function<VenueQuote, String> value, ExchangeSort sort) {
        TableColumn<VenueQuote, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new SimpleObjectProperty<>(value.apply(cell.getValue())));
        column.setUserData(sort);
        column.setSortable(sort != null);
        return column;
    }

    /** Price column; the best bid or ask of a currency is emphasised. */
    private TableColumn<VenueQuote, String> price(String name, Function<VenueQuote, Optional<BigDecimal>> value,
                                                 ExchangeSort sort, boolean bidSide) {
        TableColumn<VenueQuote, String> column = text(name, row -> value.apply(row).map(ExchangesPanel::number).orElse("–"), sort);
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
        return switch (row.freshness()) {
            case CURRENT -> row.quality().map(InstrumentText::priceAge).filter(text -> !text.isEmpty()).orElse("aktuell");
            case DELAYED -> "verzögert";
            case STALE -> "veraltet";
            case WAITING -> "noch kein Kurs";
            case FAILED -> "nicht verfügbar";
        };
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
