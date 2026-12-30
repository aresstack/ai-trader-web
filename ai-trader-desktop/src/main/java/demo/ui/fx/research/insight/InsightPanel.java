package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.AnalysisMethod;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.insight.ReportText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportRef;
import com.aresstack.aitrader.domain.insight.ReportSection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * "Investmentanalyse": the hypotheses, their stored reports and one report in full. The window only shows and
 * starts; hypotheses, methods, freshness and storage live in {@link Insights}, which the desk's tools use too.
 * Explanations are tooltips; the window itself shows values, and a notice only when something is wrong.
 */
public final class InsightPanel implements WorkspacePanel {
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final java.time.format.DateTimeFormatter SHORT = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy HH:mm");

    private final Insights insights;
    private final InsightUpkeep upkeep;
    private final Executor worker;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.INSIGHT.label());
    private final BorderPane root = new BorderPane();
    private final ComboBox<Hypothesis> hypotheses = new ComboBox<>();
    private final IconButton add = new IconButton(Icons.PLUS, "Neue Hypothese");
    private final IconButton edit = new IconButton(Icons.GEAR, "Hypothese ändern; die bisherige Fassung bleibt gespeichert");
    private final IconButton refresh = new IconButton(Icons.REFRESH,
            "Alle Berichte der Hypothese auf den neuesten Stand bringen; gerechnet wird nur, was veraltet ist");
    private final MenuButton run = new MenuButton();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final TableView<Report> table = new TableView<>();
    private final ComboBox<Integer> versions = new ComboBox<>();
    private final VBox reportBox = new VBox();
    private final Label notice = new Label();
    private final Map<ReportRef, Insights.Freshness> freshness = new HashMap<>();
    private final Runnable stopListening;
    private Instrument instrument;
    private Report shown;
    private int running;
    private boolean closed;
    private boolean filling;
    private boolean readingEarlier;
    private final MenuItem recompute = new MenuItem("Alles neu berechnen");
    private final MenuItem copy = new MenuItem("Bericht kopieren");
    private final MenuItem links = new MenuItem("Länderbezüge …");

    public InsightPanel(Insights insights, Executor worker) {
        this(insights, worker, null);
    }

    /** @param upkeep the unattended rounds, offered in the window's menu; null when there are none */
    public InsightPanel(Insights insights, Executor worker, InsightUpkeep upkeep) {
        this.upkeep = upkeep;
        this.insights = insights;
        this.worker = worker;
        root.getStyleClass().add("insight-panel");

        // What the user thinks of the market.
        Confidential.mark(hypotheses, reportBox);
        hypotheses.setId("insight-hypotheses");
        hypotheses.setPromptText("Hypothese");
        hypotheses.setConverter(new StringConverter<>() {
            @Override public String toString(Hypothesis hypothesis) {
                return hypothesis == null ? "Alle Berichte" : hypothesis.title() + " · " + hypothesis.state().label();
            }

            @Override public Hypothesis fromString(String text) {
                return null;
            }
        });
        hypotheses.setMaxWidth(360);
        hypotheses.valueProperty().addListener((property, before, value) -> {
            if (filling) return;
            enable();
            reload(null);
        });
        add.setId("insight-add");
        add.setOnAction(event -> editHypothesis(null));
        edit.setId("insight-edit");
        edit.setOnAction(event -> editHypothesis(hypotheses.getValue()));
        refresh.setId("insight-refresh");
        AdvisorMay.press(refresh).setOnAction(event -> refreshAll(false));
        run.setId("insight-run");
        run.setGraphic(Icons.of(Icons.INDICATORS, 14));
        run.setTooltip(new Tooltip("Ein einzelnes Analyseverfahren ausführen"));
        run.setOnShowing(event -> fillRunMenu());
        busy.setMaxSize(16, 16);
        busy.setVisible(false);
        versions.setId("insight-versions");
        versions.setTooltip(new Tooltip("Frühere Fassungen dieses Berichts"));
        versions.setConverter(new StringConverter<>() {
            @Override public String toString(Integer version) {
                return version == null ? "" : "v" + version;
            }

            @Override public Integer fromString(String text) {
                return null;
            }
        });
        versions.valueProperty().addListener((property, before, version) -> {
            if (filling || version == null || shown == null || version == shown.version()) return;
            String id = shown.id();
            background(() -> insights.report(id, version).orElse(null), report -> {
                if (report == null) return;
                show(report, false);
                readingEarlier = !versions.getItems().isEmpty() && version < versions.getItems().get(0);
            });
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(hypotheses, add, edit, refresh, run, busy, spacer, versions);
        bar.getStyleClass().add("insight-bar");
        root.setTop(bar);

        table.setId("insight-reports");
        table.setPlaceholder(new Label(""));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().add(column("Bericht", 240, Report::title));
        table.getColumns().add(column("Art", 84, report -> report.kind().label()));
        table.getColumns().add(column("V", 34, report -> String.valueOf(report.version())));
        table.getColumns().add(column("Erstellt", 96, report -> SHORT.format(report.createdAt().atZone(ZONE))));
        table.getColumns().add(column("Datenstand", 96, report -> report.dataAsOf() == null ? "-" : SHORT.format(report.dataAsOf().atZone(ZONE))));
        table.setRowFactory(view -> new TableRow<>() {
            @Override protected void updateItem(Report report, boolean empty) {
                super.updateItem(report, empty);
                Insights.Freshness state = empty || report == null ? null : freshness.get(report.ref());
                boolean stale = state != null && !state.current();
                getStyleClass().remove("insight-stale");
                if (stale) getStyleClass().add("insight-stale");
                setTooltip(empty || report == null ? null : new Tooltip(stale ? "Veraltet: " + state.reason() : report.summary()));
            }
        });
        table.getSelectionModel().selectedItemProperty().addListener((property, before, report) -> {
            if (!filling && report != null) show(report, true);
        });

        reportBox.getStyleClass().add("insight-report");
        ScrollPane scroll = new ScrollPane(reportBox);
        scroll.setFitToWidth(true);
        SplitPane split = new SplitPane(table, scroll);
        split.setDividerPositions(0.42);
        root.setCenter(split);

        notice.setId("insight-notice");
        notice.getStyleClass().add("insight-notice");
        notice.setWrapText(true);
        notice.managedProperty().bind(notice.visibleProperty());
        root.setBottom(notice);
        warn(insights.storageNote());

        recompute.setOnAction(event -> refreshAll(true));
        links.setOnAction(event -> CountryLinksDialog.show(root.getScene() == null ? null : root.getScene().getWindow(),
                insights, worker, securities()));
        copy.setDisable(true);
        copy.setOnAction(event -> {
            if (shown == null) return;
            ClipboardContent content = new ClipboardContent();
            content.putString(ReportText.render(shown, ZONE));
            Clipboard.getSystemClipboard().setContent(content);
        });
        stopListening = insights.listen(() -> Platform.runLater(() -> reload(null)));
        enable();
        reload(null);
    }

    private static TableColumn<Report, String> column(String name, double width, Function<Report, String> value) {
        TableColumn<Report, String> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    /** What cannot be done right now is greyed out, never offered and then refused. */
    private void enable() {
        boolean chosen = hypotheses.getValue() != null;
        edit.setDisable(!chosen);
        recompute.setDisable(!chosen || running > 0);
        links.setDisable(securities().isEmpty());
        refresh.setDisable(!chosen || running > 0);
        run.setDisable(running > 0);
        busy.setVisible(running > 0);
    }

    /** The securities of the chosen hypothesis and the instrument selected on the desk, when it has an ISIN. */
    private List<Hypothesis.Security> securities() {
        Hypothesis hypothesis = hypotheses.getValue();
        List<Hypothesis.Security> securities = new ArrayList<>(hypothesis == null ? List.of() : hypothesis.instruments());
        if (instrument != null && !instrument.isin().isBlank()
                && securities.stream().noneMatch(security -> security.isin().equals(instrument.isin()))) {
            securities.add(new Hypothesis.Security(instrument.isin(), instrument.id(), instrument.name()));
        }
        return securities;
    }

    private void fillRunMenu() {
        Hypothesis hypothesis = hypotheses.getValue();
        List<MenuItem> items = new ArrayList<>();
        for (AnalysisMethod method : insights.catalog().methods()) {
            if (method.scope() == AnalysisMethod.Scope.HYPOTHESIS) {
                MenuItem item = new MenuItem(method.label());
                item.setDisable(hypothesis == null);
                item.setOnAction(event -> runMethod(method, hypothesis, null));
                items.add(item);
                continue;
            }
            // One entry per security of the hypothesis, and one for the instrument selected on the desk.
            List<Hypothesis.Security> securities = securities();
            if (securities.isEmpty()) {
                MenuItem item = new MenuItem(method.label());
                item.setDisable(true);
                items.add(item);
            }
            for (Hypothesis.Security security : securities) {
                MenuItem item = new MenuItem(method.label() + " · " + security.name());
                item.setOnAction(event -> runMethod(method, hypothesis, security));
                items.add(item);
            }
        }
        run.getItems().setAll(items);
    }

    private void runMethod(AnalysisMethod method, Hypothesis hypothesis, Hypothesis.Security security) {
        work(() -> insights.run(method.id(), hypothesis, security, null, true).report(), report -> reload(report.ref()));
    }

    private void refreshAll(boolean force) {
        Hypothesis hypothesis = hypotheses.getValue();
        if (hypothesis == null) return;
        work(() -> {
            List<Insights.Outcome> outcomes = insights.refresh(hypothesis, force);
            return outcomes.get(outcomes.size() - 1).report();
        }, report -> reload(report.ref()));
    }

    private void editHypothesis(Hypothesis current) {
        HypothesisDialog.ask(root.getScene() == null ? null : root.getScene().getWindow(), current, instrument, insights.now())
                .ifPresent(draft -> work(() -> insights.save(draft), stored -> {
                    filling = true;
                    hypotheses.getItems().removeIf(item -> item != null && item.id().equals(stored.id()));
                    hypotheses.getItems().add(stored);
                    hypotheses.setValue(stored);
                    filling = false;
                    enable();
                    reload(null);
                }));
    }

    /** Loads hypotheses and the report list; selects the given report when it is in the list. */
    private void reload(ReportRef select) {
        if (closed) return;
        String chosenId = hypotheses.getValue() == null ? null : hypotheses.getValue().id();
        record Loaded(List<Hypothesis> hypotheses, List<Report> reports, Map<ReportRef, Insights.Freshness> freshness) {
        }
        background(() -> {
            List<Hypothesis> all = insights.hypotheses();
            Hypothesis chosen = all.stream().filter(item -> item.id().equals(chosenId)).findFirst().orElse(null);
            // Under a hypothesis the condensed report leads and its partial reports follow; otherwise the newest first.
            List<Report> reports = chosen == null ? insights.reports() : insights.reports(chosen).stream()
                    .sorted(java.util.Comparator.comparingInt((Report report) -> RANK.indexOf(report.kind()))).toList();
            Map<ReportRef, Insights.Freshness> states = new HashMap<>();
            for (Report report : reports) states.put(report.ref(), insights.freshness(report));
            return new Loaded(all, reports, states);
        }, loaded -> {
            filling = true;
            ReportRef keep = select != null ? select : shown == null ? null : shown.ref();
            List<Hypothesis> items = new ArrayList<>();
            items.add(null);
            items.addAll(loaded.hypotheses());
            hypotheses.getItems().setAll(items);
            hypotheses.setValue(loaded.hypotheses().stream().filter(item -> item.id().equals(chosenId)).findFirst().orElse(null));
            freshness.clear();
            freshness.putAll(loaded.freshness());
            table.getItems().setAll(loaded.reports());
            Report selected = keep == null ? null : loaded.reports().stream().filter(report -> report.id().equals(keep.reportId())).findFirst().orElse(null);
            if (selected != null) table.getSelectionModel().select(selected);
            filling = false;
            enable();
            // A newer version replaces the shown report, unless the user is reading an earlier one on purpose.
            if (selected != null && (select != null || !readingEarlier)) {
                show(selected, true);
            } else if (selected == null && shown != null && loaded.reports().stream().noneMatch(report -> report.id().equals(shown.id()))) {
                show(null, false);
            }
        });
    }

    private void show(Report report, boolean loadVersions) {
        shown = report;
        readingEarlier = false;
        copy.setDisable(report == null);
        reportBox.getChildren().clear();
        if (report == null) {
            filling = true;
            versions.getItems().clear();
            filling = false;
            title.set(PanelKind.INSIGHT.label());
            return;
        }
        title.set(PanelKind.INSIGHT.label() + " · " + report.title());
        Label name = new Label(report.title());
        name.getStyleClass().add("insight-title");
        name.setWrapText(true);
        // One line of what one needs at a glance; method, sources and the reports it rests on are in the tooltip.
        Label head = new Label(ReportText.moment(report.createdAt(), ZONE) + " · Datenstand "
                + (report.dataAsOf() == null ? "keiner" : ReportText.moment(report.dataAsOf(), ZONE)) + " · v" + report.version());
        head.setTooltip(new Tooltip(ReportText.head(report, ZONE).strip()));
        head.setId("insight-head");
        head.getStyleClass().add("insight-head");
        head.setWrapText(true);
        reportBox.getChildren().addAll(name, head);
        Insights.Freshness state = freshness.get(report.ref());
        if (state != null && !state.current()) {
            Label stale = new Label("Veraltet: " + state.reason());
            stale.getStyleClass().add("insight-notice");
            stale.setWrapText(true);
            reportBox.getChildren().add(stale);
        }
        if (!report.summary().isBlank()) {
            Label summary = new Label(report.summary());
            summary.setWrapText(true);
            reportBox.getChildren().add(summary);
        }
        for (ReportSection section : report.sections()) {
            Label heading = new Label(section.title());
            heading.getStyleClass().add("insight-section");
            reportBox.getChildren().add(heading);
            for (Finding finding : section.findings()) reportBox.getChildren().add(row(finding));
        }
        if (loadVersions) {
            String id = report.id();
            background(() -> insights.versions(id).stream().map(Report::version).toList(), numbers -> {
                if (shown == null || !shown.id().equals(id)) return;
                filling = true;
                versions.getItems().setAll(numbers);
                versions.setValue(shown.version());
                filling = false;
            });
        }
    }

    private static Node row(Finding finding) {
        Label tag = new Label(TAGS.get(finding.kind()));
        tag.getStyleClass().addAll("insight-tag", "insight-tag-" + finding.kind().name().toLowerCase(Locale.ROOT));
        tag.setTooltip(new Tooltip(finding.kind().label()));
        tag.setMinWidth(38);
        tag.setPrefWidth(38);
        Label text = new Label(finding.text());
        text.setWrapText(true);
        VBox body = new VBox(text);
        if (!finding.source().isBlank()) {
            Label source = new Label(finding.source());
            source.getStyleClass().add("insight-source");
            source.setWrapText(true);
            body.getChildren().add(source);
        }
        HBox.setHgrow(body, Priority.ALWAYS);
        HBox row = new HBox(6, tag);
        if (finding.signal() != Finding.Signal.NONE) {
            Label arrow = new Label(finding.signal() == Finding.Signal.UP ? "▲" : "▼");
            arrow.getStyleClass().add(finding.signal() == Finding.Signal.UP ? "insight-up" : "insight-down");
            arrow.setTooltip(new Tooltip(finding.signal().label()));
            arrow.setMinWidth(Region.USE_PREF_SIZE);
            row.getChildren().add(arrow);
        }
        row.getChildren().add(body);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static final List<com.aresstack.aitrader.domain.insight.ReportKind> RANK = List.of(
            com.aresstack.aitrader.domain.insight.ReportKind.SYNTHESIS, com.aresstack.aitrader.domain.insight.ReportKind.REVIEW,
            com.aresstack.aitrader.domain.insight.ReportKind.NOTE,
            com.aresstack.aitrader.domain.insight.ReportKind.GEOPOLITICAL, com.aresstack.aitrader.domain.insight.ReportKind.FUNDAMENTAL,
            com.aresstack.aitrader.domain.insight.ReportKind.TECHNICAL);

    private static final Map<Finding.Kind, String> TAGS = Map.of(Finding.Kind.FACT, "Fakt", Finding.Kind.METRIC, "Zahl",
            Finding.Kind.ASSUMPTION, "Ann.", Finding.Kind.AI_CONCLUSION, "KI", Finding.Kind.GAP, "fehlt");

    /** A run the user started: the buttons rest while it works, and a failure is said. */
    private <T> void work(Callable<T> task, Consumer<T> done) {
        running++;
        enable();
        warn(insights.storageNote());
        background(task, result -> {
            running--;
            enable();
            done.accept(result);
        }, failure -> {
            running--;
            enable();
            warn(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        });
    }

    private <T> void background(Callable<T> task, Consumer<T> done) {
        background(task, done, failure -> warn(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
    }

    private <T> void background(Callable<T> task, Consumer<T> done, Consumer<Throwable> failed) {
        worker.execute(() -> {
            try {
                T result = task.call();
                Platform.runLater(() -> {
                    if (!closed) done.accept(result);
                });
            } catch (Throwable failure) {
                Platform.runLater(() -> {
                    if (!closed) failed.accept(failure);
                });
            }
        });
    }

    private void warn(String message) {
        notice.setText(message == null ? "" : message);
        notice.setVisible(message != null && !message.isBlank());
    }

    private void showSources() {
        background(insights::sources, sources -> {
            TableView<DataSource> list = new TableView<>();
            list.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            list.getColumns().add(sourceColumn("Quelle", 200, DataSource::label));
            list.getColumns().add(sourceColumn("Inhalt", 280, DataSource::content));
            list.getColumns().add(sourceColumn("Werte", 70, source -> String.valueOf(source.observations())));
            list.getColumns().add(sourceColumn("Zuletzt", 120, source -> ReportText.moment(source.lastImport(), ZONE)));
            list.getColumns().add(sourceColumn("Bedingungen", 320, DataSource::terms));
            list.getItems().setAll(sources);
            list.setPrefSize(1000, 260);
            Dialog<Void> dialog = new Dialog<>();
            dialog.setTitle("Datenbestand");
            if (root.getScene() != null) dialog.initOwner(root.getScene().getWindow());
            dialog.getDialogPane().setContent(list);
            dialog.getDialogPane().getButtonTypes().add(new ButtonType("Schließen", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE));
            demo.ui.fx.ui.Dialogs.decorate(dialog);
            dialog.show();
        });
    }

    private static TableColumn<DataSource, String> sourceColumn(String name, double width, Function<DataSource, String> value) {
        TableColumn<DataSource, String> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        MenuItem sources = new MenuItem("Datenbestand …");
        sources.setOnAction(event -> showSources());
        if (upkeep == null) return List.of(recompute, links, copy, sources);
        javafx.scene.control.CheckMenuItem automatic = new javafx.scene.control.CheckMenuItem("Stündlich aktualisieren");
        automatic.setSelected(upkeep.on());
        automatic.setOnAction(event -> upkeep.set(automatic.isSelected()));
        return List.of(recompute, automatic, links, copy, sources);
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        reload(null);
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        instrument = selection == null ? null : selection.instrument();
        enable();
    }

    @Override public void close() {
        closed = true;
        stopListening.run();
    }
}
