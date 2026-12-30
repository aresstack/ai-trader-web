package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketDepthFeed;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.DepthRow;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Read-only market depth (level 2) of the group's listing: bid and ask lines side by side with
 * size, price, cumulative size and cumulative average price. Never places orders. Each instance
 * keeps its own subscription, so several windows can show different listings or venues.
 */
final class MarketDepthPanel implements WorkspacePanel {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Markttiefe");
    private final BorderPane root = new BorderPane();
    private final Label status = new Label("");
    private final EmptyState empty = new EmptyState(Icons.LAYERS, "Noch kein Wert gewählt.");
    private final TableView<Line> table = new TableView<>();
    private final VenueChoice venueChoice;
    private final List<TableColumn<Line, String>> sums = new ArrayList<>();
    private final List<TableColumn<Line, String>> averages = new ArrayList<>();
    private final List<TableColumn<Line, String>> timeColumns = new ArrayList<>();
    private final TableColumns columns;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> resubscribe();
    private PanelState state;
    private Subscription subscription;
    private Listing listing;
    private boolean chosen;
    private BigDecimal largest = BigDecimal.ZERO;
    private long version;
    private boolean closed;

    MarketDepthPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        venueChoice = new VenueChoice(context, workspace, () -> this.state, venue -> {
            listing = venue;
            resubscribe();
        });
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        columns = configureTable();
        root.setCenter(table);
        root.setBottom(status);
        context.connection().stateProperty().addListener(connectionListener);
        resubscribe();
    }

    /** Both sides are the same, mirrored: what one side shows, the other shows as well. */
    private CheckMenuItem pairs(String text, List<TableColumn<Line, String>> both) {
        CheckMenuItem item = new CheckMenuItem(text);
        item.setSelected(both.stream().anyMatch(columns::isWanted));
        item.setOnAction(event -> columns.choose(item.isSelected(), both.toArray(TableColumn[]::new)));
        return item;
    }

    private TableColumns configureTable() {
        table.setId("market-depth");
        table.setPlaceholder(empty);
        // The best prices of both sides meet in the middle, everything else follows outwards.
        TableColumn<Line, String> bid = new TableColumn<>(BookSide.BID.label());
        bid.getColumns().addAll(List.of(time(BookSide.BID), average(BookSide.BID), sum(BookSide.BID), size(BookSide.BID), price(BookSide.BID)));
        TableColumn<Line, String> ask = new TableColumn<>(BookSide.ASK.label());
        ask.getColumns().addAll(List.of(price(BookSide.ASK), size(BookSide.ASK), sum(BookSide.ASK), average(BookSide.ASK), time(BookSide.ASK)));
        table.getColumns().addAll(List.of(bid, ask));
        List<TableColumn<Line, String>> all = new ArrayList<>(bid.getColumns().stream().map(MarketDepthPanel::same).toList());
        all.addAll(ask.getColumns().stream().map(MarketDepthPanel::same).toList());
        TableColumns columns = TableColumns.of(table, "market-depth").numbers(all.toArray(TableColumn[]::new));
        all.stream().filter(column -> !sums.contains(column) && !averages.contains(column) && !timeColumns.contains(column)).forEach(columns::always);
        // Bid and ask lose the same columns, so the book stays symmetrical in a narrow window.
        columns.together(sums.toArray(TableColumn[]::new)).together(averages.toArray(TableColumn[]::new))
                .together(timeColumns.toArray(TableColumn[]::new)).offAtFirst(timeColumns.toArray(TableColumn[]::new));
        sums.forEach(column -> columns.explain(column, "Menge vom besten Kurs bis zu dieser Zeile"));
        averages.forEach(column -> columns.explain(column, "Durchschnittskurs, wenn man bis zu dieser Zeile alles nimmt"));
        return columns.install();
    }

    @SuppressWarnings("unchecked")
    private static TableColumn<Line, String> same(TableColumn<Line, ?> column) {
        return (TableColumn<Line, String>) column;
    }

    private TableColumn<Line, String> price(BookSide side) {
        TableColumn<Line, String> column = value("Kurs", side, row -> row.entry().price().map(MarketDepthPanel::price)
                .orElse(side == BookSide.BID ? "billigst" : "bestens"));
        column.getStyleClass().add("depth-price");
        return column;
    }

    /** The bar behind a size shows it against the largest one of the book. */
    private TableColumn<Line, String> size(BookSide side) {
        TableColumn<Line, String> column = value("Menge", side, row -> number(row.entry().size()));
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                DepthRow row = empty || getTableRow() == null || getTableRow().getItem() == null ? null : getTableRow().getItem().side(side);
                double share = row == null || largest.signum() <= 0 ? 0 : Math.min(1, row.entry().size().doubleValue() / largest.doubleValue());
                String to = Math.round(share * 100) + "%";
                setStyle(share <= 0 ? "" : "-fx-background-color: linear-gradient(to " + (side == BookSide.BID ? "left" : "right")
                        + ", -at-accent-soft 0%, -at-accent-soft " + to + ", transparent " + to + ", transparent 100%);");
            }
        });
        return column;
    }

    private TableColumn<Line, String> time(BookSide side) {
        TableColumn<Line, String> column = value("Zeit", side, row -> row.entry().time().map(TIME::format).orElse(""));
        timeColumns.add(column);
        return column;
    }

    private TableColumn<Line, String> sum(BookSide side) {
        TableColumn<Line, String> column = value("Σ Menge", side, row -> number(row.cumulativeSize()));
        sums.add(column);
        return column;
    }

    private TableColumn<Line, String> average(BookSide side) {
        TableColumn<Line, String> column = value("Ø Kurs", side, row -> row.cumulativePrice().map(MarketDepthPanel::average).orElse("–"));
        averages.add(column);
        return column;
    }

    private static TableColumn<Line, String> value(String caption, BookSide side, Function<DepthRow, String> text) {
        TableColumn<Line, String> column = new TableColumn<>(caption);
        column.setSortable(false);
        column.setCellValueFactory(cell -> {
            DepthRow row = cell.getValue().side(side);
            return new SimpleStringProperty(row == null ? "" : text.apply(row));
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
        return List.of(venueChoice);
    }

    @Override public List<MenuItem> options() {
        return List.of(pairs("Summen anzeigen", sums), pairs("Durchschnittskurse anzeigen", averages), pairs("Zeiten anzeigen", timeColumns));
    }

    @Override public void apply(PanelState updated) {
        state = updated;
    }

    @Override public void selectionChanged(Selection selection) {
        listing = selection == null ? null : selection.listing();
        chosen = selection != null;
        title.set(selection == null ? "Markttiefe" : "Markttiefe – " + selection.instrument().name());
        venueChoice.show(selection);
        resubscribe();
    }

    @Override public void refresh() {
        resubscribe();
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        // Drop every line first: an order book from before would invite to act on offers that are gone.
        table.getItems().clear();
        setStatus("", null);
        empty.action(null, null);
        if (!chosen) {
            empty.show(Icons.LAYERS, "Noch kein Wert gewählt.");
            return;
        }
        if (Offline.is(context.connection())) {
            Offline.show(empty, context.connection(), "Das Orderbuch");
            return;
        }
        if (listing == null) {
            empty.loading("Handelsplatz wird ermittelt …");
            return;
        }
        empty.loading("Orderbuch wird geladen …");
        Listing target = listing;
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketDepth(target, MarketDepthFeed.DEFAULT_LEVELS,
                        depth -> Platform.runLater(() -> { if (!closed && version == request) show(depth); }),
                        error -> Platform.runLater(() -> { if (!closed && version == request) failed(error); }));
                Platform.runLater(() -> {
                    if (closed || version != request) closeOffThread(created);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> { if (!closed && version == request) failed(failure); });
            }
        });
    }

    private void failed(Throwable failure) {
        empty.show(Icons.ALERT, "Das Orderbuch konnte nicht geladen werden.").reason(InstrumentText.failure(failure))
                .action("Erneut versuchen", this::resubscribe);
        if (!table.getItems().isEmpty()) setStatus(InstrumentText.failure(failure), null);
    }

    void show(MarketDepth depth) {
        if (listing == null || !depth.listing().id().equals(listing.id())) return;
        largest = java.util.stream.Stream.concat(depth.bids().stream(), depth.asks().stream()).map(row -> row.entry().size())
                .max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        table.getItems().setAll(lines(depth));
        switch (depth.status()) {
            case PENDING -> empty.loading("Orderbuch wird geladen …");
            case AVAILABLE -> {
                empty.show(Icons.LAYERS, "Im Moment liegen hier keine Aufträge.");
                String age = InstrumentText.priceAge(depth.quality());
                setStatus((age.isEmpty() ? "" : age + " · ") + depth.receivedAt().map(TIME::format).orElse(""),
                        depth.bids().size() + " Zeilen Geld, " + depth.asks().size() + " Zeilen Brief");
            }
            case NOT_PROVIDED -> {
                empty.show(Icons.LAYERS, "Für diesen Handelsplatz gibt es kein Orderbuch.")
                        .reason("Der Broker liefert es hier nicht. Oft hilft ein anderer Handelsplatz oben im Fenster. "
                                + "Den besten Geld- und Briefkurs zeigt das Fenster „Kurse“.");
                setStatus("", null);
            }
            case INTERRUPTED -> {
                empty.loading("Verbindung zum Orderbuch unterbrochen …");
                setStatus("", null);
            }
        }
    }

    private void setStatus(String text, String details) {
        status.setText(text);
        status.setTooltip(details == null ? null : new Tooltip(details));
        status.setVisible(!text.isEmpty());
        status.setManaged(!text.isEmpty());
    }

    static List<Line> lines(MarketDepth depth) {
        List<Line> lines = new ArrayList<>(depth.levels());
        for (int i = 0; i < depth.levels(); i++) {
            lines.add(new Line(i < depth.bids().size() ? depth.bids().get(i) : null,
                    i < depth.asks().size() ? depth.asks().get(i) : null));
        }
        return lines;
    }

    private static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private static String price(BigDecimal value) {
        return new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    /** One digit more than a price, the same number in every line, so that the column can be read down. */
    private static String average(BigDecimal value) {
        return new DecimalFormat(value.abs().doubleValue() < 1 ? "0.0000" : "#,##0.000", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    private void retire() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) context.worker().execute(previous::close);
    }

    private void closeOffThread(Subscription value) {
        context.worker().execute(value::close);
    }

    @Override public void close() {
        closed = true;
        version++;
        venueChoice.close();
        context.connection().stateProperty().removeListener(connectionListener);
        retire();
    }

    /** One display row: the n-th bid and the n-th ask; the shorter side leaves its cells empty. */
    record Line(DepthRow bid, DepthRow ask) {
        DepthRow side(BookSide side) {
            return side == BookSide.BID ? bid : ask;
        }
    }
}
