package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The user's fee tariff in a table: read the rules, correct them against the broker's price list
 * and confirm them. Until confirmed, every fee stays "unbekannt"; nobody has to edit a file.
 * In demo mode the bundled synthetic tariff is shown read-only.
 */
public final class TariffView extends VBox {
    /** One rule as the texts of its row; what the table does not show is kept from the original. */
    static final class Row {
        FeeRule base;
        String venue, issuer, productGroup, side, minVolume, operator, fixed, percent, minimum, maximum, thirdParty, from, to;

        Row(FeeRule rule) {
            base = rule;
            venue = rule.venue();
            issuer = rule.issuer();
            productGroup = rule.productGroup();
            side = rule.side() == null ? "beide" : rule.side() == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
            minVolume = TradingText.input(rule.minVolume());
            operator = rule.operator() == null ? "" : rule.operator().label();
            fixed = TradingText.input(rule.feeSchedule().fixed());
            percent = TradingText.input(rule.feeSchedule().percent());
            minimum = TradingText.input(rule.feeSchedule().minimum());
            maximum = TradingText.input(rule.feeSchedule().maximum());
            thirdParty = TradingText.input(rule.thirdPartyCosts());
            from = rule.validFrom() == null ? "" : TradingText.date(rule.validFrom());
            to = rule.validTo() == null ? "" : TradingText.date(rule.validTo());
        }

        /** The rule as edited; a wrong entry names its column. */
        FeeRule toRule(Instant checkedAt) {
            OrderDraft.Side parsedSide = switch (side.strip().toLowerCase()) {
                case "", "beide" -> null;
                case "kauf" -> OrderDraft.Side.BUY;
                case "verkauf" -> OrderDraft.Side.SELL;
                default -> throw new IllegalArgumentException("Seite: bitte „Kauf“, „Verkauf“ oder „beide“.");
            };
            BigDecimal threshold = number("Schwelle", minVolume);
            VolumeOperator parsedOperator = null;
            if (threshold != null) {
                String wanted = operator.strip().toLowerCase();
                for (VolumeOperator candidate : VolumeOperator.values()) {
                    if (candidate.label().equalsIgnoreCase(wanted)) parsedOperator = candidate;
                }
                if (parsedOperator == null) throw new IllegalArgumentException("Vergleich: bitte „ab“ oder „über“ zur Schwelle angeben.");
            }
            return new FeeRule(base.id(), base.broker(), base.depotModel(), venue, issuer, productGroup, parsedSide, base.orderType(),
                    day("Gilt von", from), day("Gilt bis", to), base.currency(), threshold, parsedOperator, base.basis(),
                    new FeeSchedule(number("Festbetrag", fixed), number("Prozent", percent), number("Minimum", minimum),
                            number("Maximum", maximum)),
                    number("Fremdkosten", thirdParty), base.partialFills(), base.source(), checkedAt);
        }

        private static BigDecimal number(String column, String text) {
            if (text == null || text.isBlank()) return null;
            // "1.000" could be a thousand or one; a fee rule must not rest on a guess.
            if (text.strip().matches("\\d{1,3}(\\.\\d{3})+")) {
                throw new IllegalArgumentException(column + ": „" + text + "“ ist mehrdeutig. Bitte ohne Tausenderpunkt schreiben, "
                        + "z. B. 1000 oder 3,90.");
            }
            return TradingText.parse(text).orElseThrow(() -> new IllegalArgumentException(column + ": „" + text + "“ ist keine Zahl."));
        }

        private static LocalDate day(String column, String text) {
            if (text == null || text.isBlank()) return null;
            return TradingText.parseDate(text)
                    .orElseThrow(() -> new IllegalArgumentException(column + ": „" + text + "“ ist kein Datum (TT.MM.JJJJ)."));
        }
    }

    private final TradingMode mode;
    private final JsonFeeTariffSource source;
    private final Clock clock;
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableView<Row> table = new TableView<>(rows);
    private final Label state = new Label();
    private final Label status = new Label();
    private final TextField version = TradingUi.field("tariff-version", "z. B. 2026-01", 140);
    private final TextField origin = TradingUi.field("tariff-source", "Preisverzeichnis, Stand und Fundstelle", 420);
    private final CheckBox compared = new CheckBox("Ich habe diese Regeln mit dem aktuellen Preis- und Leistungsverzeichnis verglichen.");
    private final Button confirm = new Button("Tarif bestätigen und speichern");
    private final Button draft = new Button("Unbestätigt speichern");
    private Runnable onSaved = () -> { };
    private FeeTariff loaded;

