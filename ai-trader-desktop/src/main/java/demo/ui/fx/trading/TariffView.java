package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.InfoSign;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.WindowEdges;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.converter.DefaultStringConverter;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The single rules of the price list in a table, for conditions that a discount or a fixed price cannot say. It begins
 * with the rules that count now. Stored, they replace the bank's price list until the user goes back to it.
 */
public final class TariffView extends VBox {
    private static final String BOTH = "beide", BUY = "Kauf", SELL = "Verkauf";
    /** The product groups in the user's words. */
    private static final Map<String, String> GROUPS = groups();
    private static final String HELP = "Ein Doppelklick ändert ein Feld. Was leer ist, gilt für alle. Mehrere Namen trennst du mit einem Komma.\n\n"
            + "„ab 1.000“ schließt genau 1.000 € ein, „über 1.000“ nicht.\n\nIst leer, was die Börse nimmt, steht die Gebühr nur als „ab …“ da.\n\n"
            + "Passen mehrere Regeln auf eine Order, zählt die genaueste.";

    /** One rule as the texts of its row; what the table does not show is kept from the original. */
    static final class Row {
        FeeRule base;
        String venue, issuer, group, side, size, fixed, percent, minimum, maximum, exchange, from, to;

        Row(FeeRule rule) {
            base = rule;
            venue = listed(rule.venue());
            issuer = listed(rule.issuer());
            group = names(rule.productGroup()).map(name -> GROUPS.getOrDefault(name, name)).collect(Collectors.joining(", "));
            side = rule.side() == null ? BOTH : rule.side() == OrderDraft.Side.BUY ? BUY : SELL;
            size = rule.minVolume() == null || rule.operator() == null ? "" : rule.operator().label() + " " + TradingText.quantity(rule.minVolume());
            fixed = euros(rule.feeSchedule().fixed());
            percent = TradingText.input(rule.feeSchedule().percent());
            minimum = euros(rule.feeSchedule().minimum());
            maximum = euros(rule.feeSchedule().maximum());
            exchange = euros(rule.thirdPartyCosts());
            from = rule.validFrom() == null ? "" : TradingText.date(rule.validFrom());
            to = rule.validTo() == null ? "" : TradingText.date(rule.validTo());
        }

        /** The rule as edited; a wrong entry names its column. */
        FeeRule toRule(String source, Instant checkedAt) {
            OrderDraft.Side parsedSide = side.equals(BUY) ? OrderDraft.Side.BUY : side.equals(SELL) ? OrderDraft.Side.SELL : null;
            VolumeOperator operator = null;
            BigDecimal least = null;
            if (!size.isBlank()) {
                String wanted = size.strip().toLowerCase(Locale.GERMAN);
                operator = Arrays.stream(VolumeOperator.values()).filter(each -> wanted.startsWith(each.label())).findFirst().orElse(VolumeOperator.GTE);
                least = number("Ordergröße", wanted.startsWith(operator.label()) ? wanted.substring(operator.label().length()) : wanted);
            }
            return new FeeRule(base.id(), base.broker(), base.depotModel(), joined(names(venue)), joined(names(issuer)),
                    joined(names(group).map(TariffView::group)), parsedSide, base.orderType(), day("Gilt von", from), day("Gilt bis", to), base.currency(),
                    least, operator, base.basis(),
                    new FeeSchedule(number("Fest", fixed), number("Prozent", percent), number("Mindestens", minimum), number("Höchstens", maximum)),
                    number("Börse", exchange), base.partialFills(), source, checkedAt);
        }

        private static String euros(BigDecimal amount) {
            return amount == null ? "" : TradingText.price(amount);
        }

        private static BigDecimal number(String column, String text) {
            if (text == null || text.isBlank()) return null;
            return TradingText.parse(text).filter(value -> value.signum() >= 0)
                    .orElseThrow(() -> new IllegalArgumentException(column + ": „" + text.strip() + "“ ist kein Betrag."));
        }

        private static LocalDate day(String column, String text) {
            if (text == null || text.isBlank()) return null;
            return TradingText.parseDate(text)
                    .orElseThrow(() -> new IllegalArgumentException(column + ": „" + text + "“ ist kein Datum. Schreib zum Beispiel 31.12.2027."));
        }
    }

    private final JsonFeeTariffSource source;
    private final Clock clock;
    private final FeeTariff before;
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableView<Row> table = new TableView<>(rows);
    private final Label problem = new Label();

