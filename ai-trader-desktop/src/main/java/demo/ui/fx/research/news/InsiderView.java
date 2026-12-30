package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderRecord;
import com.aresstack.aitrader.domain.insider.InsiderSummary;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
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
import java.util.function.Function;

/**
 * Published insider reports of the selected stock, as optional additional information. Every
 * report line is listed with person, function, kind, amount and the link to the original report.
 * The summary counts persons, not lines, and keeps announced sales and option exercises apart
 * from executed trades. Nothing here rates the reports as good or bad for the stock.
 */
public final class InsiderView extends BorderPane implements AutoCloseable {
    /** Period of transaction days the summary and the list cover. */
    public enum Period {
        MONTH("30 Tage", 30), QUARTER("90 Tage", 90), YEAR("1 Jahr", 365), ALL("Alle", 0);

        private final String label;
        private final int days;

        Period(String label, int days) {
            this.label = label;
            this.days = days;
        }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yy");
    private final InsiderTrades trades;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Insidergeschäfte");
    private final TableView<InsiderRecord> table = new TableView<>();
    private final Label summary = new Label();
    private final Label status = new Label();
    private final ComboBox<Period> period = new CompactComboBox<>(value -> value.label);
    private final Button symbolButton = new Button("US-Symbol …");
    private final boolean compact;
    private Instrument instrument;
    private InsiderTrades.Result result;
    private Task<InsiderTrades.Result> active;
    private boolean closed;

    public InsiderView() {
        this(MarketIntel.get().insider(), false);
    }

