package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.ValueChip;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The strategy catalogue: what each rule does in words, its adjustable test parameters and what
 * it says right now about the instrument in focus. The check runs by itself whenever strategy,
 * parameter, interval or instrument change, reads finished candles only and explains every step.
 * A signal is no order; at most it becomes part of a plan.
 */
public final class StrategiesView extends BorderPane implements AutoCloseable {
    private static final List<AggregationPeriod> INTERVALS = List.of(AggregationPeriod.FIVE_MINUTES, AggregationPeriod.FIFTEEN_MINUTES,
            AggregationPeriod.THIRTY_MINUTES, AggregationPeriod.ONE_HOUR, AggregationPeriod.ONE_DAY);

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final TradingDesk desk;
    private final TradingWorkbench workbench;
    private final Async async;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Strategien");
    private final ListView<StrategyDefinition> list = new ListView<>();
    private final Label name = new Label();
    private final Label description = TradingUi.muted("");
    private final GridPane rules = TradingUi.form();
    private final GridPane parameters = TradingUi.form();
    private final ValueChip interval = new ValueChip("Signalintervall");
    private final Label instrumentLine = new Label();
    private final Label verdict = new Label();
    private final VBox validation = TradingUi.findings("strategy-validation");
    private final VBox evaluationFindings = TradingUi.findings("strategy-findings");
    private final TableView<Observation> observations = new TableView<>();
    private final TableView<StrategySignal> signals = new TableView<>();
    private final TableView<PatternMatch> patterns = new TableView<>();
    private final Button toPlan = new Button("In den Handelsplan übernehmen");
    private final Label status = new Label();
    private final PauseTransition debounce = new PauseTransition(Duration.millis(200));
    private final Map<String, TextField> fields = new LinkedHashMap<>();
    private final Map<String, StrategySpec> edited = new LinkedHashMap<>();

    private Instrument instrument;
    private Listing listing;
    private StrategySpec spec;
    private boolean loading;
    private boolean closed;