    public TariffView(JsonFeeTariffSource source, Clock clock) {
        this.source = source;
        this.clock = clock;
        before = source.load(TradingMode.LIVE);
        rows.setAll(before.rules().stream().map(Row::new).toList());
        getStyleClass().add("tariff");
        setSpacing(8);
        table.setId("tariff-rules");
        table.setEditable(true);
        table.setPlaceholder(TradingUi.placeholder("Ohne Regel wäre jede Gebühr unbekannt."));
        TableColumn<Row, String> venue = column("Handelsplatz", row -> row.venue, (row, value) -> row.venue = value);
        TableColumn<Row, String> issuer = column("Emittent", row -> row.issuer, (row, value) -> row.issuer = value);
        TableColumn<Row, String> group = column("Art", row -> row.group, (row, value) -> row.group = value);
        TableColumn<Row, String> side = column("Seite", row -> row.side, (row, value) -> row.side = value);
        side.setCellFactory(ComboBoxTableCell.forTableColumn(BOTH, BUY, SELL));
        TableColumn<Row, String> size = column("Ordergröße €", row -> row.size, (row, value) -> row.size = value);
        TableColumn<Row, String> fixed = column("Fest €", row -> row.fixed, (row, value) -> row.fixed = value);
        TableColumn<Row, String> percent = column("Prozent", row -> row.percent, (row, value) -> row.percent = value);
        TableColumn<Row, String> minimum = column("Mindestens €", row -> row.minimum, (row, value) -> row.minimum = value);
        TableColumn<Row, String> maximum = column("Höchstens €", row -> row.maximum, (row, value) -> row.maximum = value);
        TableColumn<Row, String> exchange = column("Börse €", row -> row.exchange, (row, value) -> row.exchange = value);
        TableColumn<Row, String> from = column("Gilt von", row -> row.from, (row, value) -> row.from = value);
        TableColumn<Row, String> to = column("Gilt bis", row -> row.to, (row, value) -> row.to = value);
        TableColumns.of(table, "fee-rules").scrolls().always(venue, issuer, group, side, size, fixed, percent, minimum, maximum, exchange, from, to)
                .numbers(size, fixed, percent, minimum, maximum, exchange)
                .explain(venue, "Name oder Kürzel des Handelsplatzes. „LiveTrading“ heißt: direkt mit der Bank gehandelt.")
                .explain(size, "Ab welchem Betrag die Regel gilt, zum Beispiel „ab 1.000“")
                .explain(fixed, "Dieser Betrag fällt bei jeder Order an, der Anteil in Prozent kommt dazu.")
                .explain(percent, "Anteil am Betrag der Order").explain(minimum, "So viel kostet die Order wenigstens.")
                .explain(maximum, "Mehr kostet die Order nie.").explain(exchange, "Was die Börse zusätzlich nimmt")
                .install();
        VBox.setVgrow(table, Priority.ALWAYS);

        Button add = new Button("Regel hinzufügen");
        add.setId("tariff-add");
        add.setOnAction(event -> addRule());
        Button remove = new Button("Regel entfernen");
        remove.setId("tariff-remove");
        remove.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(event -> rows.remove(table.getSelectionModel().getSelectedItem()));
        HBox tools = new HBox(6, add, remove, new InfoSign(HELP));
        tools.setAlignment(Pos.CENTER_LEFT);

        problem.setId("tariff-problem");
        problem.getStyleClass().add("tariff-problem");
        problem.setWrapText(true);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        problem.managedProperty().bind(problem.textProperty().isNotEmpty());
        problem.visibleProperty().bind(problem.managedProperty());
        getChildren().addAll(table, tools, problem);
    }