    /**
     * @param trades  null shows a hint that no source is set up
     * @param compact true inside the stock briefing: no caption, limited height
     */
    public InsiderView(InsiderTrades trades, boolean compact) {
        this.trades = trades;
        this.compact = compact;
        period.getItems().setAll(Period.values());
        period.setValue(Period.QUARTER);
        period.setTooltip(new Tooltip("Zeitraum der Transaktionstage"));
        period.valueProperty().addListener((o, old, next) -> render());
        symbolButton.setId("insider-symbol");
        symbolButton.setFocusTraversable(false);
        symbolButton.setTooltip(new Tooltip("US-Tickersymbol des Instruments zuordnen oder ändern"));
        symbolButton.setOnAction(event -> assignSymbol());
        IconButton refresh = new IconButton(Icons.REFRESH, "Meldungen neu laden");
        AdvisorMay.press(refresh).setOnAction(event -> refresh());
        setTop(new Toolbar(period, symbolButton).spacer());
        ((Toolbar) getTop()).getChildren().add(refresh);
        summary.setId("insider-summary");
        summary.setWrapText(true);
        summary.setPadding(new Insets(6, 8, 6, 8));
        configureTable();
        VBox center = new VBox(AccessHint.of(SourceCatalog.SEC.id(), "Die SEC nennt Insidergeschäfte nur, wenn sie deinen Namen kennt.").then(this::refresh),
                summary, table);
        VBox.setVgrow(table, javafx.scene.layout.Priority.ALWAYS);
        if (compact) table.setPrefHeight(220);
        setCenter(center);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setId("insider-status");
        setBottom(status);
        show(null);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Follow the selection and load its reports in the background. */
    public void show(Instrument selected) {
        instrument = selected;
        result = null;
        title.set(selected == null ? "Insidergeschäfte" : "Insidergeschäfte · " + selected.name());
        symbolButton.setDisable(selected == null);
        symbolButton.setText("US-Symbol …");
        cancel();
        render();
        if (selected != null && trades != null) load(false);
    }

    public void refresh() {
        if (instrument != null && trades != null) load(true);
    }

    /** Last loaded result, e.g. for tests. */
    public InsiderTrades.Result result() {
        return result;
    }

    public void setPeriod(Period value) {
        period.setValue(value);
    }

    private void load(boolean force) {
        cancel();
        Instrument target = instrument;
        status.setText("Meldungen werden bei " + trades.sourceLabel() + " gelesen …");
        Task<InsiderTrades.Result> task = new Task<>() {
            @Override protected InsiderTrades.Result call() {
                return trades.load(target, force);
            }
        };
        active = task;
        task.setOnSucceeded(event -> {
            if (active != task || closed) return;
            active = null;
            result = task.getValue();
            render();
        });
        task.setOnFailed(event -> {
            if (active != task || closed) return;
            active = null;
            // The module failed as a whole; everything else in the application is untouched.
            status.setText("Insidermeldungen nicht verfügbar: " + demo.ui.fx.InstrumentText.failure(task.getException()));
        });
        Thread.ofVirtual().name("insider-reports").start(task);
    }

    private void cancel() {
        if (active != null) {
            active.cancel(true);
            active = null;
        }
    }

    private void render() {
        table.getItems().clear();
        summary.setText("");
        summary.setStyle("");
        if (trades == null) {
            placeholder("Für Insidermeldungen ist keine Quelle eingerichtet.");
            status.setText("");
            return;
        }
        if (instrument == null) {
            placeholder("Kein Instrument ausgewählt");
            status.setText("");
            return;
        }
        if (result == null) {
            placeholder("Meldungen werden geladen …");
            return;
        }
        SymbolMatch symbol = result.symbol();
        symbolButton.setText(symbol.known() ? "Symbol " + symbol.symbol() + (symbol.certain() ? "" : " ?") : "US-Symbol zuordnen …");
        if (!symbol.known()) {
            placeholder("Für " + instrument.name() + " ist kein US-Tickersymbol zugeordnet"
                    + (symbol.note().isBlank() ? "." : " (" + symbol.note() + ").")
                    + "\nInsidermeldungen gibt es für an US-Börsen notierte Unternehmen. Über „US-Symbol zuordnen …“ lässt es sich eintragen.");
            status.setText("");
            return;
        }
        LocalDate today = LocalDate.now();
        LocalDate from = period.getValue().days == 0 ? null : today.minusDays(period.getValue().days);
        List<InsiderRecord> rows = new ArrayList<>();
        for (InsiderRecord record : result.ledger().records()) {
            LocalDate day = record.current().transactionDate();
            if (from == null || day == null || !day.isBefore(from)) rows.add(record);
        }
        table.getItems().setAll(rows);
        placeholder(result.state().status() == NewsSourceState.Status.FAILED ? "Keine Meldungen geladen"
                : "Keine gemeldeten Geschäfte im gewählten Zeitraum");
        InsiderSummary counts = result.ledger().summary(from, null, null);
        summary.setText(summaryText(counts));
        // Several different buyers are pointed out, as a fact; it is not a rating.
        summary.setStyle(counts.severalBuyers() ? "-fx-font-weight: bold;" : "");
        status.setText(statusText(symbol));
        status.setTooltip(new Tooltip(trades.accessNote() + "\nMeldungen zählen erst ab ihrer Veröffentlichung."
                + "\nGeplante Verkäufe sind Ankündigungen, Optionsausübungen keine eigenständigen Käufe."));
    }

    static String summaryText(InsiderSummary counts) {
        List<String> parts = new ArrayList<>();
        if (counts.severalBuyers()) parts.add(counts.buyers().size() + " verschiedene Käufer: " + String.join(", ", counts.buyers()));
        else if (counts.buyers().size() == 1) parts.add("1 Käufer: " + counts.buyers().get(0));
        else parts.add("Keine gemeldeten Käufe");
        parts.add(counts.purchases() + " Kaufzeilen");
        parts.add(counts.sales() + " ausgeführte Verkäufe" + (counts.sellers().isEmpty() ? "" : " von " + counts.sellers().size() + " Personen"));
        if (counts.plannedSales() > 0) parts.add(counts.plannedSales() + " geplante Verkäufe (nicht ausgeführt)");
        if (counts.optionExercises() > 0) parts.add(counts.optionExercises() + " Optionsausübungen");
        if (counts.grants() > 0) parts.add(counts.grants() + " Zuteilungen");
        if (counts.other() > 0) parts.add(counts.other() + " sonstige Vorgänge");
        if (counts.unknown() > 0) parts.add(counts.unknown() + " mit unbekanntem Code");
        return String.join(" · ", parts);
    }

    private String statusText(SymbolMatch symbol) {
        NewsSourceState state = result.state();
        String text = result.source() + " · " + symbol.symbol()
                + (symbol.certain() ? "" : " (Symbol unbestätigt: " + symbol.note() + ")");
        return switch (state.status()) {
            case OK -> text + " · Stand " + TIME.format(state.asOf());
            case STALE -> text + " · letzter gültiger Stand " + TIME.format(state.asOf()) + " · " + state.message();
            case FAILED -> text + " · " + state.message();
            case OFF -> text + (state.message().isBlank() ? "" : " · " + state.message());
        };
    }

    private void placeholder(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new Insets(12));
        table.setPlaceholder(label);
    }

