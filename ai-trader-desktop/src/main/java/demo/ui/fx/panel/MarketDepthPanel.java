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
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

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
    private static final DateTimeFormatter RECEIVED = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Markttiefe");
    private final VBox root = new VBox(6);
    private final Label name = new Label("Kein Instrument ausgewählt.");
    private final Label status = new Label("");
    private final Label placeholder = new Label("Kein Instrument ausgewählt.");
    private final TableView<Line> table = new TableView<>();
    private final List<TableColumn<Line, String>> cumulativeColumns = new ArrayList<>();
    private final List<TableColumn<Line, String>> timeColumns = new ArrayList<>();
    private final CheckMenuItem showCumulative = new CheckMenuItem("Kumulierte Werte anzeigen");
    private final CheckMenuItem showTime = new CheckMenuItem("Zeitspalten anzeigen");
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> resubscribe();
    private Subscription subscription;
    private Listing listing;
    private long version;
    private boolean closed;

    MarketDepthPanel(DesktopContext context) {
        this.context = context;
        name.getStyleClass().add("heading");
        status.getStyleClass().add("caption");
        status.setWrapText(true);
        placeholder.getStyleClass().add("placeholder");
        placeholder.setWrapText(true);
        configureTable();
        showCumulative.setSelected(true);
        showCumulative.selectedProperty().addListener((observable, oldValue, visible) ->
                cumulativeColumns.forEach(column -> column.setVisible(visible)));
        showTime.setSelected(false);
        timeColumns.forEach(column -> column.setVisible(false));
        showTime.selectedProperty().addListener((observable, oldValue, visible) ->
                timeColumns.forEach(column -> column.setVisible(visible)));
        VBox.setVgrow(table, Priority.ALWAYS);
        root.setPadding(new Insets(8));
        root.getChildren().addAll(name, table, status);
        context.connection().stateProperty().addListener(connectionListener);
    }

    private void configureTable() {
        table.setId("market-depth");
        table.setPlaceholder(placeholder);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        TableColumn<Line, String> bid = new TableColumn<>(BookSide.BID.label());
        bid.getColumns().addAll(List.of(
                time(BookSide.BID),
                value("Menge", BookSide.BID, row -> number(row.entry().size()), false),
                price(BookSide.BID),
                cumulative("Σ Menge", BookSide.BID, row -> number(row.cumulativeSize())),
                cumulative("Ø Kurs", BookSide.BID, row -> row.cumulativePrice().map(MarketDepthPanel::average).orElse("–"))));
        TableColumn<Line, String> ask = new TableColumn<>(BookSide.ASK.label());
        ask.getColumns().addAll(List.of(
                cumulative("Ø Kurs", BookSide.ASK, row -> row.cumulativePrice().map(MarketDepthPanel::average).orElse("–")),
                cumulative("Σ Menge", BookSide.ASK, row -> number(row.cumulativeSize())),
                price(BookSide.ASK),
                value("Menge", BookSide.ASK, row -> number(row.entry().size()), false),
                time(BookSide.ASK)));
        table.getColumns().addAll(List.of(bid, ask));
    }

    private TableColumn<Line, String> price(BookSide side) {
        TableColumn<Line, String> column = value("Kurs", side, row -> row.entry().price().map(MarketDepthPanel::price)
                .orElse(side == BookSide.BID ? "billigst" : "bestens"), true);
        column.setMinWidth(60);
        return column;
    }

    private TableColumn<Line, String> time(BookSide side) {
        TableColumn<Line, String> column = value("Zeit", side,
                row -> row.entry().time().map(TIME::format).orElse(""), false);
        timeColumns.add(column);
        return column;
    }

    private TableColumn<Line, String> cumulative(String caption, BookSide side, Function<DepthRow, String> text) {
        TableColumn<Line, String> column = value(caption, side, text, false);
        Label header = new Label(caption);
        header.setTooltip(new javafx.scene.control.Tooltip(caption.startsWith("Σ")
                ? "Kumulierte Menge vom besten Kurs bis zu dieser Zeile"
                : "Mengengewichteter Durchschnittskurs vom besten Kurs bis zu dieser Zeile"));
        column.setText(null);
        column.setGraphic(header);
        cumulativeColumns.add(column);
        return column;
    }

    private static TableColumn<Line, String> value(String caption, BookSide side, Function<DepthRow, String> text,
                                                   boolean coloured) {
        TableColumn<Line, String> column = new TableColumn<>(caption);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(cell -> {
            DepthRow row = cell.getValue().side(side);
            return new SimpleStringProperty(row == null ? "" : text.apply(row));
        });
        column.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().removeAll("price-up", "price-down");
                if (coloured && !empty && item != null && !item.isEmpty()) {
                    getStyleClass().add(side == BookSide.BID ? "price-up" : "price-down");
                }
            }
        });
        column.setStyle("-fx-alignment: CENTER_RIGHT;");
        return column;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return List.of(showCumulative, showTime);
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        listing = selection == null ? null : selection.listing();
        name.setText(selection == null ? "Kein Instrument ausgewählt."
                : selection.instrument().name() + (listing == null ? "" : " · " + InstrumentText.listing(listing)));
        title.set(selection == null ? "Markttiefe" : "Markttiefe – " + selection.instrument().name());
        resubscribe();
    }

    @Override public void refresh() {
        resubscribe();
    }

    private void resubscribe() {
        retire();
        long request = ++version;
        // Drop every line first: nothing of the previous listing or connection survives.
        table.getItems().clear();
        status.setText("");
        if (listing == null) {
            placeholder.setText(name.getText());
            return;
        }
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            placeholder.setText("Für Markttiefe mit dem Broker verbinden.");
            return;
        }
        placeholder.setText("Markttiefe wird geladen …");
        Listing target = listing;
        context.worker().execute(() -> {
            try {
                Subscription created = context.overview().subscribeMarketDepth(target, MarketDepthFeed.DEFAULT_LEVELS,
                        depth -> Platform.runLater(() -> { if (!closed && version == request) show(depth); }),
                        error -> Platform.runLater(() -> { if (!closed && version == request) status.setText(InstrumentText.failure(error)); }));
                Platform.runLater(() -> {
                    if (closed || version != request) closeOffThread(created);
                    else subscription = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (closed || version != request) return;
                    placeholder.setText("Markttiefe ist nicht verfügbar.");
                    status.setText(InstrumentText.failure(failure));
                });
            }
        });
    }

    void show(MarketDepth depth) {
        if (listing == null || !depth.listing().id().equals(listing.id())) return;
        table.getItems().setAll(lines(depth));
        String received = depth.receivedAt().map(RECEIVED::format).orElse("–");
        switch (depth.status()) {
            case PENDING -> placeholder.setText("Markttiefe wird geladen …");
            case AVAILABLE -> {
                placeholder.setText("Das Orderbuch ist derzeit leer.");
                status.setText(depth.bids().size() + " Geld- / " + depth.asks().size() + " Briefzeilen · Qualität: "
                        + depth.quality() + " · empfangen " + received);
            }
            case NOT_PROVIDED -> {
                placeholder.setText("Für diesen Handelsplatz liefert der Broker keine Markttiefe "
                        + "(Level 2 nicht angeboten oder keine Marktdatenrechte). Geld/Brief siehe Kurse.");
                status.setText("Qualität: " + depth.quality() + " · empfangen " + received);
            }
            case INTERRUPTED -> {
                placeholder.setText("Datenstrom unterbrochen. Die Markttiefe wurde verworfen.");
                status.setText("");
            }
        }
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

    private static String average(BigDecimal value) {
        return new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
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
