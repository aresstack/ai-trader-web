package demo.ui.fx.trading;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.export.CsvExportDialog;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.WindowEdges;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The books behind the evaluation, in a window of their own: every booking from the broker's export files, replays of
 * strategies with every setting, and the virtual parallel portfolio. Real and simulated results have separate tabs and
 * separate key figures and are never added up. Files are read on this machine only; nothing is uploaded.
 */
final class RecordsView extends BorderPane implements AutoCloseable {
    private static final String WORKING = "Der Rücktest läuft …";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final Async async;
    private final Async importing;
    private final Async runAsync;
    private final Async startAsync;
    private final Label status = new Label();

    // Real history
    private final TextField filter = TradingUi.field("history-filter", "Filtern nach Name, WKN oder Konto", 220);
    private final CheckBox openOnly = new CheckBox("nur offene");
    private final TableView<PositionGroup> groups = new TableView<>();
    private final TableView<PositionGroup.Leg> legs = new TableView<>();
    private final TextArea groupNotes = new TextArea();
    private final Label realReport = new Label();
    private final VBox previewBox = new VBox(6);
    private List<PositionGroup> allGroups = List.of();
    private ImportPreview preview;

    // Runs
    private final ComboBox<RunSpec.Kind> kind = new ComboBox<>();
    private final ComboBox<RunSpec.ResearchQuestion> question = new ComboBox<>();
    private final TextField variant = TradingUi.field("run-variant", "z. B. original", 120);
    private final ComboBox<StrategyDefinition> entry = new ComboBox<>();
    private final Map<String, CheckBox> exits = new LinkedHashMap<>();
    private final ComboBox<RunSpec.SizeRule> sizeRule = new ComboBox<>();
    private final TextField trainFrom = TradingUi.field("run-train-from", "TT.MM.JJJJ", 100);
    private final TextField trainTo = TradingUi.field("run-train-to", "TT.MM.JJJJ", 100);
    private final TextField testFrom = TradingUi.field("run-test-from", "TT.MM.JJJJ", 100);
    private final TextField testTo = TradingUi.field("run-test-to", "TT.MM.JJJJ", 100);
    private final TextField capital = TradingUi.field("run-capital", "€", 90);
    private final TextField slippage = TradingUi.field("run-slippage", "%", 60);
    private final Label runInstrument = new Label();
    private final Button start = new Button("Rücktest starten");
    private final TableView<SimulationRun> runs = new TableView<>();
    private final TableView<PerformanceReport> reports = new TableView<>();
    private final TableView<SimulatedTrade> trades = new TableView<>();
    private final VBox runFindings = TradingUi.findings("run-findings");
    private final TableView<ShadowPosition> shadow = new TableView<>();
    /** The runs counted from the oldest on, which is what the user calls them by. */
    private final Map<String, Integer> numbers = new HashMap<>();
    private final PauseTransition again = new PauseTransition(Duration.millis(600));
    private Instrument instrument;
    private Listing listing;
    private boolean closed;
    private final Subscription imports;