    private void configureTable() {
        table.setId("insider-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().setAll(List.of(
                column("Veröffentlicht", 96, record -> TIME.format(record.current().publishedAt())),
                column("Datum", 64, record -> record.current().transactionDate() == null ? "" : DAY.format(record.current().transactionDate())),
                column("Person", 150, record -> record.current().person()),
                column("Funktion", 110, record -> record.current().role()),
                column("Art", 120, InsiderView::kind),
                number("Stück", record -> record.current().shares(), 0),
                number("Preis", record -> record.current().price(), 2),
                number("Wert", record -> record.current().value(), 0),
                number("Bestand danach", record -> record.current().sharesAfter(), 0),
                column("Hinweis", 110, InsiderView::note)));
        table.setRowFactory(view -> {
            TableRow<InsiderRecord> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && row.getItem() != null) MarketIntelUi.browse(row.getItem().current().sourceUrl());
            });
            return row;
        });
        table.setTooltip(new Tooltip("Doppelklick öffnet die Originalmeldung"));
    }

    /** Kind with the delivered code; an unknown code is shown as delivered and stays open. */
    static String kind(InsiderRecord record) {
        InsiderTransaction line = record.current();
        String code = line.code().isBlank() ? "" : " (" + line.code() + ")";
        return line.type().label() + (line.derivative() ? ", Derivat" : "") + code;
    }

    static String note(InsiderRecord record) {
        List<String> notes = new ArrayList<>();
        if (record.version() > 1) notes.add("Korrektur, Version " + record.version());
        else if (record.current().correction()) notes.add(record.originalMissing() ? "Korrektur, Original fehlt" : "Korrektur");
        if (record.current().sourceUrl().isBlank()) notes.add("ohne Link");
        return String.join(", ", notes);
    }

    private static TableColumn<InsiderRecord, String> column(String name, double width, Function<InsiderRecord, String> value) {
        TableColumn<InsiderRecord, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    private static TableColumn<InsiderRecord, String> number(String name, Function<InsiderRecord, BigDecimal> value, int digits) {
        DecimalFormat format = new DecimalFormat(digits == 0 ? "#,##0.##" : "#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        TableColumn<InsiderRecord, String> column = column(name, 84, record -> {
            BigDecimal number = value.apply(record);
            return number == null ? "" : format.format(number);
        });
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
        return column;
    }

    private void assignSymbol() {
        if (instrument == null || trades == null) return;
        SymbolMatch current = result == null ? null : result.symbol();
        if (MarketIntelUi.askSymbol(demo.ui.fx.export.ExportActions.window(this), instrument, current)) load(true);
    }

    /** Take over an insider table copied from a Finviz page. */
    public void paste() {
        javafx.scene.input.Clipboard clipboard = javafx.scene.input.Clipboard.getSystemClipboard();
        paste(clipboard.hasHtml() ? clipboard.getHtml() : null, clipboard.hasString() ? clipboard.getString() : null);
    }

    /** As {@link #paste()} with the given clipboard content. */
    public void paste(String html, String text) {
        if (trades == null || result == null || !result.symbol().known()) {
            status.setText("Zum Einfügen muss dem Instrument ein US-Symbol zugeordnet sein.");
            return;
        }
        try {
            List<InsiderTransaction> lines = com.aresstack.aitrader.adapter.finviz.insider.FinvizInsiderTable.read(html, text,
                    result.symbol().symbol(), Instant.now());
            List<InsiderTransaction> own = lines.stream().filter(line -> line.symbol().equalsIgnoreCase(result.symbol().symbol())).toList();
            if (own.isEmpty()) throw new IllegalArgumentException("Die Tabelle enthält keine Zeilen zu " + result.symbol().symbol() + ".");
            result = trades.importLines(result.symbol(), com.aresstack.aitrader.adapter.finviz.insider.FinvizInsiderTable.PROVIDER, own);
            render();
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage());
        }
    }

    public List<MenuItem> options() {
        MenuItem paste = new MenuItem("Finviz-Insider-Tabelle aus der Zwischenablage einfügen");
        paste.setOnAction(event -> paste());
        MenuItem page = new MenuItem("Finviz-Seite im Browser öffnen");
        page.setOnAction(event -> MarketIntelUi.browse(result != null && result.symbol().known()
                ? com.aresstack.aitrader.adapter.finviz.news.FinvizNews.COMPANY_PAGE + result.symbol().symbol()
                : "https://finviz.com/insidertrading"));
        MenuItem assign = new MenuItem("US-Symbol zuordnen …");
        assign.setOnAction(event -> assignSymbol());
        MenuItem contact = new MenuItem("SEC-Kontaktangabe …");
        contact.setOnAction(event -> Accesses.running().ifPresent(accesses ->
                accesses.open(demo.ui.fx.export.ExportActions.window(this), SourceCatalog.SEC.id())));
        return List.of(paste, page, assign, contact);
    }

    @Override public void close() {
        closed = true;
        cancel();
    }
}
