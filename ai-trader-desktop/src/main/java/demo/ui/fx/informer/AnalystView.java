package demo.ui.fx.informer;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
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
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;

/**
 * Analyst ratings of the selected security. comdirect shows them to logged-in customers only,
 * so the view reads them with the broker login's web session and says so when there is none.
 * The provider's consensus and the one AiTrader derives from the single ratings are shown
 * side by side and labelled as such; tables the reader could not interpret appear verbatim.
 */
public final class AnalystView extends BorderPane implements AutoCloseable {
    private final DesktopContext context;
    private final SecurityInformation information;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Analysten");
    private final StackPane content = new StackPane();
    private final Label status = new Label();
    private final IconButton source = new IconButton(Icons.WEB, "Quelle im Browser öffnen");
    private final Subscription events;
    private String isin = "";
    private String name = "";
    private boolean index;
    private AnalystOpinions snapshot;
    private boolean closed;
    private boolean loading;
    private String lastFailure;
    private final javafx.beans.value.ChangeListener<ConnectionController.State> connectionListener =
            (observable, before, now) -> connectionChanged(now);

    public AnalystView(DesktopContext context) {
        this.context = context;
        this.information = context.securityInfo();
        IconButton refresh = new IconButton(Icons.REFRESH, "Vom Comdirect Informer neu lesen (Kundensitzung nötig)");
        AdvisorMay.press(refresh).setOnAction(event -> refresh());
        source.setOnAction(event -> {
            if (snapshot != null) InformerUi.browse(snapshot.sourceUrl());
        });
        source.setDisable(true);
        Label caption = new Label("Analystenbewertungen");
        caption.getStyleClass().add("caption");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        setTop(new Toolbar(caption, grow, source, refresh));
        content.setAlignment(Pos.TOP_LEFT);
        setCenter(content);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);
        events = information == null ? () -> { } : information.observe(event -> Platform.runLater(() -> onEvent(event)));
        context.connection().stateProperty().addListener(connectionListener);
        show(null);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Follow the selection; a background read happens only with a customer session. */
    public void show(Instrument instrument) {
        isin = instrument == null ? "" : instrument.isin().strip().toUpperCase();
        name = instrument == null ? "" : instrument.name();
        index = instrument != null && instrument.isIndex();
        title.set(instrument == null ? "Analysten" : "Analysten · " + instrument.name());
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
            placeholder(instrument.name() + " ist ein Index; für Indizes gibt es keine Analystenbewertungen.");
            return;
        }
        if (isin.isEmpty()) {
            placeholder("Für " + instrument.name() + " ist keine ISIN bekannt, und die Instrumentdetails des Brokers lieferten keine."
                    + " Der Informer braucht eine ISIN; bitte Verbindung prüfen und neu auswählen.");
            return;
        }
        snapshot = information.analysts(isin).orElse(null);
        loading = information.authenticated() && information.analystsStale(isin);
        render();
        if (loading) load(false);
    }

    /** After a login the ratings are read without anyone asking for them. */
    private void connectionChanged(ConnectionController.State state) {
        if (closed || isin.isEmpty() || information == null) return;
        if (state == ConnectionController.State.CONNECTED && information.authenticated() && information.analystsStale(isin)) {
            loading = true;
            render();
            load(false);
        } else {
            render();
        }
    }

    /** The read ended, with or without a new snapshot: stop saying that it is running. */
    private void finished(String target) {
        if (closed || !target.equals(isin)) return;
        loading = false;
        if (snapshot == null) snapshot = information.analysts(isin).orElse(null);
        render();
        if (lastFailure != null) InformerUi.status(status, lastFailure);
    }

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
                if (forced) information.refreshAnalysts(target);
                else information.ensureAnalysts(target);
            } catch (RuntimeException ignored) {
                // Reported through the Failed event.
            } finally {
                Platform.runLater(() -> finished(target));
            }
        });
    }

    private void onEvent(SecurityInformation.Event event) {
        if (closed) return;
        switch (event) {
            case SecurityInformation.Event.AnalystsUpdated updated -> {
                if (updated.snapshot().isin().equalsIgnoreCase(isin)) {
                    snapshot = updated.snapshot();
                    render();
                }
            }
            case SecurityInformation.Event.Failed failed -> {
                if (failed.isin().equalsIgnoreCase(isin) && failed.what().startsWith("Analyst")) {
                    lastFailure = failed.message();
                    InformerUi.status(status, failed.message());
                }
            }
            case SecurityInformation.Event.Started started -> {
                if (started.isin().equalsIgnoreCase(isin) && started.what().startsWith("Analyst")) InformerUi.status(status, "Wird vom Comdirect Informer gelesen …");
            }
            case SecurityInformation.Event.FundamentalsUpdated ignored -> { }
        }
    }

    private void placeholder(String text) {
        content.getChildren().setAll(InformerUi.placeholder(text));
        InformerUi.status(status, "");
        source.setDisable(true);
    }

    private void render() {
        if (snapshot == null) {
            content.getChildren().setAll(loginHint("Analystenbewertungen zeigt comdirect nur angemeldeten Kunden."));
            InformerUi.status(status, "");
            source.setDisable(true);
            return;
        }
        source.setDisable(snapshot.sourceUrl().isEmpty());
        source.setTooltip(new Tooltip(snapshot.sourceUrl().isEmpty() ? "Quelle" : snapshot.sourceUrl()));
        String footer = InformerUi.provenance(snapshot.source(), snapshot.collectedAt(), snapshot.authenticated())
                + " · " + InformerUi.availability(snapshot.availability());
        if (snapshot.error() != null) footer += " · " + snapshot.error();
        InformerUi.status(status, footer);
        if (snapshot.availability() == DataAvailability.LOGIN_REQUIRED) {
            content.getChildren().setAll(loginHint("Analystenbewertungen zeigt comdirect nur angemeldeten Kunden."));
            return;
        }
        VBox box = new VBox(8);
        box.setPadding(new Insets(6, 8, 6, 8));
        snapshot.provider().ifPresent(consensus -> box.getChildren().add(consensusBox("Konsens laut comdirect", consensus)));
        // Houses name their targets in pence, euros or dollars; an average needs one currency.
        CurrencyRates rates = context.research() == null ? CurrencyRates.none() : context.research().findOr(CurrencyRates.class, CurrencyRates.none());
        snapshot.derived(rates::convert).ifPresent(consensus -> box.getChildren().add(consensusBox("Von AiTrader aus den Einzelbewertungen berechnet", consensus)));
        if (!snapshot.ratings().isEmpty()) box.getChildren().add(ratingTable());
        for (InfoSection section : snapshot.sections()) {
            // Tables the reader already interpreted would only repeat the rating table; others stay verbatim.
            if (!snapshot.ratings().isEmpty() && section.rows().size() == snapshot.ratings().size()) continue;
            box.getChildren().add(InformerUi.sectionTable(section));
        }
        if (box.getChildren().isEmpty()) box.getChildren().add(InformerUi.placeholder(index
                ? name + " ist ein Index; für Indizes gibt es keine Analystenbewertungen."
                : "Der Informer zeigt für dieses Wertpapier keine Analystenbewertungen."));
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        content.getChildren().setAll(scroll);
    }

    private Node loginHint(String lead) {
        String detail = lastFailure != null ? lastFailure : snapshot == null ? null : snapshot.error();
        return InformerUi.customerOnly(lead, context.connection().state() == ConnectionController.State.CONNECTED,
                loading, detail, () -> context.connection().connect());
    }

    private Node consensusBox(String caption, AnalystConsensus consensus) {
        Label head = new Label(caption + (consensus.asOf() == null ? "" : " · Stand " + consensus.asOf()));
        head.getStyleClass().add("caption");
        HBox counts = new HBox(10, chip("Kaufen", consensus.buy(), "price-up"), chip("Halten", consensus.hold(), ""),
                chip("Verkaufen", consensus.sell(), "price-down"));
        counts.setAlignment(Pos.CENTER_LEFT);
        if (consensus.analystCount() != null) counts.getChildren().add(new Label(consensus.analystCount() + " Analysten"));
        StringBuilder targets = new StringBuilder();
        if (consensus.averageTarget() != null) targets.append("Kursziel Ø ").append(money(consensus.averageTarget(), consensus.currency()));
        if (consensus.lowTarget() != null || consensus.highTarget() != null) {
            targets.append(targets.isEmpty() ? "Kursziel " : " · ").append("Spanne ")
                    .append(consensus.lowTarget() == null ? "–" : money(consensus.lowTarget(), ""))
                    .append(" bis ").append(consensus.highTarget() == null ? "–" : money(consensus.highTarget(), consensus.currency()));
        }
        VBox box = new VBox(3, head, counts);
        if (!targets.isEmpty()) box.getChildren().add(new Label(targets.toString()));
        box.setPadding(new Insets(2, 0, 4, 0));
        return box;
    }

    private static Label chip(String label, int count, String style) {
        Label chip = new Label(count + " " + label);
        if (!style.isEmpty()) chip.getStyleClass().add(style);
        return chip;
    }

    private static String money(java.math.BigDecimal value, String currency) {
        return String.format(Locale.GERMANY, "%,.2f", value) + (currency.isEmpty() ? "" : " " + currency);
    }

    private TableView<AnalystRating> ratingTable() {
        TableView<AnalystRating> table = new TableView<>();
        table.setId("analyst-ratings");
        TableColumn<AnalystRating, String> date = new TableColumn<>("Datum");
        date.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().date() == null ? "" : cell.getValue().date().toString()));
        date.setPrefWidth(90);
        TableColumn<AnalystRating, String> house = new TableColumn<>("Analysehaus");
        house.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().house()));
        house.setPrefWidth(170);
        TableColumn<AnalystRating, String> rating = new TableColumn<>("Bewertung");
        rating.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().rawRecommendation()));
        rating.setPrefWidth(110);
        TableColumn<AnalystRating, String> previous = new TableColumn<>("Vorher");
        previous.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().previous() == null ? "" : label(cell.getValue().previous())));
        previous.setPrefWidth(80);
        TableColumn<AnalystRating, String> target = new TableColumn<>("Kursziel");
        target.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().targetPrice() == null ? ""
                : money(cell.getValue().targetPrice(), cell.getValue().currency())));
        target.setStyle("-fx-alignment: CENTER-RIGHT;");
        target.setPrefWidth(110);
        TableColumn<AnalystRating, String> note = new TableColumn<>("Hinweis");
        note.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().note()));
        table.getColumns().addAll(List.of(date, house, rating, previous, target, note));
        previous.setVisible(snapshot.ratings().stream().anyMatch(entry -> entry.previous() != null));
        note.setVisible(snapshot.ratings().stream().anyMatch(entry -> !entry.note().isEmpty()));
        table.getItems().setAll(snapshot.ratings());
        table.prefHeightProperty().bind(Bindings.min(420, ThemeManager.get().row(24).multiply(snapshot.ratings().size()).add(34)));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        return table;
    }

    private static String label(AnalystRating.Recommendation recommendation) {
        return switch (recommendation) {
            case BUY -> "Kaufen";
            case HOLD -> "Halten";
            case SELL -> "Verkaufen";
            case OTHER -> "Sonstige";
        };
    }

    @Override public void close() {
        closed = true;
        context.connection().stateProperty().removeListener(connectionListener);
        events.close();
    }
}