    public TariffView(TradingMode mode, JsonFeeTariffSource source, Clock clock) {
        this.mode = mode;
        this.source = source;
        this.clock = clock;
        setSpacing(8);
        setPadding(new Insets(12));
        setStyle("-fx-padding: 12;");
        state.setId("tariff-state");
        state.setWrapText(true);
        status.setId("tariff-status");
        status.setWrapText(true);
        status.getStyleClass().add("caption");
        table.setId("tariff-rules");
        table.setEditable(mode != TradingMode.DEMO);
        table.setPlaceholder(TradingUi.placeholder("Keine Regeln. Ohne Regel bleibt jede Gebühr unbekannt."));
        column("Handelsplatz", 110, row -> row.venue, (row, value) -> row.venue = value);
        column("Emittent", 110, row -> row.issuer, (row, value) -> row.issuer = value);
        column("Produktgruppe", 105, row -> row.productGroup, (row, value) -> row.productGroup = value);
        column("Seite", 65, row -> row.side, (row, value) -> row.side = value);
        column("Vergleich", 75, row -> row.operator, (row, value) -> row.operator = value);
        column("Schwelle €", 80, row -> row.minVolume, (row, value) -> row.minVolume = value);
        column("Festbetrag €", 95, row -> row.fixed, (row, value) -> row.fixed = value);
        column("Prozent", 65, row -> row.percent, (row, value) -> row.percent = value);
        column("Minimum €", 80, row -> row.minimum, (row, value) -> row.minimum = value);
        column("Maximum €", 80, row -> row.maximum, (row, value) -> row.maximum = value);
        column("Fremdkosten €", 105, row -> row.thirdParty, (row, value) -> row.thirdParty = value);
        column("Gilt von", 85, row -> row.from, (row, value) -> row.from = value);
        column("Gilt bis", 85, row -> row.to, (row, value) -> row.to = value);
        VBox.setVgrow(table, Priority.ALWAYS);

        Button add = new Button("Regel hinzufügen");
        add.setId("tariff-add");
        add.setOnAction(event -> addRule());
        Button remove = new Button("Regel entfernen");
        remove.setId("tariff-remove");
        remove.setOnAction(event -> {
            Row chosen = table.getSelectionModel().getSelectedItem();
            if (chosen != null) rows.remove(chosen);
            touched();
        });
        compared.setId("tariff-compared");
        confirm.setId("tariff-confirm");
        confirm.setDisable(true);
        compared.selectedProperty().addListener((observable, before, checked) -> confirm.setDisable(!checked));
        confirm.setOnAction(event -> save(true));
        draft.setId("tariff-save-draft");
        draft.setOnAction(event -> save(false));
        boolean editable = mode != TradingMode.DEMO;
        for (javafx.scene.Node node : List.of(add, remove, compared, confirm, draft, version, origin)) node.setDisable(!editable);
        confirm.setDisable(true);

        Label help = TradingUi.muted("Zelle doppelt anklicken zum Ändern. Leer heißt bei Handelsplatz, Emittent und Produktgruppe "
                + "„für alle“, bei Fremdkosten „unbekannt“. Mehrere Namen mit | trennen, z. B. „STU|Stuttgart“. "
                + "„ab 1.000“ schließt genau 1.000 € ein, „über 1.000“ nicht.");
        help.setWrapText(true);
        help.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        state.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        getChildren().addAll(state, table, help, new HBox(6, add, remove),
                new HBox(6, TradingUi.caption("Version"), version, TradingUi.caption("Quelle"), origin),
                compared, new HBox(6, confirm, draft), status);
        reload();
    }

    public void setOnSaved(Runnable handler) {
        onSaved = handler == null ? () -> { } : handler;
    }

