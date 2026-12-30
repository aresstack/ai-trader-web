package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * One strategy step by step on the newest candles: what it is waiting for, which marks it goes by
 * and why it confirmed. Here it can also be asked about shorter candles than days.
 */
final class StrategyExactCheck extends VBox implements AutoCloseable {
    private final TradingDesk desk;
    private final Async async;
    private final Supplier<Optional<TradePlan>> plan;
    private final ChoiceMenu<AggregationPeriod> interval = new ChoiceMenu<>("Wie lang eine Kerze ist, auf die die Regel schaut");
    private final Label verdict = new Label();
    private final VBox findings = TradingUi.findings("strategy-findings");
    private final TableView<Observation> observations = new TableView<>();
    private final TableView<StrategySignal> signals = new TableView<>();
    private final TableView<PatternMatch> patterns = new TableView<>();

    private StrategySpec spec;
    private Instrument instrument;
    private Listing listing;
    /** What is on screen; the same question is not asked twice. */
    private List<Object> asked = List.of();

    private record Checked(StrategyEvaluation evaluation, List<PatternMatch> patterns, BarSeries bars) {
    }

    StrategyExactCheck(TradingDesk desk, Executor worker, Supplier<Optional<TradePlan>> plan) {
        super(6);
        this.desk = desk;
        this.plan = plan;
        async = new Async(worker);
        setPadding(new Insets(8));
        interval.setId("strategy-interval");
        interval.add(AggregationPeriod.ONE_DAY, "Tageskerzen").add(AggregationPeriod.ONE_HOUR, "1 Stunde").add(AggregationPeriod.THIRTY_MINUTES, "30 Minuten")
                .add(AggregationPeriod.FIFTEEN_MINUTES, "15 Minuten").add(AggregationPeriod.FIVE_MINUTES, "5 Minuten");
        interval.setOnChosen(period -> check());
        verdict.setId("strategy-exact-verdict");
        verdict.setWrapText(true);
        HBox.setHgrow(verdict, Priority.ALWAYS);
        HBox top = new HBox(8, interval, verdict);
        top.setAlignment(Pos.CENTER_LEFT);
        buildTables();
        getChildren().addAll(top, findings, signals, observations, patterns);
    }

    private void buildTables() {
        signals.setId("strategy-signals");
        TradingUi.column(signals, "Signal", 90, row -> switch (row.type()) {
            case ENTRY -> "Kauf";
            case EXIT -> "Verkauf";
            case WARNING -> "Warnung";
        });
        TradingUi.column(signals, "Bestätigt", 120, row -> TradingText.stamp(row.confirmedAt()));
        TradingUi.number(signals, "Kurs", 80, row -> TradingText.price(row.referencePrice()));
        TradingUi.number(signals, "Ziel", 80, row -> TradingText.price(row.target()));
        TradingUi.column(signals, "Warum", 420, row -> String.join("; ", row.explanation()));
        signals.setPlaceholder(new Label("Kein bestätigtes Signal."));
        signals.setPrefHeight(90);
        signals.setMinHeight(70);
        observations.setId("strategy-observations");
        TradingUi.column(observations, "Beobachtung", 100, row -> switch (row.state()) {
            case WATCHING -> "läuft";
            case CONFIRMED -> "bestätigt";
            case DISCARDED -> "verworfen";
            case EXPIRED -> "abgelaufen";
        });
        TradingUi.column(observations, "Beginn", 120, row -> TradingText.stamp(row.startedAt()));
        TradingUi.column(observations, "Endet", 120, row -> TradingText.stamp(row.endsAt()));
        TradingUi.column(observations, "Marken", 200, row -> StrategyWords.marks(row.levels()));
        TradingUi.column(observations, "Warum", 420, row -> row.explanation() == null ? "" : String.join("; ", row.explanation()));
        observations.setPlaceholder(new Label("Keine laufende Beobachtung."));
        observations.setPrefHeight(110);
        observations.setMinHeight(70);
        patterns.setId("strategy-patterns");
        TradingUi.column(patterns, "Muster", 160, PatternMatch::label);
        TradingUi.column(patterns, "Bestätigt", 120, row -> TradingText.stamp(row.confirmedAt()));
        TradingUi.column(patterns, "Richtung", 80, row -> row.bearish() ? "fallend" : "steigend");
        TradingUi.column(patterns, "Marken", 360, row -> StrategyWords.marks(row.levels()));
        patterns.setPlaceholder(new Label("Kein Muster in den fertigen Kerzen."));
        patterns.setPrefHeight(110);
        patterns.setMinHeight(70);
    }

    /** What to check; nothing happens before {@link #check()}. */
    void about(StrategySpec chosen, Instrument selected, Listing venue) {
        spec = chosen;
        instrument = selected;
        listing = venue;
    }

    /** Ask the rule now, unless the answer is on screen already. */
    void check() {
        AggregationPeriod period = interval.value();
        if (spec == null || instrument == null) {
            verdict.setText(spec == null ? "Diese Strategie lässt sich nicht einzeln prüfen." : "");
            return;
        }
        StrategySpec checked = new StrategySpec(spec.strategyId(), spec.ruleVersion(), spec.parameters(), period, spec.priceKind());
        List<Object> question = java.util.Arrays.asList(checked, instrument, listing);
        if (question.equals(asked)) return;
        asked = question;
        Instrument target = instrument;
        Listing venue = listing;
        Instant now = desk.environment().clock().instant();
        Optional<TradePlan> known = plan.get();
        verdict.setText("Wird geprüft …");
        async.run(() -> {
            Listing used = venue != null ? venue : desk.data().listings(InstrumentRef.of(target)).stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("Für " + target.name() + " ist kein Handelsplatz bekannt."));
            boolean daily = period == AggregationPeriod.ONE_DAY;
            LocalDate today = LocalDate.ofInstant(now, ZoneId.systemDefault());
            BarSeries days = desk.data().bars(used, new HistoryRequest(today.minusDays(400), AggregationPeriod.ONE_DAY));
            BarSeries bars = daily ? days : desk.data().bars(used, new HistoryRequest(today.minusDays(30), period));
            StrategyContext context = new StrategyContext(bars, Optional.of(days), known, Optional.empty(), List.of(),
                    desk.data().calendar(used.exchangeId()), now);
            return new Checked(desk.strategies().evaluate(checked, context), desk.strategies().patterns(bars, now), bars);
        }, this::show, failure -> {
            asked = List.of();
            verdict.setText(failure.getMessage() == null ? "Die Prüfung ist fehlgeschlagen." : failure.getMessage());
        });
    }

    private void show(Checked result) {
        StrategyEvaluation evaluation = result.evaluation();
        observations.getItems().setAll(evaluation.observations() == null ? List.of() : evaluation.observations());
        signals.getItems().setAll(evaluation.signals() == null ? List.of() : evaluation.signals());
        patterns.getItems().setAll(result.patterns());
        List<Finding> notes = evaluation.findings();
        TradingUi.show(findings, notes);
        String data = " " + result.bars().closedCandles().size() + " fertige Kerzen, Stand " + TradingText.stamp(evaluation.asOf()) + ".";
        if (!evaluation.complete()) verdict.setText("Die Daten reichen für kein Urteil." + data);
        else if (!signals.getItems().isEmpty()) verdict.setText("Signal bestätigt." + data);
        else if (!observations.getItems().isEmpty()) verdict.setText("Wird beobachtet, noch nicht bestätigt." + data);
        else verdict.setText("Kein Signal." + data);
    }

    Label verdict() {
        return verdict;
    }

    @Override public void close() {
        async.close();
    }
}
