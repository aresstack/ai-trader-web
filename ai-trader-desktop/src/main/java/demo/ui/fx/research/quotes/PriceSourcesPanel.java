package demo.ui.fx.research.quotes;

import com.aresstack.aitrader.adapter.comdirect.quotes.MorganStanleyIndicationSource;
import com.aresstack.aitrader.adapter.demo.trading.marketdata.DemoPriceSources;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.sources.Watched;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.trading.marketdata.PriceSource;
import com.aresstack.aitrader.application.trading.marketdata.PriceSourceTable;
import com.aresstack.aitrader.application.trading.marketdata.PriceSourceTable.Row;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequests;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceGrade;
import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * "Kursquellen": every source of the selected instrument's underlying side by side with a
 * quality grade, and which of them serves analysis, alerts and order decisions. Selecting a
 * product shows its underlying. Only a row marked "handelbar: ja" is a price one can trade at;
 * indications and derived values are worded as such in every row.
 */
public final class PriceSourcesPanel implements WorkspacePanel {
    public static final String TITLE = "Kursquellen";
    private static final Duration INTERVAL = Duration.ofSeconds(5);

    private final TradingDesk desk;
    private final MarketDataAggregation aggregation;
    private final Executor worker;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(TITLE);
    private final BorderPane root = new BorderPane();
    private final Label selection = new Label();
    private final TableView<Row> table = new TableView<>();
    private final Label status = new Label();
    private Instrument instrument;
    private Subscription subscription;
    private long version;
    private boolean closed;

    /** The panel on the trading desk of the context; in demo mode the synthetic demo sources are added. */
    public static PriceSourcesPanel create(PanelState state, DesktopContext context, FxWorkspace workspace) {
        TradingDesk desk = context.trading();
        // Demo mode never leaves the machine; the issuer page is asked only on real data and unless switched off.
        List<PriceSource> extra = desk.mode() == TradingMode.DEMO
                ? List.of(new DemoPriceSources(desk.data(), desk.environment().clock()))
                : MorganStanleyIndicationSource.enabled()
                ? List.of(new MorganStanleyIndicationSource(desk.data(), desk.environment().clock(), Watched.requests(MarketIntel.get().sources(),
                        SourceCatalog.MORGAN_STANLEY.id(), Watched.UNDERLYINGS))) : List.of();
        return new PriceSourcesPanel(desk, MarketDataModule.create(desk.environment(), desk.data(), extra, Map.of()), context.worker());
    }

    public PriceSourcesPanel(TradingDesk desk, MarketDataAggregation aggregation, Executor worker) {
        this.desk = desk;
        this.aggregation = aggregation;
        this.worker = worker;
        root.getStyleClass().add("price-sources");
        selection.setId("price-sources-selection");
        selection.getStyleClass().add("price-sources-selection");
        selection.setWrapText(true);
        selection.setMaxWidth(Double.MAX_VALUE);
        configureTable();
        status.setId("price-sources-status");
        status.getStyleClass().add("panel-status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);
        TitledPane providers = new TitledPane("Anbieter und zulässiger Zugriff", providers());
        providers.setId("price-sources-providers");
        providers.setExpanded(false);
        providers.setAnimated(false);
        root.setTop(selection);
        root.setCenter(table);
        root.setBottom(new VBox(status, providers));
        showIdle();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection chosen) {
        Instrument next = chosen == null ? null : chosen.instrument();
        if (next != null && instrument != null && next.id().equals(instrument.id())) return;
        instrument = next;
        restart();
    }

    @Override public void refresh() {
        restart();
    }

    @Override public void close() {
        closed = true;
        retire();
        aggregation.close();
    }

    private void restart() {
        retire();
        long request = ++version;
        table.getItems().clear();
        if (instrument == null) {
            title.set(TITLE);
            showIdle();
            return;
        }
        title.set(TITLE + " – " + instrument.name());
        selection.setText("Quellen werden gelesen …");
        status.setText("");
        InstrumentRef selected = InstrumentRef.of(instrument);
        worker.execute(() -> {
            UnderlyingRequest built;
            try {
                built = UnderlyingRequests.forInstrument(desk.data(), desk.derivatives(), selected);
            } catch (RuntimeException failure) {
                built = UnderlyingRequest.of(new com.aresstack.aitrader.domain.trading.UnderlyingId(selected.key()), selected);
            }
            Subscription created = aggregation.follow(built, INTERVAL, price -> Platform.runLater(() -> {
                if (!closed && version == request) show(price);
            }));
            Platform.runLater(() -> {
                if (closed || version != request) created.close();
                else subscription = created;
            });
        });
    }

    private void retire() {
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) previous.close();
    }