    private void column(String name, double width, Function<Row, String> read, BiConsumer<Row, String> write) {
        TableColumn<Row, String> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setSortable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(read.apply(cell.getValue())));
        column.setCellFactory(TextFieldTableCell.forTableColumn());
        column.setOnEditCommit(event -> {
            write.accept(event.getRowValue(), event.getNewValue() == null ? "" : event.getNewValue().strip());
            touched();
        });
        table.getColumns().add(column);
    }

    /** Any change withdraws the tick: what is confirmed must be what was compared. */
    private void touched() {
        compared.setSelected(false);
        status.setText("Geändert, noch nicht gespeichert.");
        table.refresh();
    }

    private void addRule() {
        Row chosen = table.getSelectionModel().getSelectedItem();
        String id = "regel-" + (rows.size() + 1) + "-" + clock.millis();
        FeeRule base = chosen != null ? chosen.base : new FeeRule(id, "", "", "", "", "", null, null, null, null, "EUR", null, null,
                FeeRule.Basis.ORDER_VOLUME, new FeeSchedule(null, null, null, null), null, FeeRule.PartialFillPolicy.UNKNOWN, "", null);
        Row row = chosen != null ? new Row(chosen.base) : new Row(base);
        row.base = new FeeRule(id, base.broker(), base.depotModel(), base.venue(), base.issuer(), base.productGroup(), base.side(),
                base.orderType(), base.validFrom(), base.validTo(), base.currency(), base.minVolume(), base.operator(), base.basis(),
                base.feeSchedule(), base.thirdPartyCosts(), base.partialFills(), "", null);
        rows.add(row);
        table.getSelectionModel().select(row);
        touched();
    }

    public void reload() {
        loaded = source.load(mode);
        rows.setAll(loaded.rules().stream().map(Row::new).toList());
        version.setText(loaded.version());
        origin.setText(loaded.verified() || mode == TradingMode.DEMO ? loaded.source() : "");
        compared.setSelected(false);
        status.setText("");
        showState();
    }

    private void showState() {
        String problem = mode == TradingMode.DEMO ? "" : source.problem();
        if (mode == TradingMode.DEMO) {
            state.setText("Demo-Tarif mit erfundenen Werten. Im Demo-Modus gilt nur dieser; der eigene Tarif wird im Echtbetrieb gepflegt.");
        } else if (!problem.isBlank()) {
            state.setText(problem + " Bis ein Tarif gespeichert ist, steht jede Gebühr als „unbekannt“ da.");
        } else if (loaded.verified()) {
            state.setText("Tarif „" + loaded.version() + "“ ist bestätigt. Gebühren werden nach diesen Regeln geschätzt; "
                    + "verbindlich ist nur die Kosteninformation des Brokers.");
        } else {
            state.setText("Dieser Tarif ist noch nicht bestätigt, die Werte sind Platzhalter. Bis zur Bestätigung steht jede Gebühr als "
                    + "„unbekannt“ da. Bitte die Regeln mit dem aktuellen Preisverzeichnis vergleichen, anpassen und unten bestätigen.");
        }
    }

    /** The tariff as the table shows it; throws with the row and column of a wrong entry. */
    FeeTariff edited(boolean verified) {
        Instant now = clock.instant();
        List<FeeRule> rules = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            try {
                Row row = rows.get(index);
                rules.add(row.toRule(verified ? now : row.base.checkedAt()));
            } catch (IllegalArgumentException wrong) {
                throw new IllegalArgumentException("Regel " + (index + 1) + ": " + wrong.getMessage());
            }
        }
        if (verified && rules.isEmpty()) throw new IllegalArgumentException("Ein Tarif ohne Regel kann nicht bestätigt werden.");
        if (verified && origin.getText().isBlank()) {
            throw new IllegalArgumentException("Bitte die Quelle nennen, z. B. „Preisverzeichnis Stand 01.2026“.");
        }
        String name = version.getText().isBlank() ? LocalDate.now(clock).toString() : version.getText().strip();
        return new FeeTariff(name, loaded.zone(), rules, origin.getText().strip(), verified);
    }

    private void save(boolean verified) {
        try {
            FeeTariff tariff = edited(verified);
            source.save(tariff);
            reload();
            status.setText(verified ? "Gespeichert und bestätigt. Die Vorschauen rechnen ab sofort damit."
                    : "Gespeichert, aber unbestätigt: Gebühren bleiben „unbekannt“.");
            onSaved.run();
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Der Tarif konnte nicht gespeichert werden." : failure.getMessage());
        }
    }

    /** Where the trading system keeps its files: the same directory the desk was assembled on. */
    static Path tradingDirectory() {
        String home = System.getProperty("aitrader.home");
        Path base = home != null && !home.isBlank() ? Path.of(home) : Path.of(System.getProperty("user.home"), ".ai-trader");
        return base.resolve("trading");
    }

    /** Open the tariff in a window of its own; {@code onSaved} lets the caller recalculate. */
    public static void open(Window owner, TradingMode mode, Clock clock, Runnable onSaved) {
        TariffView view = new TariffView(mode, new JsonFeeTariffSource(tradingDirectory()), clock);
        view.setOnSaved(onSaved);
        Stage stage = new Stage();
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        }
        stage.setTitle("Gebührentarif prüfen und bestätigen");
        Scene scene = new Scene(view, 1180, 520);
        if (owner != null && owner.getScene() != null) scene.getStylesheets().setAll(owner.getScene().getStylesheets());
        stage.setScene(scene);
        stage.show();
    }
}
