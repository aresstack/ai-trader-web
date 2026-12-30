package demo.ui.fx.informer;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Company information of the selected security from the Informer: profile and master data,
 * the fiscal-year balance figures, the dividend history and the customer-only forecast. Shows
 * the stored snapshot at once, refreshes on request or when the snapshot is older than the
 * configured age, and names source, time and availability of what it shows.
 */
public final class CompanyView extends BorderPane implements AutoCloseable {
    private final DesktopContext context;
    private final SecurityInformation information;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Unternehmen");
    private final ToggleGroup sections = AdvisorMay.name(new ToggleGroup(), "Ansicht");
    private final StackPane content = new StackPane();
    private final Label status = new Label();
    private final IconButton source = new IconButton(Icons.LINK, "Quelle im Browser öffnen");
    private final Subscription events;
    private String isin = "";
    private String name = "";
    private SecurityFundamentals snapshot;
    private boolean closed;
    private boolean loading;
    private String lastFailure;
    private final javafx.beans.value.ChangeListener<ConnectionController.State> connectionListener =
            (observable, before, now) -> connectionChanged(now);

    public CompanyView(DesktopContext context) {
        this.context = context;
        this.information = context.securityInfo();
        ToggleButton profile = pill("Profil", "profile");
        ToggleButton balance = pill("Bilanz", "balance");
        ToggleButton dividends = pill("Dividende", "dividends");
        ToggleButton forecast = pill("Prognose", "forecast");
        profile.setSelected(true);
        sections.selectedToggleProperty().addListener((observable, oldValue, toggle) -> {
            if (toggle == null) oldValue.setSelected(true);
            else render();
        });
        IconButton refresh = new IconButton(Icons.REFRESH, "Vom Comdirect Informer neu lesen");
        AdvisorMay.press(refresh).setOnAction(event -> refresh());
        source.setOnAction(event -> {
            if (snapshot != null) InformerUi.browse(snapshot.sourceUrl());
        });
        source.setDisable(true);
        Region grow = new Region();
        javafx.scene.layout.HBox.setHgrow(grow, Priority.ALWAYS);
        setTop(new Toolbar(profile, balance, dividends, forecast, grow, source, refresh));
        content.setAlignment(Pos.TOP_LEFT);
        setCenter(content);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);
        events = information == null ? () -> { } : information.observe(event -> Platform.runLater(() -> onEvent(event)));
        context.connection().stateProperty().addListener(connectionListener);
        show(null);
    }

    private ToggleButton pill(String text, String id) {
        ToggleButton button = new ToggleButton(text);
        button.setId("company-" + id);
        button.getStyleClass().add("pill");
        button.setToggleGroup(sections);
        button.setFocusTraversable(false);
        return button;
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Follow the selection: stored data at once, a refresh in the background when it is stale. */
    public void show(Instrument instrument) {
        isin = instrument == null ? "" : instrument.isin().strip().toUpperCase();
        name = instrument == null ? "" : instrument.name();
        title.set(instrument == null ? "Unternehmen" : "Unternehmen · " + instrument.name());
        snapshot = null;
        lastFailure = null;
        loading = false;
        if (information == null) {
            placeholder("Informer-Datenerhebung nicht verfügbar.");
            return;
        }
        if (instrument == null) {
            placeholder("Kein Instrument ausgewählt");
            return;
        }
        if (isin.isEmpty() && instrument.isIndex()) {
            // An index has no ISIN at the broker, and the Informer has nothing for it anyway.
            placeholder(instrument.name() + " ist ein Index; für Indizes gibt es keine Unternehmensdaten.");
            return;
        }
        if (isin.isEmpty()) {
            placeholder("Für " + instrument.name() + " ist keine ISIN bekannt, und die Instrumentdetails des Brokers lieferten keine."
                    + " Der Informer braucht eine ISIN; bitte Verbindung prüfen und neu auswählen.");
            return;
        }
        snapshot = information.fundamentals(isin).orElse(null);
        loading = information.fundamentalsStale(isin);
        render();
        if (loading) load(false);
    }

    /** After a login the customer-only forecast is read without anyone asking for it. */
    private void connectionChanged(ConnectionController.State state) {
        if (closed || isin.isEmpty() || information == null) return;
        if (state == ConnectionController.State.CONNECTED && information.fundamentalsStale(isin)) {
            loading = true;
            render();
            load(false);
        } else {
            render();
        }
    }

    /** Manual refresh: always reads, regardless of age. */
    public void refresh() {
        if (!isin.isEmpty() && information != null) load(true);
    }

    private void load(boolean forced) {
        String target = isin;
        loading = true;
        lastFailure = null;
        InformerUi.status(status, "Wird vom Comdirect Informer gelesen …");
        context.worker().execute(() -> {
            try {
                if (forced) information.refreshFundamentals(target);
                else information.ensureFundamentals(target);
            } catch (RuntimeException ignored) {
                // Reported through the Failed event.
            } finally {
                Platform.runLater(() -> finished(target));
            }
        });
    }

    /** The read ended, with or without a new snapshot: stop saying that it is running. */
    private void finished(String target) {
        if (closed || !target.equals(isin)) return;
        loading = false;
        if (snapshot == null) snapshot = information.fundamentals(isin).orElse(null);
        render();
        if (lastFailure != null) InformerUi.status(status, lastFailure);
    }

    private void onEvent(SecurityInformation.Event event) {
        if (closed) return;
        switch (event) {
            case SecurityInformation.Event.FundamentalsUpdated updated -> {
                if (updated.snapshot().isin().equalsIgnoreCase(isin)) {
                    snapshot = updated.snapshot();
                    render();
                }
            }
            case SecurityInformation.Event.Failed failed -> {
                if (failed.isin().equalsIgnoreCase(isin) && failed.what().startsWith("Fundamental")) {
                    lastFailure = failed.message();
                    InformerUi.status(status, failed.message());
                }
            }
            case SecurityInformation.Event.Started started -> {
                if (started.isin().equalsIgnoreCase(isin) && started.what().startsWith("Fundamental")) InformerUi.status(status, "Wird vom Comdirect Informer gelesen …");
            }
            case SecurityInformation.Event.AnalystsUpdated ignored -> { }
        }
    }

    private void placeholder(String text) {
        content.getChildren().setAll(InformerUi.placeholder(text));
        InformerUi.status(status, "");
        source.setDisable(true);
    }

    private void render() {
        if (snapshot == null) {
            if (!isin.isEmpty()) placeholder("Noch keine Daten für " + name + ". Über Aktualisieren vom Comdirect Informer lesen.");
            return;
        }
        source.setDisable(snapshot.sourceUrl().isEmpty());
        source.setTooltip(new Tooltip(snapshot.sourceUrl().isEmpty() ? "Quelle" : snapshot.sourceUrl()));
        String footer = InformerUi.provenance(snapshot.source(), snapshot.collectedAt(), snapshot.authenticated());
        if (snapshot.availability() != DataAvailability.AVAILABLE) footer += " · " + InformerUi.availability(snapshot.availability());
        if (snapshot.error() != null) footer += " · " + snapshot.error();
        InformerUi.status(status, footer);
        ToggleButton selected = (ToggleButton) sections.getSelectedToggle();
        String id = selected == null ? "company-profile" : selected.getId();
        Node pane = switch (id) {
            case "company-balance" -> balancePane();
            case "company-dividends" -> dividendPane();
            case "company-forecast" -> forecastPane();
            default -> profilePane();
        };
        content.getChildren().setAll(pane);
    }

    // ── Profil ────────────────────────────────────────────────

    private Node profilePane() {
        GridPane facts = new GridPane();
        facts.setHgap(12);
        facts.setVgap(3);
        facts.setPadding(new Insets(8, 10, 4, 10));
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(110);
        facts.getColumnConstraints().add(labels);
        Map<String, String> rows = new LinkedHashMap<>();
        if (!snapshot.profile().branch().isEmpty()) rows.put("Branche", snapshot.profile().branch());
        for (FundamentalFigure figure : snapshot.figures()) {
            if (figure.period().isEmpty()) rows.put(figure.label(), figure.rawText());
        }
        snapshot.profile().attributes().forEach(rows::putIfAbsent);
        int row = 0;
        for (Map.Entry<String, String> entry : rows.entrySet()) {
            Label key = new Label(entry.getKey());
            key.getStyleClass().add("caption");
            Label value = new Label(entry.getValue());
            value.setWrapText(true);
            facts.add(key, 0, row);
            facts.add(value, 1, row);
            row++;
        }
        VBox box = new VBox(6, facts);
        if (!snapshot.profile().description().isEmpty()) {
            Label description = new Label(snapshot.profile().description());
            description.setWrapText(true);
            description.setPadding(new Insets(4, 10, 8, 10));
            description.maxWidthProperty().bind(widthProperty().subtract(24));
            box.getChildren().add(description);
        }
        if (rows.isEmpty() && snapshot.profile().description().isEmpty()) {
            box.getChildren().add(InformerUi.placeholder("Der Informer zeigt für dieses Wertpapier kein Portrait."));
        }
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return scroll;
    }

    // ── Bilanz ────────────────────────────────────────────────

    /** Figures with a fiscal year as columns, historical years only; estimates live in the forecast. */
    private Node balancePane() {
        List<String> periods = snapshot.periods().stream().filter(period -> period.matches("(19|20)\\d{2}")).toList();
        List<String> labels = new ArrayList<>();
        for (FundamentalFigure figure : snapshot.figures()) {
            if (periods.contains(figure.period()) && !labels.contains(figure.label())) labels.add(figure.label());
        }
        if (periods.isEmpty() || labels.isEmpty()) return InformerUi.placeholder("Der Informer zeigt für dieses Wertpapier keine Jahresbilanz.");
        return figureTable(labels, periods, "company-balance-table");
    }

    private TableView<String> figureTable(List<String> labels, List<String> periods, String id) {
        TableView<String> table = new TableView<>();
        table.setId(id);
        TableColumn<String, String> label = new TableColumn<>("Kennzahl");
        label.setCellValueFactory(cell -> new SimpleStringProperty(labelWithUnit(cell.getValue(), periods)));
        label.setPrefWidth(220);
        label.setMinWidth(140);
        label.setSortable(false);
        table.getColumns().add(label);
        for (String period : periods) {
            TableColumn<String, String> column = new TableColumn<>(period);
            column.setCellValueFactory(cell -> new SimpleStringProperty(snapshot.figure(cell.getValue(), period)
                    .map(FundamentalFigure::rawText).orElse("")));
            column.setPrefWidth(84);
            column.setMinWidth(60);
            column.setSortable(false);
            column.setStyle("-fx-alignment: CENTER-RIGHT;");
            table.getColumns().add(column);
        }
        table.getItems().setAll(labels);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Keine Kennzahlen"));
        return table;
    }

    /** "Umsatz (EUR)" when the cells carry a plain currency; scale words stay in the cells themselves. */
    private String labelWithUnit(String label, List<String> periods) {
        for (String period : periods) {
            FundamentalFigure figure = snapshot.figure(label, period).orElse(null);
            if (figure == null || figure.unit().isEmpty()) continue;
            String unit = figure.unit().replace("Mrd.", "").replace("Mio.", "").replace("Tsd.", "").strip();
            return unit.isEmpty() ? label : label + " (" + unit + ")";
        }
        return label;
    }

    // ── Dividende ─────────────────────────────────────────────

    private Node dividendPane() {
        if (snapshot.dividends().isEmpty()) return InformerUi.placeholder("Der Informer zeigt für dieses Wertpapier keine Dividendenhistorie.");
        TableView<DividendRecord> table = new TableView<>();
        table.setId("company-dividends-table");
        TableColumn<DividendRecord, String> period = new TableColumn<>("Jahr");
        period.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().period()));
        period.setPrefWidth(70);
        TableColumn<DividendRecord, String> amount = new TableColumn<>("Dividende");
        amount.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().amount() == null ? "–"
                : String.format(java.util.Locale.GERMANY, "%,.2f", cell.getValue().amount())));
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");
        amount.setPrefWidth(90);
        TableColumn<DividendRecord, String> currency = new TableColumn<>("Währung");
        currency.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().currency()));
        currency.setPrefWidth(70);
        TableColumn<DividendRecord, String> yield = new TableColumn<>("Rendite");
        yield.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().yield() == null ? "–"
                : String.format(java.util.Locale.GERMANY, "%,.2f %%", cell.getValue().yield())));
        yield.setStyle("-fx-alignment: CENTER-RIGHT;");
        yield.setPrefWidth(80);
        TableColumn<DividendRecord, String> date = new TableColumn<>("Datum");
        date.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().date() == null ? "" : cell.getValue().date().toString()));
        date.setPrefWidth(90);
        TableColumn<DividendRecord, String> note = new TableColumn<>("Hinweis");
        note.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().note()));
        table.getColumns().addAll(List.of(period, amount, currency, yield, date, note));
        boolean anyDate = snapshot.dividends().stream().anyMatch(dividend -> dividend.date() != null);
        boolean anyNote = snapshot.dividends().stream().anyMatch(dividend -> !dividend.note().isEmpty());
        date.setVisible(anyDate);
        note.setVisible(anyNote);
        table.getItems().setAll(snapshot.dividends());
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        return table;
    }

    // ── Prognose ──────────────────────────────────────────────

    private Node forecastPane() {
        if (snapshot.forecast() == DataAvailability.LOGIN_REQUIRED) {
            VBox box = InformerUi.customerOnly("Die Bilanzprognose (geschätzte Kennzahlen wie KGV, KBV, KUV) zeigt comdirect nur angemeldeten Kunden.",
                    context.connection().state() == ConnectionController.State.CONNECTED, loading, snapshot.error(),
                    () -> context.connection().connect());
            return box;
        }
        if (snapshot.forecast() == DataAvailability.UNAVAILABLE) {
            return InformerUi.placeholder("Der Informer zeigt für dieses Wertpapier keine Bilanzprognose.");
        }
        List<String> periods = snapshot.periods().stream().filter(period -> period.endsWith("e")).toList();
        List<String> labels = new ArrayList<>();
        for (FundamentalFigure figure : snapshot.figures()) {
            if (periods.contains(figure.period()) && !labels.contains(figure.label())) labels.add(figure.label());
        }
        VBox box = new VBox(8);
        box.setPadding(new Insets(6, 8, 6, 8));
        if (!labels.isEmpty()) box.getChildren().add(figureTable(labels, periods, "company-forecast-table"));
        for (InfoSection section : snapshot.sections()) box.getChildren().add(InformerUi.sectionTable(section));
        if (box.getChildren().isEmpty()) box.getChildren().add(InformerUi.placeholder("Die Prognoseseite enthielt keine Tabellen."));
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        return scroll;
    }

    @Override public void close() {
        closed = true;
        context.connection().stateProperty().removeListener(connectionListener);
        events.close();
    }
}