    private void showIdle() {
        selection.setText("Instrument wählen: gezeigt werden alle Kursquellen seines Basiswerts.");
        status.setText("");
    }

    /** Shows one consolidated picture; also the entry for tests. */
    public void show(ConsolidatedPrice price) {
        Row kept = table.getSelectionModel().getSelectedItem();
        List<Row> rows = PriceSourceTable.rows(price);
        table.getItems().setAll(rows);
        if (kept != null) {
            rows.stream().filter(row -> row.rating().candidate().sourceId().equals(kept.rating().candidate().sourceId())).findFirst()
                    .ifPresent(row -> table.getSelectionModel().select(row));
        }
        String head = price.name() + (price.currency().isEmpty() ? "" : " in " + price.currency())
                + (price.phase() == null || price.phase() == com.aresstack.aitrader.domain.trading.marketdata.MarketPhase.UNKNOWN
                ? "" : " · " + price.phase().label())
                + (desk.mode() == TradingMode.DEMO ? " · Demo-Daten" : "");
        selection.setText(head + "\n" + String.join("\n", PriceSourceTable.selection(price)));
        status.setText(PriceSourceTable.findings(price));
    }

    private void configureTable() {
        table.setId("price-sources-table");
        table.setPlaceholder(new Label("Keine Kursquelle für dieses Instrument."));
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        TableColumn<Row, String> grade = column("Note", Row::grade, 54, false);
        grade.setCellFactory(ignored -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeIf(name -> name.startsWith("price-grade-"));
                Row row = empty ? null : getTableRow().getItem();
                setText(empty ? null : item);
                if (row != null) {
                    getStyleClass().add(gradeClass(row.rating().grade()));
                    setTooltip(new Tooltip(row.gradeLabel()));
                } else {
                    setTooltip(null);
                }
            }
        });
        table.getColumns().addAll(List.of(grade,
                column("Quelle", Row::source, 200, false),
                column("Art", Row::kind, 215, false),
                column("Kurs", Row::price, 86, true),
                column("Währ.", Row::currency, 58, false),
                column("Alter", Row::age, 70, true),
                column("Abw.", Row::deviation, 70, true),
                column("Qualität", Row::gradeLabel, 185, false),
                column("handelbar", Row::tradable, 88, false),
                column("Analyse", Row::analysis, 72, false),
                column("Warnung", Row::alert, 78, false),
                column("Order", Row::order, 60, false),
                column("Herkunft", Row::origin, 260, false)));
        table.setRowFactory(ignored -> new TableRow<>() {
            @Override protected void updateItem(Row item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("price-source-unusable");
                if (!empty && item != null && item.rating().normalized().isEmpty()) getStyleClass().add("price-source-unusable");
                setTooltip(empty || item == null || item.detail().isBlank() ? null : new Tooltip(item.detail()));
            }
        });
    }

    private static TableColumn<Row, String> column(String name, Function<Row, String> value, double width, boolean right) {
        TableColumn<Row, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setSortable(false);
        if (right) column.setStyle("-fx-alignment: CENTER_RIGHT;");
        return column;
    }

    static String gradeClass(PriceGrade grade) {
        return switch (grade) {
            case TRADABLE_LIVE -> "price-grade-a";
            case LIVE_INDICATIVE -> "price-grade-b";
            case DERIVED -> "price-grade-c";
            case DELAYED -> "price-grade-d";
            case STALE -> "price-grade-e";
            case IMPLAUSIBLE -> "price-grade-f";
            case UNAVAILABLE -> "price-grade-none";
        };
    }

    private Node providers() {
        VBox box = new VBox(6);
        box.getStyleClass().add("price-sources-providers");
        for (ProviderAccess provider : aggregation.providers()) {
            Label name = new Label(provider.label() + " – " + provider.verdict().label());
            name.getStyleClass().add("price-sources-provider");
            Label text = new Label(provider.basis() + " " + provider.handling()
                    + (provider.termsUrl().isEmpty() ? "" : " (" + provider.termsUrl() + ", gelesen am "
                    + provider.checkedOn().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")) + ")"));
            text.setWrapText(true);
            text.getStyleClass().add("caption");
            box.getChildren().addAll(name, text);
        }
        return box;
    }
}