    public StrategiesView(DesktopContext context, FxWorkspace workspace) {
        this.context = context;
        this.workspace = workspace;
        this.desk = context.trading();
        this.workbench = TradingWorkbench.of(context);
        this.async = new Async(context.worker());
        getStyleClass().add("strategies-view");
        setId("strategies-view");

        interval.setId("strategy-interval");
        interval.setMenuSide(javafx.geometry.Side.BOTTOM);
        interval.setItems(this::intervalMenu);
        instrumentLine.setId("strategy-instrument");
        Toolbar bar = new Toolbar(TradingUi.caption("Geprüft an"), instrumentLine, interval);
        bar.spacer();
        bar.getChildren().add(TradingUi.modeBadge(desk.mode()));
        InstrumentDrag.target(bar, transfer -> {
            if (transfer.resolved()) showInstrument(transfer.instrument(), transfer.listing());
        });

        list.setId("strategy-list");
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(StrategyDefinition item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : kind(item.kind()) + " · " + item.name());
            }
        });
        list.setPlaceholder(TradingUi.placeholder("Der Strategiekatalog ist in dieser Umgebung nicht verfügbar."));
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> showDefinition(after));

        name.getStyleClass().add("heading");
        name.setId("strategy-name");
        verdict.setId("strategy-verdict");
        verdict.setWrapText(true);
        toPlan.setId("strategy-to-plan");
        toPlan.setOnAction(action -> takeIntoPlan());
        buildTables();
        VBox detail = new VBox(8, name, description, TradingUi.section("Regel", rules),
                TradingUi.section("Testparameter", parameters,
                        TradingUi.muted("Die Zahlen sind veränderbare Annahmen zum Prüfen, keine Handelsregel und keine Renditezusage."), validation),
                TradingUi.section("Jetzt am Instrument", verdict, evaluationFindings, observations, signals, toPlan),
                TradingUi.section("Erkannte Chartmuster", patterns));
        detail.setPadding(new Insets(8));
        SplitPane split = new SplitPane(list, TradingUi.scroll(detail));
        split.setDividerPositions(0.3);

        TableView<CoverageRow> coverage = new TableView<>();
        coverage.setId("strategy-coverage");
        TradingUi.number(coverage, "Nr.", 40, row -> String.valueOf(row.number()));
        TradingUi.column(coverage, "Strategie", 240, CoverageRow::name);
        TradingUi.column(coverage, "Stand", 110, row -> switch (row.status()) {
            case IMPLEMENTED -> "umgesetzt";
            case PLANNED -> "vorgesehen";
            case NOT_DEFINABLE -> "nicht eindeutig definierbar";
        });
        TradingUi.column(coverage, "Im Katalog als", 160, CoverageRow::strategyId);
        TradingUi.column(coverage, "Anmerkung", 420, CoverageRow::note);
        coverage.setPlaceholder(TradingUi.placeholder("Keine Abdeckungsmatrix verfügbar."));
        coverage.getItems().setAll(desk.strategies().coverage());

        Tab catalog = new Tab("Katalog", split);
        Tab matrix = new Tab("Abdeckung", coverage);
        TabPane tabs = new TabPane(catalog, matrix);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        BorderPane top = new BorderPane(tabs);
        top.setTop(bar);
        setCenter(top);
        status.getStyleClass().add("panel-status");
        status.setId("strategy-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);
        debounce.setOnFinished(event -> evaluate());

        list.getItems().setAll(desk.strategies().catalog());
        Selection focus = workspace == null ? null : workspace.focusSelection().orElse(null);
        showInstrument(focus == null ? null : focus.instrument(), focus == null ? null : focus.listing());
        if (!list.getItems().isEmpty()) list.getSelectionModel().select(0);
        else showDefinition(null);
    }

    private static String kind(StrategyDefinition.Kind kind) {
        return switch (kind) {
            case ENTRY -> "Einstieg";
            case EXIT -> "Ausstieg";
            case COMPARISON -> "Vergleich";
        };
    }

    private void buildTables() {
        observations.setId("strategy-observations");
        TradingUi.column(observations, "Beobachtung", 110, row -> switch (row.state()) {
            case WATCHING -> "läuft";
            case CONFIRMED -> "bestätigt";
            case DISCARDED -> "verworfen";
            case EXPIRED -> "abgelaufen";
        });
        TradingUi.column(observations, "Beginn", 120, row -> TradingText.stamp(row.startedAt()));
        TradingUi.column(observations, "Bestätigt", 120, row -> TradingText.stamp(row.confirmedAt()));
        TradingUi.column(observations, "Endet", 120, row -> TradingText.stamp(row.endsAt()));
        TradingUi.column(observations, "Marken", 220, row -> row.levels() == null ? "" : row.levels().entrySet().stream()
                .map(entry -> entry.getKey() + " " + TradingText.price(entry.getValue())).collect(Collectors.joining(", ")));
        TradingUi.column(observations, "Erklärung", 420, row -> row.explanation() == null ? "" : String.join("; ", row.explanation()));
        observations.setPlaceholder(new Label("Keine laufende Beobachtung."));
        observations.setPrefHeight(110);
        signals.setId("strategy-signals");
        TradingUi.column(signals, "Signal", 90, row -> switch (row.type()) {
            case ENTRY -> "Einstieg";
            case EXIT -> "Ausstieg";
            case WARNING -> "Warnung";
        });
        TradingUi.column(signals, "Bestätigt am Schluss von", 150, row -> TradingText.stamp(row.confirmedAt()));
        TradingUi.number(signals, "Schlusskurs", 90, row -> TradingText.price(row.referencePrice()));
        TradingUi.number(signals, "Ziel", 90, row -> TradingText.price(row.target()));
        TradingUi.column(signals, "Herleitung", 520, row -> row.explanation() == null ? "" : String.join("; ", row.explanation()));
        signals.setPlaceholder(new Label("Kein bestätigtes Signal."));
        signals.setPrefHeight(90);
        patterns.setId("strategy-patterns");
        TradingUi.column(patterns, "Muster", 160, PatternMatch::label);
        TradingUi.column(patterns, "Bestätigt", 130, row -> TradingText.stamp(row.confirmedAt()));
        TradingUi.column(patterns, "Richtung", 90, row -> row.bearish() ? "fallend" : "steigend");
        TradingUi.column(patterns, "Marken", 360, row -> row.levels() == null ? "" : row.levels().entrySet().stream()
                .map(entry -> entry.getKey() + " " + TradingText.price(entry.getValue())).collect(Collectors.joining(", ")));
        patterns.setPlaceholder(new Label("Kein Muster in den abgeschlossenen Kerzen."));
        patterns.setPrefHeight(110);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Check the strategies against another instrument. */
    public void showInstrument(Instrument selected, Listing venue) {
        instrument = selected;
        listing = venue;
        instrumentLine.setText(selected == null ? "kein Instrument im Fokus"
                : selected.name() + (venue == null ? "" : " · " + venue.venue()));
        title.set(selected == null ? "Strategien" : "Strategien · " + selected.name());
        scheduleEvaluation();
    }

    /** The spec as edited; empty while no strategy is selected. */
    public Optional<StrategySpec> spec() {
        return Optional.ofNullable(spec);
    }

    private void showDefinition(StrategyDefinition definition) {
        loading = true;
        try {
            rules.getChildren().clear();
            parameters.getChildren().clear();
            fields.clear();
            if (definition == null) {
                name.setText("Keine Strategie gewählt");
                description.setText("");
                spec = null;
                interval.setValue("");
                toPlan.setDisable(true);
                return;
            }
            name.setText(definition.name());
            description.setText(definition.description());
            if (definition.entryRule() != null && !definition.entryRule().isBlank()) TradingUi.row(rules, "Einstieg", wrapped(definition.entryRule()));
            if (definition.exitRule() != null && !definition.exitRule().isBlank()) TradingUi.row(rules, "Ausstieg", wrapped(definition.exitRule()));
            if (definition.requiredData() != null && !definition.requiredData().isEmpty()) {
                TradingUi.row(rules, "Benötigte Daten", wrapped(String.join(", ", definition.requiredData())));
            }
            TradingUi.row(rules, "Regelversion", new Label(String.valueOf(definition.ruleVersion())
                    + (definition.issues() == null || definition.issues().isEmpty() ? "" : " · Issues "
                    + definition.issues().stream().map(number -> "#" + number).collect(Collectors.joining(", ")))));
            spec = edited.computeIfAbsent(definition.id(), id -> desk.strategies().defaults(id).orElse(null));
            if (spec == null) {
                toPlan.setDisable(true);
                return;
            }
            for (StrategyParameter parameter : definition.parameters() == null ? List.<StrategyParameter>of() : definition.parameters()) {
                TextField field = TradingUi.field("strategy-parameter-" + parameter.key(), "", 80);
                BigDecimal current = spec.parameters() == null ? null : spec.parameters().get(parameter.key());
                field.setText(TradingText.input(current == null ? parameter.defaultValue() : current));
                field.textProperty().addListener((observable, before, after) -> parameterChanged(parameter, field));
                String range = (parameter.minimum() == null ? "" : "von " + TradingText.input(parameter.minimum()) + " ")
                        + (parameter.maximum() == null ? "" : "bis " + TradingText.input(parameter.maximum()) + " ")
                        + (parameter.unit() == null ? "" : parameter.unit());
                TradingUi.row(parameters, parameter.label(), new HBox(6, field, TradingUi.muted(range.strip())));
                fields.put(parameter.key(), field);
            }
            interval.setValue(intervalLabel(spec.signalInterval()));
            toPlan.setDisable(definition.kind() == StrategyDefinition.Kind.COMPARISON);
            toPlan.setText(definition.kind() == StrategyDefinition.Kind.EXIT ? "Als Ausstieg in den Handelsplan übernehmen"
                    : "Als Einstieg in den Handelsplan übernehmen");
        } finally {
            loading = false;
        }
        scheduleEvaluation();
    }

    private static Label wrapped(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        return label;
    }

    private void parameterChanged(StrategyParameter parameter, TextField field) {
        if (loading || spec == null) return;
        Optional<BigDecimal> value = TradingText.parse(field.getText());
        if (value.isEmpty()) {
            TradingUi.show(validation, List.of(Finding.blocking("PARAMETER", parameter.label() + ": bitte eine Zahl eingeben.")));
            return;
        }
        spec = spec.with(parameter.key(), value.get());
        edited.put(spec.strategyId(), spec);
        scheduleEvaluation();
    }

    private List<MenuItem> intervalMenu() {
        List<MenuItem> items = new ArrayList<>();
        if (spec == null) return items;
        for (AggregationPeriod period : INTERVALS) {
            RadioMenuItem item = new RadioMenuItem(intervalLabel(period));
            item.setSelected(period == spec.signalInterval());
            item.setOnAction(action -> {
                spec = new StrategySpec(spec.strategyId(), spec.ruleVersion(), spec.parameters(), period, spec.priceKind());
                edited.put(spec.strategyId(), spec);
                interval.setValue(intervalLabel(period));
                scheduleEvaluation();
            });
            items.add(item);
        }
        return items;
    }

    private static String intervalLabel(AggregationPeriod period) {
        return switch (period) {
            case ONE_SECOND -> "1 Sekunde";
            case ONE_MINUTE -> "1 Minute";
            case FIVE_MINUTES -> "5 Minuten";
            case FIFTEEN_MINUTES -> "15 Minuten";
            case THIRTY_MINUTES -> "30 Minuten";
            case ONE_HOUR -> "1 Stunde";
            case ONE_DAY -> "Tag";
        };
    }

    private void scheduleEvaluation() {
        if (loading) return;
        async.invalidate();
        verdict.setText("Wird geprüft …");
        observations.getItems().clear();
        signals.getItems().clear();
        TradingUi.show(evaluationFindings, List.of());
        debounce.playFromStart();
    }

    /** Evaluate now instead of after the typing pause, e.g. in a test. */
    public void evaluateNow() {
        debounce.stop();
        evaluate();
    }

    private record Checked(StrategyEvaluation evaluation, List<PatternMatch> patterns, BarSeries bars) {
    }

    private void evaluate() {
        if (closed) return;
        if (spec == null) {
            verdict.setText("");
            return;
        }
        List<Finding> invalid = desk.strategies().validate(spec);
        TradingUi.show(validation, invalid);
        if (Finding.anyBlocks(invalid)) {
            verdict.setText("Mit diesen Parametern wird nicht geprüft.");
            return;
        }
        if (instrument == null) {
            verdict.setText("Kein Instrument im Fokus. Ein Instrument im Chart oder in der Watchlist wählen oder auf die Kopfzeile ziehen.");
            return;
        }
        StrategySpec checked = spec;
        Instrument target = instrument;
        Listing venue = listing;
        Instant now = desk.environment().clock().instant();
        PlanId active = workbench.activePlanProperty().get();
        async.run(() -> {
            Listing used = venue != null ? venue : desk.data().listings(InstrumentRef.of(target)).stream().findFirst().orElse(null);
            if (used == null) throw new IllegalStateException("Für " + target.name() + " ist kein Handelsplatz bekannt.");
            int days = checked.signalInterval() == AggregationPeriod.ONE_DAY ? 400 : 30;
            BarSeries bars = desk.data().bars(used, HistoryRequest.recentDays(days, checked.signalInterval()));
            BarSeries daily = checked.signalInterval() == AggregationPeriod.ONE_DAY ? bars
                    : desk.data().bars(used, HistoryRequest.recentDays(400, AggregationPeriod.ONE_DAY));
            Optional<TradePlan> plan = active == null ? Optional.empty() : desk.plans().plan(active)
                    .filter(candidate -> candidate.underlyingInstrument().sameInstrument(InstrumentRef.of(target)));
            StrategyContext strategyContext = new StrategyContext(bars, Optional.of(daily), plan, Optional.empty(), List.of(),
                    desk.data().calendar(used.exchangeId()), now);
            return new Checked(desk.strategies().evaluate(checked, strategyContext), desk.strategies().patterns(bars, now), bars);
        }, result -> show(result), failure -> verdict.setText(failure.getMessage() == null ? "Die Prüfung ist fehlgeschlagen." : failure.getMessage()));
    }

    private void show(Checked result) {
        StrategyEvaluation evaluation = result.evaluation();
        observations.getItems().setAll(evaluation.observations() == null ? List.of() : evaluation.observations());
        signals.getItems().setAll(evaluation.signals() == null ? List.of() : evaluation.signals());
        patterns.getItems().setAll(result.patterns());
        TradingUi.show(evaluationFindings, evaluation.findings());
        String data = result.bars().closedCandles().size() + " abgeschlossene Kerzen · " + result.bars().quality().label()
                + (result.bars().source().isEmpty() ? "" : " · " + result.bars().source());
        if (!evaluation.complete()) verdict.setText("Unvollständig: die Daten reichen für kein Urteil. " + data);
        else if (!signals.getItems().isEmpty()) verdict.setText("Signal bestätigt. Es entsteht daraus höchstens ein Entwurf, keine Order. " + data);
        else if (!observations.getItems().isEmpty()) verdict.setText("Beobachtung läuft, noch nicht bestätigt. " + data);
        else verdict.setText("Kein Signal. " + data);
        status.setText("Parameterversion " + evaluation.spec().parameterVersion() + " · geprüft " + TradingText.stamp(evaluation.asOf()));
    }

    /** Append the strategy with its parameters to the plan being worked on, as a new version. */
    private void takeIntoPlan() {
        StrategyDefinition definition = list.getSelectionModel().getSelectedItem();
        PlanId active = workbench.activePlanProperty().get();
        if (definition == null || spec == null) return;
        if (active == null || desk.plans().plan(active).isEmpty()) {
            status.setText("Kein Handelsplan in Arbeit. Erst im Fenster „Handelsplan“ einen Plan anlegen oder wählen.");
            return;
        }
        TradePlan plan = desk.plans().plan(active).get();
        try {
            PlanChange change;
            if (definition.kind() == StrategyDefinition.Kind.EXIT) {
                List<StrategySpec> exits = new ArrayList<>(plan.current().exits());
                exits.removeIf(existing -> existing.strategyId().equals(spec.strategyId()));
                exits.add(spec);
                change = new PlanChange(null, null, null, null, null, null, null, exits, null);
            } else {
                change = new PlanChange(null, null, null, null, null, null, spec, null, null);
            }
            desk.plans().revise(active, change, definition.name() + " übernommen (Parameterversion " + spec.parameterVersion() + ")");
            status.setText(definition.name() + " steht jetzt im Plan für " + plan.underlyingInstrument().label() + ".");
        } catch (RuntimeException failure) {
            status.setText(failure.getMessage() == null ? "Die Strategie konnte nicht übernommen werden." : failure.getMessage());
        }
    }

    @Override public void close() {
        closed = true;
        debounce.stop();
        async.close();
    }
}