    private TableColumn<Row, String> column(String name, Function<Row, String> read, BiConsumer<Row, String> write) {
        TableColumn<Row, String> column = new TableColumn<>(name);
        column.setSortable(false);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(read.apply(cell.getValue())));
        column.setCellFactory(made -> new Cell(write));
        column.setOnEditCommit(event -> write.accept(event.getRowValue(), event.getNewValue() == null ? "" : event.getNewValue().strip()));
        table.getColumns().add(column);
        return column;
    }

    /** A new rule begins as a copy of the chosen one, because most rules differ in one or two things. */
    private void addRule() {
        Row chosen = table.getSelectionModel().getSelectedItem();
        FeeRule like = chosen != null ? chosen.base : new FeeRule("neu", "", "", "", "", "", null, null, null, null, "EUR", null, null,
                FeeRule.Basis.ORDER_VOLUME, new FeeSchedule(null, null, null, null), null, FeeRule.PartialFillPolicy.UNKNOWN, "", null);
        Row row = new Row(like);
        row.base = new FeeRule("regel-" + (rows.size() + 1) + "-" + clock.millis(), like.broker(), like.depotModel(), like.venue(), like.issuer(),
                like.productGroup(), like.side(), like.orderType(), like.validFrom(), like.validTo(), like.currency(), like.minVolume(), like.operator(),
                like.basis(), like.feeSchedule(), like.thirdPartyCosts(), like.partialFills(), "", null);
        rows.add(row);
        table.getSelectionModel().clearAndSelect(rows.size() - 1);
        table.scrollTo(row);
    }

    /** The rules as the table shows them; throws with the row and column of a wrong entry. */
    FeeTariff edited() {
        // What still stands in an open field counts.
        table.edit(-1, null);
        if (rows.isEmpty()) throw new IllegalArgumentException("Ohne Regel wäre jede Gebühr unbekannt. Mit „Abbrechen“ bleibt alles, wie es war.");
        Instant now = clock.instant();
        String named = "Eigene Regeln vom " + TradingText.date(LocalDate.ofInstant(now, before.zone()));
        List<FeeRule> rules = new ArrayList<>();
        for (Row row : rows) {
            try {
                rules.add(row.toRule(named, now));
            } catch (IllegalArgumentException wrong) {
                table.getSelectionModel().clearAndSelect(rows.indexOf(row));
                table.scrollTo(row);
                throw new IllegalArgumentException("Zeile " + (rows.indexOf(row) + 1) + ", " + wrong.getMessage());
            }
        }
        return new FeeTariff(named, before.zone(), rules, named, true);
    }

    /** Stores the rules; false when something in them is wrong, which the window then says. */
    boolean save() {
        try {
            source.save(edited());
            return true;
        } catch (RuntimeException failure) {
            problem.setText(failure.getMessage() == null ? "Die Regeln ließen sich nicht speichern." : failure.getMessage());
            return false;
        }
    }

    /** Shows the rules in a window of their own and waits until it is closed; {@code saved} runs when they were stored. */
    public static void open(Window owner, JsonFeeTariffSource source, Clock clock, Runnable saved) {
        TariffView view = new TariffView(source, clock);
        Dialog<Void> dialog = Dialogs.decorate(new Dialog<>());
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Preisliste ändern");
        dialog.setResizable(true);
        DialogPane pane = dialog.getDialogPane();
        ButtonType save = new ButtonType("Speichern", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(save, new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE));
        pane.setContent(view);
        pane.setPrefSize(Math.min(1230, Dialogs.screen(owner).getWidth() - 24), Math.min(560, Dialogs.screen(owner).getHeight() - 24));
        boolean[] stored = new boolean[1];
        pane.lookupButton(save).addEventFilter(ActionEvent.ACTION, event -> {
            stored[0] = view.save();
            if (!stored[0]) event.consume();
        });
        Stage stage = (Stage) pane.getScene().getWindow();
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            Dialogs.keepOn(Dialogs.screen(owner), stage);
            WindowEdges.install(stage, pane, () -> { });
        });
        dialog.showAndWait();
        if (stored[0]) saved.run();
    }

    /** A field that keeps what was typed when the user goes on without pressing Enter; Esc drops it. */
    private static final class Cell extends TextFieldTableCell<Row, String> {
        private final BiConsumer<Row, String> write;
        private boolean dropped;

        Cell(BiConsumer<Row, String> write) {
            super(new DefaultStringConverter());
            this.write = write;
            addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() != KeyCode.ESCAPE || !isEditing()) return;
                // Leaves the field and not the whole window.
                event.consume();
                dropped = true;
                cancelEdit();
                dropped = false;
            });
        }

        @Override public void cancelEdit() {
            String typed = !dropped && getGraphic() instanceof TextField field ? field.getText().strip() : null;
            Row row = getTableRow() == null ? null : getTableRow().getItem();
            super.cancelEdit();
            if (typed == null || row == null || typed.equals(getItem())) return;
            write.accept(row, typed);
            getTableView().refresh();
        }
    }

    private static Map<String, String> groups() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("SHARE", "Aktien");
        names.put("ETF", "ETFs");
        names.put("WARRANT", "Optionsscheine");
        names.put("KNOCK_OUT", "Knock-outs");
        names.put("CERTIFICATE", "Zertifikate");
        return names;
    }

    /** "Optionsscheine", or "Optionsschein", as the price list calls it. */
    private static String group(String written) {
        String wanted = written.toLowerCase(Locale.GERMAN);
        return GROUPS.entrySet().stream()
                .filter(group -> group.getValue().toLowerCase(Locale.GERMAN).startsWith(wanted) && wanted.length() >= group.getValue().length() - 1)
                .map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Art: „" + written + "“ gibt es hier nicht. Möglich sind " + String.join(", ", GROUPS.values()) + "."));
    }

    private static Stream<String> names(String text) {
        return Arrays.stream((text == null ? "" : text).split("[|,;]")).map(String::strip).filter(name -> !name.isEmpty());
    }

    private static String listed(String names) {
        return names(names).collect(Collectors.joining(", "));
    }

    private static String joined(Stream<String> names) {
        return names.collect(Collectors.joining("|"));
    }
}