    /** Opens it over the program without blocking it. */
    static Dialog<Void> open(Node owner, DesktopContext context, FxWorkspace workspace) {
        RecordsView view = new RecordsView(context, workspace);
        Dialog<Void> dialog = Dialogs.decorate(new Dialog<>());
        Window window = owner.getScene() == null ? null : owner.getScene().getWindow();
        if (window != null) dialog.initOwner(window);
        dialog.initModality(Modality.NONE);
        dialog.setTitle("Buchungen und genaue Rücktests");
        dialog.setResizable(true);
        DialogPane pane = dialog.getDialogPane();
        pane.getButtonTypes().add(new ButtonType("Schließen", ButtonBar.ButtonData.CANCEL_CLOSE));
        pane.setContent(view);
        Rectangle2D screen = Dialogs.screen(window);
        pane.setPrefSize(Math.min(1180, screen.getWidth() - 24), Math.min(820, screen.getHeight() - 24));
        Stage stage = (Stage) pane.getScene().getWindow();
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            Dialogs.keepOn(screen, stage);
            WindowEdges.install(stage, pane, () -> { });
        });
        dialog.setOnHidden(event -> view.close());
        dialog.show();
        return dialog;
    }

    RecordsView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        // A file may as well be read in the trading journal.
        imports = context.trading().history().onChange(() -> Platform.runLater(this::reloadHistory));
        this.desk = context.trading();
        this.async = new Async(context.worker());
        this.importing = new Async(context.worker());
        this.runAsync = new Async(context.worker());
        this.startAsync = new Async(context.worker());
        getStyleClass().add("records-view");
        setId("records-view");

        Tab real = new Tab("Echte Geschäfte", buildHistory());
        real.setId("records-tab-real");
        Tab simulated = new Tab("Rücktest und Simulation", buildRuns());
        simulated.setId("records-tab-runs");
        Tab parallel = new Tab("Vergleichsdepot", buildShadow());
        parallel.setId("records-tab-shadow");
        TabPane tabs = new TabPane(real, simulated, parallel);
        tabs.setId("records-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (after == simulated) reloadRuns();
            if (after == parallel) reloadShadow();
        });
        setCenter(tabs);
        status.getStyleClass().add("panel-status");
        status.setId("records-status");
        status.setMaxWidth(Double.MAX_VALUE);
        status.setWrapText(true);
        setBottom(status);

        Selection focus = workspace == null ? null : workspace.focusSelection().orElse(null);
        showInstrument(focus == null ? null : focus.instrument(), focus == null ? null : focus.listing());
        again.setOnFinished(event -> reloadRuns());
        reloadHistory();
        reloadRuns();
        reloadShadow();
    }

    /** The instrument whose candles drive new runs. */
    public void showInstrument(Instrument selected, Listing venue) {
        instrument = selected;
        listing = venue;
        runInstrument.setText(selected == null ? "kein Wertpapier gewählt" : selected.name() + (venue == null ? "" : " · " + venue.venue()));
        start.setDisable(selected == null);
    }

    // ── Real history ────────────────────────────────────────────

    private BorderPane buildHistory() {
        Button read = new Button("Exportdatei einlesen …");
        read.setId("history-import");
        read.setOnAction(action -> chooseFile());
        filter.textProperty().addListener((observable, before, after) -> applyFilter());
        openOnly.setId("history-open-only");
        openOnly.selectedProperty().addListener((observable, before, after) -> applyFilter());
        realReport.setId("history-report");
        realReport.setWrapText(true);

        groups.setId("history-groups");
        groups.setAccessibleText("Geschäfte");
        TradingUi.column(groups, "Name", 200, row -> row.instrument().label());
        TradingUi.column(groups, "WKN", 80, row -> row.instrument().wkn());
        TradingUi.column(groups, "Konto", 110, PositionGroup::account);
        TradingUi.column(groups, "Von", 90, row -> firstDate(row).map(TradingText::date).orElse(TradingText.MISSING));
        TradingUi.column(groups, "Bis", 90, row -> row.closed() ? lastDate(row).map(TradingText::date).orElse(TradingText.MISSING) : "offen");
        TradingUi.number(groups, "Käufe", 60, row -> String.valueOf(count(row, OrderDraft.Side.BUY)));
        TradingUi.number(groups, "Verkäufe", 70, row -> String.valueOf(count(row, OrderDraft.Side.SELL)));
        TradingUi.number(groups, "Offene Stück", 90, row -> TradingText.quantity(row.openQuantity()));
        TradingUi.number(groups, "Ergebnis aus Umsätzen", 130, row -> TradingText.signed(row.realised()));
        TradingUi.number(groups, "Steuerliches Ergebnis laut Datei", 170, row -> row.reportedTaxResult().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.column(groups, "Plan", 120, row -> row.planId().flatMap(id -> desk.plans().plan(id))
                .map(plan -> plan.underlyingInstrument().label()).orElse(row.planId().map(PlanId::value).orElse("")));
        TradingUi.column(groups, "Hinweise", 260, row -> TradingText.findings(row.findings()).replace('\n', ' '));
        TableColumns.of(groups, "records-groups").scrolls().install();
        groups.setPlaceholder(TradingUi.placeholder("Noch keine Geschäfte eingelesen. Die Umsatzübersicht oder die steuerliche Detailansicht"
                + " bei comdirect als CSV speichern und hier einlesen. Die Datei bleibt auf diesem Rechner."));
        groups.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> showGroup(after));
        ContextMenu menu = new ContextMenu(new MenuItem("Dem Handelsplan in Arbeit zuordnen"));
        menu.getItems().get(0).setOnAction(action -> assignToPlan());
        menu.getItems().addAll(ExportActions.table(groups, () -> "Handelshistorie"));
        groups.setContextMenu(menu);

        legs.setId("history-legs");
        legs.setAccessibleText("Buchungen des gewählten Geschäfts");
        TradingUi.column(legs, "Rolle", 150, row -> role(row.role()));
        TradingUi.column(legs, "Art", 70, row -> row.trade().side() == OrderDraft.Side.BUY ? "Kauf" : "Verkauf");
        TradingUi.column(legs, "Geschäftstag", 90, row -> TradingText.date(row.trade().tradeDate()));
        TradingUi.column(legs, "Buchungstag", 90, row -> TradingText.date(row.trade().bookingDate()));
        TradingUi.column(legs, "Steuertag", 90, row -> TradingText.date(row.trade().taxDate()));
        TradingUi.column(legs, "Uhrzeit", 70, row -> row.trade().executionTime().map(time -> time.toLocalTime().toString()).orElse("nicht in der Datei"));
        TradingUi.number(legs, "Stück", 70, row -> TradingText.quantity(row.trade().quantity()));
        TradingUi.number(legs, "Kurs laut Datei", 100, row -> TradingText.price(row.trade().price()));
        TradingUi.number(legs, "Umsatz", 100, row -> TradingText.money(row.trade().turnover()));
        TradingUi.number(legs, "Kosten", 80, row -> row.trade().costs().map(TradingText::money).orElse("nicht ausgewiesen"));
        TradingUi.number(legs, "Steuern", 80, row -> row.trade().taxes().map(TradingText::money).orElse("nicht ausgewiesen"));
        TradingUi.column(legs, "Quelle", 280, row -> row.trade().source().kind().label() + " · " + row.trade().source().fileName()
                + " · Zeile " + row.trade().sourceLine());
        TableColumns.of(legs, "records-legs").scrolls().install();
        legs.setPlaceholder(new Label("Oben ein Geschäft wählen, dann stehen hier seine Buchungen."));
        legs.setPrefHeight(150);
        groupNotes.setId("history-notes");
        groupNotes.setEditable(false);
        groupNotes.setWrapText(true);
        groupNotes.setPrefRowCount(4);

        previewBox.setId("history-preview");
        previewBox.setManaged(false);
        previewBox.setVisible(false);
        HBox head = line(read, filter, openOnly);
        VBox top = new VBox(6, head, previewBox, realReport);
        top.setPadding(new Insets(8));
        VBox lower = new VBox(6, legs, groupNotes);
        lower.setPadding(new Insets(8));
        SplitPane split = new SplitPane(groups, lower);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.55);
        BorderPane pane = new BorderPane(split);
        pane.setTop(top);
        return pane;
    }

    private static Optional<LocalDate> firstDate(PositionGroup group) {
        return group.legs().stream().map(leg -> leg.trade().tradeDate()).filter(java.util.Objects::nonNull).min(LocalDate::compareTo);
    }

    private static Optional<LocalDate> lastDate(PositionGroup group) {
        return group.legs().stream().map(leg -> leg.trade().tradeDate()).filter(java.util.Objects::nonNull).max(LocalDate::compareTo);
    }

    private static long count(PositionGroup group, OrderDraft.Side side) {
        return group.legs().stream().filter(leg -> leg.trade().side() == side).count();
    }

    private static String role(PositionGroup.Role role) {
        return switch (role) {
            case OPENING -> "Eröffnung";
            case PARTIAL_FILL_OF_SAME_ORDER -> "Teilausführung derselben Order";
            case BUY_BELOW_COST -> "Nachkauf unter Einstand";
            case BUY_ABOVE_COST -> "Aufstockung über Einstand";
            case REENTRY_AFTER_CLOSE -> "Wiedereinstieg";
            case PARTIAL_SALE -> "Teilverkauf";
            case CLOSING -> "Schließung";
            case UNKNOWN -> "Absicht unbekannt";
        };
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Exportdatei von comdirect einlesen");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien", "*.csv", "*.CSV", "*.txt"));
        File file = chooser.showOpenDialog(ExportActions.window(this));
        if (file == null) return;
        try {
            previewFile(file.getName(), Files.readAllBytes(file.toPath()));
        } catch (IOException failure) {
            status.setText("Die Datei konnte nicht gelesen werden: " + failure.getMessage());
        }
    }

    /** Show what a file would import; nothing is stored before the user confirms. */
    public void previewFile(String fileName, byte[] content) {
        status.setText("Datei wird geprüft …");
        async.run(() -> desk.history().preview(fileName, content), this::showPreview,
                failure -> status.setText(failure.getMessage() == null ? "Die Datei wurde nicht erkannt." : failure.getMessage()));
    }

    private void showPreview(ImportPreview shown) {
        preview = shown;
        previewBox.getChildren().clear();
        int found = shown.rows().size(), known = shown.alreadyImported();
        Label head = new Label(shown.source().kind().label() + " aus " + shown.source().fileName() + ": " + (found == 1 ? "eine Buchung" : found + " Buchungen") + " gefunden, "
                + (known == 0 ? found == 1 ? "sie ist neu." : "alle neu." : known == found ? "nichts Neues dabei." : known + " davon sind schon da."));
        head.setWrapText(true);
        head.setId("history-preview-head");
        head.setTooltip(PlanPriceField.tip("Gelesene Spalten: " + String.join(", ", shown.columns()) + "\nZeichensatz " + shown.source().charset() + ", "
                + (shown.skippedLines() == 1 ? "eine Zeile" : shown.skippedLines() + " Zeilen") + " ohne Buchung"));
        VBox problems = TradingUi.findings("history-preview-problems");
        TradingUi.show(problems, shown.problems());
        TableView<ImportedTrade> rows = new TableView<>();
        rows.setId("history-preview-rows");
        TradingUi.number(rows, "Zeile", 50, row -> String.valueOf(row.sourceLine()));
        TradingUi.column(rows, "Art", 70, row -> row.side() == OrderDraft.Side.BUY ? "Kauf" : "Verkauf");
        TradingUi.column(rows, "Geschäftstag", 90, row -> TradingText.date(row.tradeDate()));
        TradingUi.column(rows, "Name", 220, row -> row.instrument().label());
        TradingUi.column(rows, "WKN", 80, row -> row.instrument().wkn());
        TradingUi.number(rows, "Stück", 70, row -> TradingText.quantity(row.quantity()));
        TradingUi.number(rows, "Kurs", 80, row -> TradingText.price(row.price()));
        TradingUi.number(rows, "Umsatz", 100, row -> TradingText.money(row.turnover()));
        rows.getItems().setAll(shown.rows());
        rows.setPrefHeight(160);
        Button commit = new Button("Diese Buchungen übernehmen");
        commit.setId("history-commit");
        commit.setDisable(!shown.committable());
        commit.setOnAction(action -> commit());
        Button discard = new Button("Verwerfen");
        discard.setId("history-discard");
        discard.setOnAction(action -> hidePreview());
        previewBox.getChildren().addAll(TradingUi.caption("Vorschau, noch nichts gespeichert"), head, problems, rows, line(commit, discard));
        previewBox.setManaged(true);
        previewBox.setVisible(true);
        status.setText(shown.committable() ? "Vorschau prüfen und übernehmen." : "Die Datei kann so nicht übernommen werden; die Gründe stehen in der Vorschau.");
    }

    private void hidePreview() {
        preview = null;
        previewBox.getChildren().clear();
        previewBox.setManaged(false);
        previewBox.setVisible(false);
    }

    private void commit() {
        ImportPreview committed = preview;
        if (committed == null) return;
        // On its own: the new bookings make every list read itself again, which must not outdate this answer.
        importing.run(() -> desk.history().commit(committed), added -> {
            hidePreview();
            status.setText(added == 0 ? "Nichts Neues: alle Buchungen dieser Datei waren schon vorhanden."
                    : (added == 1 ? "Eine Buchung" : added + " Buchungen") + " übernommen. Ein erneutes Einlesen derselben Datei verdoppelt nichts.");
        }, failure -> status.setText(failure.getMessage() == null ? "Die Buchungen konnten nicht gespeichert werden." : failure.getMessage()));
    }

    private record History(List<PositionGroup> groups, Optional<PerformanceReport> report, String problem) {
    }

    /** Read groups and key figures of the real history again. */
    public void reloadHistory() {
        if (closed) return;
        async.run(() -> {
            List<PositionGroup> found = desk.history().groups();
            try {
                return new History(found, found.isEmpty() ? Optional.empty() : Optional.of(desk.history().report()), "");
            } catch (RuntimeException unavailable) {
                return new History(found, Optional.empty(), unavailable.getMessage() == null ? "" : unavailable.getMessage());
            }
        }, history -> {
            allGroups = history.groups();
            applyFilter();
            realReport.setText(history.report().map(report -> "Echte Geschäfte: " + reportLine(report)).orElse(history.problem()));
        }, failure -> status.setText(failure.getMessage() == null ? "Die Historie konnte nicht gelesen werden." : failure.getMessage()));
    }

    private void applyFilter() {
        String needle = filter.getText() == null ? "" : filter.getText().strip().toLowerCase(java.util.Locale.ROOT);
        groups.getItems().setAll(allGroups.stream()
                .filter(group -> !openOnly.isSelected() || !group.closed())
                .filter(group -> needle.isEmpty() || (group.instrument().label() + " " + group.instrument().wkn() + " " + group.instrument().isin()
                        + " " + group.account()).toLowerCase(java.util.Locale.ROOT).contains(needle))
                .toList());
    }

    private void showGroup(PositionGroup group) {
        if (group == null) {
            legs.getItems().clear();
            groupNotes.clear();
            return;
        }
        legs.getItems().setAll(group.legs());
        groupNotes.setText(notes(group));
    }

    /** Which purchases were sold, oldest first, what is left, and what is not certain about it. */
    static String notes(PositionGroup group) {
        List<String> lines = new ArrayList<>();
        Map<String, LocalDate> bought = new HashMap<>();
        for (PositionGroup.Leg leg : group.legs()) bought.put(leg.trade().id(), leg.trade().tradeDate());
        Map<LocalDate, BigDecimal[]> sold = new LinkedHashMap<>();
        for (FifoLots.Match match : group.matches()) {
            BigDecimal[] sum = sold.computeIfAbsent(bought.get(match.lotReference()), day -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            sum[0] = sum[0].add(match.quantity());
            sum[1] = sum[1].add(match.cost());
        }
        List<String> parts = new ArrayList<>();
        sold.forEach((day, sum) -> parts.add(TradingText.quantity(sum[0]) + " Stück" + (day == null ? "" : " vom Kauf am " + TradingText.date(day)) + ", bezahlt "
                + TradingText.number(sum[1], 2) + " €"));
        lines.add(parts.isEmpty() ? "Noch nichts verkauft." : "Verkauft, das Älteste zuerst: " + String.join("; ", parts) + ".");
        if (!group.openLots().isEmpty()) {
            lines.add("Noch da: " + group.openLots().stream().map(lot -> TradingText.quantity(lot.quantity()) + " Stück zu " + TradingText.price(lot.unitCost()) + " €")
                    .collect(Collectors.joining("; ")) + ".");
        }
        if (!group.variants().isEmpty()) {
            lines.add("Die Reihenfolge an einem Tag steht nicht in der Datei. " + group.variants().stream()
                    .map(variant -> variant.assumption() + ": " + TradingText.signed(variant.realised())).collect(Collectors.joining("; ")) + ".");
        }
        String notes = TradingText.findings(group.findings());
        if (!notes.isEmpty()) lines.add(notes);
        return String.join("\n", lines);
    }

    private void assignToPlan() {
        PositionGroup group = groups.getSelectionModel().getSelectedItem();
        PlanId active = TradingWorkbench.of(context).activePlanProperty().get();
        if (group == null) return;
        if (active == null) {
            status.setText("Kein Handelsplan in Arbeit. Erst im Fenster „Handelsplan“ einen Plan wählen.");
            return;
        }
        try {
            desk.history().assign(group.id(), active);
            reloadHistory();
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Die Zuordnung ist fehlgeschlagen." : failure.getMessage());
        }
    }

    /** Key figures in one line, each with what it is counted from. */
    static String reportLine(PerformanceReport report) {
        if (report.decided() + report.neutral() == 0) return "noch keines abgeschlossen";
        List<String> parts = new ArrayList<>();
        parts.add("Netto " + TradingText.signed(report.netProfit()));
        report.averageResult().ifPresent(value -> parts.add("im Schnitt " + TradingText.signed(value)));
        parts.add("Treffer " + report.hitRate().map(rate -> TradingText.wholePercent(rate.doubleValue() * 100) + " von " + report.decided() + " entschiedenen")
                .orElse("keine entschiedenen Positionen") + ", " + report.neutral() + " neutral");
        report.profitFactor().ifPresent(value -> parts.add("Profitfaktor " + TradingText.number(value, 2)));
        report.maxDrawdown().ifPresent(value -> parts.add("größter Rückgang " + TradingText.money(value)));
        report.capitalBound().ifPresent(value -> parts.add("gebundenes Kapital bis " + TradingText.money(value)));
        report.costShare().ifPresent(value -> parts.add("Kostenanteil " + TradingText.percent(value)));
        parts.add(report.independentPositions() + " unabhängige Positionen");
        if (report.skippedSignals() > 0) parts.add(report.skippedSignals() + " ausgelassene Signale");
        report.withoutLargest().ifPresent(value -> parts.add("ohne den größten Einzelfall " + TradingText.signed(value)));
        report.benchmark().ifPresent(value -> parts.add("Vergleichsmaß " + TradingText.signed(value)));
        return String.join(" · ", parts);
    }

    // ── Runs ────────────────────────────────────────────────────

    private BorderPane buildRuns() {
        kind.getItems().setAll(RunSpec.Kind.REPLAY, RunSpec.Kind.SCENARIO, RunSpec.Kind.LIVE_SHADOW);
        kind.setValue(RunSpec.Kind.REPLAY);
        kind.setId("run-kind");
        labels(kind, value -> switch (value) {
            case REPLAY -> "Rücktest an alten Kursen";
            case SCENARIO -> "Szenario";
            case LIVE_SHADOW -> "Live-Vergleich (Vergleichsdepot)";
        });
        question.getItems().setAll(RunSpec.ResearchQuestion.values());
        question.setId("run-question");
        question.setPromptText("ohne Frage");
        question.setAccessibleText("Forschungsfrage");
        labels(question, value -> switch (value) {
            case MARKET_THESIS -> "Marktthese: Ziel erreicht?";
            case TIMING -> "Timing: sofort oder bestätigt?";
            case POSITION_SIZE -> "Positionsgröße";
            case EXIT -> "Ausstieg";
            case PRODUCT_CHOICE -> "Produktauswahl";
        });
        List<StrategyDefinition> catalog = desk.strategies().catalog();
        entry.getItems().setAll(catalog.stream().filter(definition -> definition.kind() == StrategyDefinition.Kind.ENTRY).toList());
        entry.setId("run-entry");
        entry.setPromptText("echte Einstiege nachspielen");
        labels(entry, StrategyDefinition::name);
        FlowPane exitBox = new FlowPane(10, 4);
        for (StrategyDefinition definition : catalog) {
            if (definition.kind() != StrategyDefinition.Kind.EXIT) continue;
            CheckBox box = new CheckBox(definition.name());
            box.setId("run-exit-" + definition.id());
            exits.put(definition.id(), box);
            exitBox.getChildren().add(box);
        }
        sizeRule.getItems().setAll(RunSpec.SizeRule.values());
        sizeRule.setValue(RunSpec.SizeRule.AS_TRADED);
        sizeRule.setId("run-size-rule");
        labels(sizeRule, value -> switch (value) {
            case AS_TRADED -> "wie gehandelt";
            case FIRST_ORDER_ONLY -> "nur Erstorder";
            case FIRST_DAY_ONLY -> "nur Käufe des ersten Tages";
            case NO_ADDING_AT_LOSS -> "keine Aufstockung im Minus";
            case FIXED_BUDGET -> "festes Budget";
            case CONSTANT_STRESS_RISK -> "konstantes Stressrisiko";
        });
        capital.setText("10000");
        slippage.setText("0");
        variant.setText("original");
        variant.setAccessibleText("Variante");
        trainFrom.setAccessibleText("Lernzeitraum von");
        testFrom.setAccessibleText("Prüfzeitraum von");
        start.setId("run-start");
        start.setTooltip(PlanPriceField.tip("Zeiträume und Werte stehen vor dem Rücktest fest. Geänderte Werte ergeben einen neuen."));
        AdvisorMay.press(start).setOnAction(action -> startRun());
        runInstrument.setId("run-instrument");

        GridPane form = TradingUi.form();
        TradingUi.row(form, "Kerzen von", runInstrument);
        TradingUi.row(form, "Art", line(kind, question, variant));
        TradingUi.row(form, "Einstieg", entry);
        TradingUi.row(form, "Ausstiege", exitBox);
        TradingUi.row(form, "Positionsgröße", line(sizeRule, new Label("Anfangskapital"), capital, new Label("Slippage"), slippage, new Label("%")));
        TradingUi.row(form, "Lernzeitraum", line(trainFrom, new Label("bis"), trainTo));
        TradingUi.row(form, "Prüfzeitraum", line(testFrom, new Label("bis"), testTo));
        TradingUi.row(form, "", start);

        runs.setId("run-table");
        runs.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        TradingUi.number(runs, "Nr.", 44, row -> number(row.id().value()));
        TradingUi.column(runs, "Angelegt", 120, row -> TradingText.stamp(row.createdAt()));
        TradingUi.column(runs, "Art", 150, row -> kind.getConverter().toString(row.spec().kind()));
        TradingUi.column(runs, "Frage", 170, row -> row.spec().question() == null ? "" : question.getConverter().toString(row.spec().question()));
        TradingUi.column(runs, "Variante", 110, row -> row.spec().variant() == null ? "" : row.spec().variant());
        TradingUi.column(runs, "Einstieg", 150, row -> row.spec().entry() == null ? "echte Einstiege" : strategyName(row.spec().entry()));
        TradingUi.column(runs, "Ausstiege", 200, row -> row.spec().exits() == null ? "" : row.spec().exits().stream()
                .map(this::strategyName).collect(Collectors.joining(", ")));
        TradingUi.column(runs, "Stand", 90, row -> switch (row.state()) {
            case RUNNING -> "läuft";
            case FINISHED -> "fertig";
            case CANCELLED -> "abgebrochen";
            case FAILED -> "fehlgeschlagen";
        });
        TradingUi.column(runs, "Daten bis", 120, row -> TradingText.stamp(row.dataAsOf()));
        TableColumns.of(runs, "records-runs").scrolls().install();
        runs.setPlaceholder(TradingUi.placeholder("Noch kein Rücktest. Oben Strategie und Zeitraum wählen und starten."));
        runs.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<SimulationRun>) change -> showRuns());
        MenuItem export = new MenuItem("Als CSV exportieren …");
        export.setId("run-export");
        export.setOnAction(action -> exportRun());
        MenuItem cancel = new MenuItem("Abbrechen");
        cancel.setOnAction(action -> Optional.ofNullable(runs.getSelectionModel().getSelectedItem()).ifPresent(run -> {
            desk.evaluation().cancel(run.id());
            reloadRuns();
        }));
        runs.setContextMenu(new ContextMenu(export, cancel));

        reports.setId("run-reports");
        TradingUi.number(reports, "Nr.", 44, row -> row.run().map(id -> number(id.value())).orElse("echt"));
        TradingUi.number(reports, "Netto", 100, row -> TradingText.signed(row.netProfit()));
        TradingUi.number(reports, "Im Schnitt", 90, row -> row.averageResult().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.column(reports, "Treffer", 150, row -> row.hitRate().map(rate -> TradingText.wholePercent(rate.doubleValue() * 100) + " von " + row.decided()).orElse("keine entschiedenen")
                + ", " + row.neutral() + " neutral");
        TradingUi.number(reports, "Ø Gewinn", 90, row -> row.averageWin().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Ø Verlust", 90, row -> row.averageLoss().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Profitfaktor", 80, row -> row.profitFactor().map(value -> TradingText.number(value, 2)).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Größter Rückgang", 110, row -> row.maxDrawdown().map(TradingText::money).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Gebundenes Kapital", 120, row -> row.capitalBound().map(TradingText::money).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Kostenanteil", 90, row -> row.costShare().map(TradingText::percent).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Unabhängige", 90, row -> String.valueOf(row.independentPositions()));
        TradingUi.number(reports, "Ausgelassen", 90, row -> String.valueOf(row.skippedSignals()));
        TradingUi.number(reports, "Ohne größten Fall", 120, row -> row.withoutLargest().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.number(reports, "Vergleichsmaß", 100, row -> row.benchmark().map(TradingText::signed).orElse(TradingText.MISSING));
        TableColumns.of(reports, "records-reports").scrolls().install();
        reports.setPlaceholder(new Label("Einen oder mehrere Rücktests wählen: ihre Zahlen stehen hier nebeneinander."));
        reports.setPrefHeight(110);
        reports.setMinHeight(76);

        trades.setId("run-trades");
        TradingUi.column(trades, "Ausgang", 110, row -> switch (row.outcome()) {
            case WIN -> "Gewinn";
            case LOSS -> "Verlust";
            case NEUTRAL -> "neutral";
            case OPEN -> "offen";
            case NO_ENTRY -> "kein Einstieg";
            case INDETERMINATE -> "unbestimmt";
        });
        TradingUi.column(trades, "Einstieg", 220, row -> fills(row.entries()));
        TradingUi.column(trades, "Ausstieg", 220, row -> fills(row.exits()));
        TradingUi.number(trades, "Ergebnis", 100, row -> row.result().map(TradingText::signed).orElse("offen oder unbestimmt"));
        TradingUi.number(trades, "Vorsichtig", 100, row -> row.conservative().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.number(trades, "Günstig", 100, row -> row.favourable().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.number(trades, "Größter Gegenlauf", 110, row -> row.maxAdversePercent().map(TradingText::percent).orElse("keine Folgekurse"));
        TradingUi.number(trades, "Größter Mitlauf", 110, row -> row.maxFavourablePercent().map(TradingText::percent).orElse("keine Folgekurse"));
        TradingUi.number(trades, "Entgangen", 90, row -> row.missedMovePercent().map(TradingText::percent).orElse(TradingText.MISSING));
        TradingUi.column(trades, "Hinweise", 280, row -> TradingText.findings(row.findings()).replace('\n', ' '));
        TableColumns.of(trades, "records-trades").scrolls().install();
        trades.setPlaceholder(new Label("Einen Rücktest wählen: seine Käufe und ausgelassenen Signale stehen hier."));
        trades.setContextMenu(new ContextMenu(ExportActions.table(trades, () -> "Simulierte Positionen").toArray(new MenuItem[0])));

        VBox top = new VBox(6, TradingUi.section("Neuer Rücktest", form));
        top.setPadding(new Insets(8));
        VBox lower = new VBox(6, TradingUi.caption("Kennzahlen (nur simuliert)"), reports, runFindings, TradingUi.caption("Positionen und Signale"), trades);
        lower.setPadding(new Insets(8));
        SplitPane split = new SplitPane(runs, lower);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.3);
        BorderPane pane = new BorderPane(split);
        pane.setTop(top);
        return pane;
    }

    private static HBox line(Node... parts) {
        HBox line = new HBox(6, parts);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** A combo box that shows German labels and can be asked for one. */
    private static <T> void labels(ComboBox<T> box, Function<T, String> label) {
        box.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(T value) { return value == null ? "" : label.apply(value); }
            @Override public T fromString(String text) { return null; }
        });
        box.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : label.apply(item));
            }
        });
    }

    private String strategyName(StrategySpec spec) {
        return desk.strategies().definition(spec.strategyId()).map(StrategyDefinition::name).orElse(spec.strategyId());
    }

    private static String fills(List<VirtualFill> fills) {
        if (fills == null || fills.isEmpty()) return "keine";
        return fills.stream().map(fill -> switch (fill.certainty()) {
            case FILLED -> TradingText.quantity(fill.quantity()) + " zu " + TradingText.price(fill.price()) + " am " + TradingText.stamp(fill.time());
            case NOT_FILLED -> "nicht ausgeführt";
            case INDETERMINATE -> "unbestimmt (Daten belegen keine Ausführung)";
        }).collect(Collectors.joining("; "));
    }

    private Instant day(TextField field, boolean end) {
        return TradingText.parseDate(field.getText()).map(date -> (end ? date.plusDays(1) : date).atStartOfDay(ZoneId.systemDefault()).toInstant())
                .orElse(null);
    }

    /** The run the form describes; empty with the reason in the status line when something is missing. */
    Optional<RunSpec> runSpec(String listingId) {
        StrategySpec entrySpec = entry.getValue() == null ? null : desk.strategies().defaults(entry.getValue().id()).orElse(null);
        List<StrategySpec> exitSpecs = new ArrayList<>();
        exits.forEach((id, box) -> {
            if (box.isSelected()) desk.strategies().defaults(id).ifPresent(exitSpecs::add);
        });
        Instant from = day(testFrom, false);
        Instant to = day(testTo, true);
        if (kind.getValue() == RunSpec.Kind.REPLAY && (from == null || to == null)) {
            status.setText("Für einen Rücktest bitte den Prüfzeitraum angeben (von und bis).");
            return Optional.empty();
        }
        BigDecimal money = TradingText.parse(capital.getText()).orElse(null);
        if (money == null || money.signum() <= 0) {
            status.setText("Bitte ein Anfangskapital angeben.");
            return Optional.empty();
        }
        try {
            return Optional.of(new RunSpec(kind.getValue(), question.getValue(), variant.getText().strip(), listingId, entrySpec, exitSpecs,
                    day(trainFrom, false), day(trainTo, true), from, to, new Money(money, "EUR"), "buy-and-hold",
                    TradingText.parse(slippage.getText()).orElse(BigDecimal.ZERO), desk.costs().tariff().version(),
                    desk.derivatives().modelVersion(), sizeRule.getValue()));
        } catch (IllegalArgumentException invalid) {
            status.setText("Der Prüfzeitraum darf nicht vor dem Ende des Lernzeitraums beginnen.");
            return Optional.empty();
        }
    }

    private void startRun() {
        if (instrument == null) return;
        Instrument target = instrument;
        Listing venue = listing;
        status.setText("Der Rücktest wird gestartet …");
        startAsync.run(() -> {
            Listing used = venue != null ? venue : desk.data().listings(InstrumentRef.of(target)).stream().findFirst().orElse(null);
            if (used == null) throw new IllegalStateException("Für " + target.name() + " ist kein Handelsplatz bekannt.");
            return used.id().value();
        }, listingId -> runSpec(listingId).ifPresent(spec -> startAsync.run(() -> desk.evaluation().start(spec), run -> {
            status.setText(run.state() == SimulationRun.State.RUNNING ? WORKING : "Der Rücktest ist fertig.");
            reloadRuns();
        }, failure -> status.setText(failure.getMessage() == null ? "Der Rücktest konnte nicht gestartet werden." : failure.getMessage()))),
                failure -> status.setText(failure.getMessage() == null ? "Der Rücktest konnte nicht gestartet werden." : failure.getMessage()));
    }

    /** Read the stored runs again. */
    public void reloadRuns() {
        if (closed) return;
        List<String> selected = runs.getSelectionModel().getSelectedItems().stream().map(run -> run.id().value()).toList();
        runAsync.run(() -> desk.evaluation().runs(), found -> {
            numbers.clear();
            found.stream().sorted(Comparator.comparing(SimulationRun::createdAt)).forEach(run -> numbers.put(run.id().value(), numbers.size() + 1));
            runs.getItems().setAll(found);
            for (SimulationRun run : found) if (selected.contains(run.id().value())) runs.getSelectionModel().select(run);
            if (runs.getSelectionModel().isEmpty() && !found.isEmpty()) runs.getSelectionModel().select(0);
            if (found.stream().anyMatch(run -> run.state() == SimulationRun.State.RUNNING && run.spec().kind() != RunSpec.Kind.LIVE_SHADOW)) again.playFromStart();
            else if (status.getText().equals(WORKING)) status.setText("Der Rücktest ist fertig.");
        }, failure -> status.setText(failure.getMessage() == null ? "Die Rücktests konnten nicht gelesen werden." : failure.getMessage()));
    }

    /** What the user calls a run by. */
    private String number(String run) {
        Integer number = numbers.get(run);
        return number == null ? "" : String.valueOf(number);
    }

    private void showRuns() {
        List<SimulationRun> selected = new ArrayList<>(runs.getSelectionModel().getSelectedItems());
        selected.removeIf(java.util.Objects::isNull);
        reports.getItems().clear();
        trades.getItems().clear();
        TradingUi.show(runFindings, List.of());
        if (selected.isEmpty()) return;
        try {
            List<PerformanceReport> found = selected.size() == 1 ? List.of(desk.evaluation().report(selected.get(0).id()))
                    : desk.evaluation().compare(selected.stream().map(SimulationRun::id).toList());
            reports.getItems().setAll(found);
            List<Finding> all = new ArrayList<>();
            found.forEach(report -> all.addAll(report.findings()));
            if (found.stream().anyMatch(report -> report.decided() >= PerformanceReport.INTERIM_REPORT_FROM)) {
                all.add(Finding.info("INTERIM", "Ab " + PerformanceReport.INTERIM_REPORT_FROM
                        + " entschiedenen Positionen lohnt ein Zwischenbericht. Er ist eine Durchsicht, kein Bestehen."));
            }
            TradingUi.show(runFindings, all);
            trades.getItems().setAll(desk.evaluation().trades(selected.get(0).id()));
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Die Kennzahlen konnten nicht gelesen werden." : failure.getMessage());
        }
    }

    private void exportRun() {
        SimulationRun run = runs.getSelectionModel().getSelectedItem();
        if (run == null) return;
        try {
            CsvTable table = desk.evaluation().export(run.id());
            CsvExportDialog.export(ExportActions.window(this), "Rücktest " + number(run.id().value()), () -> table);
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Der Rücktest konnte nicht exportiert werden." : failure.getMessage());
        }
    }

    // ── Shadow portfolio ────────────────────────────────────────

    private BorderPane buildShadow() {
        shadow.setId("shadow-table");
        TradingUi.column(shadow, "Plan", 160, row -> desk.plans().plan(row.planId()).map(plan -> plan.underlyingInstrument().label())
                .orElse(row.planId().value()));
        TradingUi.column(shadow, "Produkt", 180, row -> row.product().label());
        TradingUi.number(shadow, "Stück", 80, row -> TradingText.quantity(row.quantity()));
        TradingUi.number(shadow, "Einstand", 100, row -> TradingText.money(row.cost()));
        TradingUi.number(shadow, "Wert zum Geld", 110, row -> row.valueAtBid().map(TradingText::money).orElse("nicht bewertet"));
        TradingUi.number(shadow, "Realisiert", 100, row -> row.realised().map(TradingText::signed).orElse(TradingText.MISSING));
        TradingUi.column(shadow, "Virtuelle Ausführungen", 360, row -> fills(row.fills()));
        TableColumns.of(shadow, "records-shadow").scrolls().install();
        shadow.setPlaceholder(TradingUi.placeholder("Das Vergleichsdepot ist leer. Es füllt sich aus den Signalen der Pläne, sobald ein"
                + " Live-Vergleich läuft. Es steht neben dem echten Depot und wird nie mit ihm verrechnet."));
        shadow.setContextMenu(new ContextMenu(ExportActions.table(shadow, () -> "Vergleichsdepot").toArray(new MenuItem[0])));
        BorderPane pane = new BorderPane(shadow);
        Label note = TradingUi.muted("Virtuelle Positionen aus Signalen. Keine davon ist eine Order oder ein Bestand im Depot.");
        note.setPadding(new Insets(8));
        pane.setTop(note);
        return pane;
    }

    public void reloadShadow() {
        if (closed) return;
        try {
            shadow.getItems().setAll(desk.evaluation().shadowPortfolio());
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Das Vergleichsdepot konnte nicht gelesen werden." : failure.getMessage());
        }
    }

    @Override public void close() {
        closed = true;
        imports.close();
        again.stop();
        async.close();
        importing.close();
        runAsync.close();
        startAsync.close();
    }
}
