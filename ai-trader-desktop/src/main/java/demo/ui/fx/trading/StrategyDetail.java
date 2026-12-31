package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.desk.PastOfSecurity;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.ui.Ui;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One strategy at the security in focus: what it did there in the past years against simply
 * holding, drawn into the price, and below it every purchase, the exact rule and the check step by
 * step.
 */
final class StrategyDetail extends VBox implements AutoCloseable {
    /** What stands for buying on the first day and keeping it. */
    static final String HOLD_NAME = "Einfach halten";
    static final String HOLD_SUMMARY = "Am ersten Tag kaufen und nichts mehr tun.";
    /** Candles of the picture of a selling strategy, about a year. */
    private static final int SELLS_SHOWN = 260;
    /** Up to this width the reason of a purchase and of a sale is worth more than the prices beside it. */
    private static final double REASON = 115;

    /** One line of the table below the chart: a purchase of a buying strategy, or a moment a selling one said to sell. */
    private record Entry(ReviewTrade trade, StrategySignal sell) {
    }

    private final Label name = new Label();
    private final Label sentence = TradingUi.muted("");
    private final Button toPlan = new Button("Handelsplan");
    private final Tooltip toPlanTip = new Tooltip();
    private final BigFigure result = new BigFigure("strategy-result", "Ergebnis");
    private final BigFigure hold = new BigFigure("strategy-hold", HOLD_NAME);
    private final BigFigure won = new BigFigure("strategy-won", "Käufe mit Gewinn");
    private final FlowPane figures = new FlowPane(28, 4, result, hold, won);
    private final Label judgement = new Label();
    private final Hyperlink tryOut = new Hyperlink("Stopp und Ziel ausprobieren");
    private final FlowPane judged = new FlowPane(16, 0, judgement, tryOut);
    private final Label summary = new Label();
    private final Hyperlink measured = new Hyperlink();
    private final Tooltip measuredTip = new Tooltip();
    private final SignalChart chart = new SignalChart("strategy-chart");
    private final TabPane tabs = new TabPane();
    private final Tab entriesTab = new Tab("Käufe");
    private final Tab ruleTab = new Tab("Regel");
    private final Tab exactTab = new Tab("Genau geprüft");
    private final TableView<Entry> entries = new TableView<>();
    private final TableColumn<Entry, String> bought = new TableColumn<>("Gekauft"), buyPrice = new TableColumn<>("Kaufkurs"),
            whyBought = new TableColumn<>("Warum gekauft"), sold = new TableColumn<>("Verkauft"), sellPrice = new TableColumn<>("Verkaufskurs"),
            gain = new TableColumn<>("Ergebnis"), why = new TableColumn<>("Warum verkauft");
    private final TableColumns columns;
    private final StrategyRulePane rule;
    private final StrategyExactCheck exact;
    private boolean picking;
    private ZoneId zone = ZoneId.systemDefault();
    private boolean selling;

    StrategyDetail(StrategyRulePane rule, StrategyExactCheck exact, Runnable takeIntoPlan, Runnable tryOutRules) {
        super(6);
        this.rule = rule;
        this.exact = exact;
        setPadding(new Insets(8, 8, 4, 8));
        getStyleClass().add("strategy-detail");
        name.setId("strategy-name");
        name.getStyleClass().add("title-large");
        name.setMinWidth(0);
        sentence.setId("strategy-sentence");
        toPlan.setId("strategy-to-plan");
        toPlan.getStyleClass().add("primary");
        toPlan.setMinWidth(Region.USE_PREF_SIZE);
        toPlan.setOnAction(action -> takeIntoPlan.run());
        toPlanTip.setWrapText(true);
        toPlanTip.setMaxWidth(360);
        // A disabled button shows no tooltip, so the reason sits on what holds it.
        HBox planHolder = new HBox(toPlan);
        Tooltip.install(planHolder, toPlanTip);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(8, name, gap, planHolder);
        head.setAlignment(Pos.CENTER_LEFT);
        figures.setId("strategy-figures");
        judgement.setId("strategy-judgement");
        judgement.getStyleClass().add("strategy-judgement");
        judgement.setMinWidth(0);
        judged.setAlignment(Pos.CENTER_LEFT);
        tryOut.setId("strategy-try-out");
        tryOut.getStyleClass().add("quiet-link");
        tryOut.setMinWidth(Region.USE_PREF_SIZE);
        tryOut.setTooltip(PlanPriceField.tip("Zeigt in der Auswertung, was ein anderer Stopp, ein Ziel oder eine andere Haltedauer in Euro geändert hätte, auch mit einem Optionsschein."));
        tryOut.setOnAction(action -> {
            tryOut.setVisited(false);
            tryOutRules.run();
        });
        AdvisorMay.press(tryOut);
        summary.setId("strategy-summary");
        summary.setWrapText(true);
        summary.setMinHeight(Region.USE_PREF_SIZE);
        sentence.setMinHeight(Region.USE_PREF_SIZE);
        chart.setPrefHeight(260);
        chart.setMinHeight(130);
        VBox.setVgrow(chart, Priority.ALWAYS);
        columns = entryTable();
        chart.setOnPicked(index -> {
            picking = true;
            try {
                if (index < 0) entries.getSelectionModel().clearSelection();
                else entries.getItems().stream().filter(entry -> entry.trade() != null && index(entry) == index).findFirst().ifPresent(entry -> {
                    entries.getSelectionModel().select(entry);
                    entries.scrollTo(entry);
                    tabs.getSelectionModel().select(entriesTab);
                });
            } finally {
                picking = false;
            }
        });
        entriesTab.setContent(entries);
        ruleTab.setContent(TradingUi.scroll(rule));
        exactTab.setContent(TradingUi.scroll(exact));
        tabs.setId("strategy-tabs");
        tabs.getTabs().setAll(entriesTab, ruleTab, exactTab);
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (after == exactTab) exact.check();
        });
        tabs.setPrefHeight(190);
        tabs.setMinHeight(150);
        measured.setId("strategy-evidence");
        measured.getStyleClass().add("quiet-link");
        measured.setWrapText(true);
        measured.setMinHeight(Region.USE_PREF_SIZE);
        measuredTip.setWrapText(true);
        measuredTip.setMaxWidth(420);
        measured.setTooltip(measuredTip);
        AdvisorMay.press(measured);
        evidence("", "", null);
        getChildren().addAll(head, sentence, figures, judged, summary, measured, chart, tabs);
    }

    private static TableColumn<Entry, String> text(TableColumn<Entry, String> column, double width, Function<Entry, String> text) {
        column.setCellValueFactory(cell -> new SimpleStringProperty(text.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    private TableColumns entryTable() {
        entries.setId("strategy-purchases");
        entries.accessibleTextProperty().bind(entriesTab.textProperty());
        entries.getColumns().add(text(bought, 80, entry -> entry.trade() == null ? "" : StrategyWords.longDay(entry.trade().boughtAt(), zone)));
        entries.getColumns().add(text(buyPrice, 80, entry -> entry.trade() == null ? "" : TradingText.price(entry.trade().buyPrice())));
        entries.getColumns().add(text(whyBought, 150, entry -> entry.trade() == null ? "" : StrategyWords.inShort(entry.trade().buyReason())));
        entries.getColumns().add(text(sold, 80, entry -> entry.trade() == null ? StrategyWords.longDay(entry.sell().confirmedAt(), zone)
                : entry.trade().open() ? "läuft noch" : StrategyWords.longDay(entry.trade().soldAt(), zone)));
        entries.getColumns().add(text(sellPrice, 90, entry -> TradingText.price(entry.trade() == null ? entry.sell().referencePrice() : entry.trade().sellPrice())));
        entries.getColumns().add(text(gain, 80, entry -> entry.trade() == null ? "" : TradingText.signedPercent(entry.trade().result())));
        entries.getColumns().add(text(why, 240, entry -> StrategyWords.inShort(entry.trade() == null ? String.join("; ", entry.sell().explanation()) : entry.trade().sellReason())));
        gain.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(empty ? null : text);
                getStyleClass().removeAll("price-up", "price-down");
                if (!empty && text != null && !text.isEmpty()) getStyleClass().add(text.startsWith("−") ? "price-down" : "price-up");
            }
        });
        entries.setRowFactory(table -> new TableRow<>() {
            private final Tooltip tip = new Tooltip();
            {
                tip.setWrapText(true);
                tip.setMaxWidth(460);
            }

            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                String reason = empty || entry == null || entry.trade() == null ? "" : entry.trade().buyReason();
                if (reason.isBlank()) {
                    setTooltip(null);
                } else {
                    tip.setText("Gekauft, weil: " + reason + (entry.trade().open() ? "" : "\nVerkauft, weil: " + entry.trade().sellReason()));
                    setTooltip(tip);
                }
            }
        });
        entries.getSelectionModel().selectedItemProperty().addListener((observable, before, after) -> {
            if (!picking && !selling) chart.pick(after == null || after.trade() == null ? -1 : index(after));
        });
        entries.setPlaceholder(new Label("Kein Kauf in dieser Zeit."));
        return TableColumns.of(entries, "strategy-purchases").scrolls().always(bought, sold, gain).fills(whyBought, REASON).fills(why, REASON).optional(whyBought, sellPrice, buyPrice)
                .numbers(buyPrice, sellPrice, gain).install();
    }

    /** Place of the purchase in the review; the table lists the newest first. */
    private int index(Entry entry) {
        return entries.getItems().size() - 1 - entries.getItems().indexOf(entry);
    }

    /**
     * @param hold   whether this is the row for simply holding
     * @param trial  empty for a selling strategy, for the comparison with holding and before anything is checked
     * @param signal what it says when it says to act right now, as a sentence; empty otherwise
     * @param past   {@code null} until the prices are there
     * @param review {@code null} until they are checked
     * @param gap    what the picture says as long as there is nothing to draw
     */
    void show(StrategyDefinition strategy, boolean hold, Optional<StrategyTrial> trial, String signal, StrategySpec spec, StrategySpec defaults,
              PastOfSecurity past, StrategyReview review, String gap) {
        boolean checked = review != null && review.complete() && past != null;
        zone = past == null || past.calendar() == null ? ZoneId.systemDefault() : past.calendar().zone();
        selling = strategy != null && strategy.kind() == StrategyDefinition.Kind.EXIT;
        name.setText(hold ? HOLD_NAME : strategy == null ? "" : strategy.name());
        name.setTooltip(strategy == null || strategy.code().isBlank() ? null : new Tooltip(strategy.code()));
        sentence.setText(hold ? HOLD_SUMMARY : strategy == null ? "" : strategy.summary());
        figures.setVisible(!selling);
        figures.setManaged(!selling);
        entriesTab.setText(selling ? "Verkaufssignale" : "Käufe");
        columns.show(bought, !selling);
        columns.show(buyPrice, !selling);
        // The other rules buy for the same reason every time, and the sentence above the picture names it.
        columns.show(whyBought, !selling && strategy != null && CatalogStrategyIds.onPatterns(strategy.id()));
        columns.show(gain, !selling);
        why.setText(selling ? "Warum" : "Warum verkauft");
        sold.setText(selling ? "Signal vom" : "Verkauft");
        sellPrice.setText(selling ? "Kurs" : "Verkaufskurs");
        List<Candle> candles = past == null ? List.of() : past.daily().candles();
        chart.placeholder(candles.isEmpty() ? gap : "");
        int first = checked ? firstShown(candles, review.from().atStartOfDay(zone).toInstant()) : 0;
        // Selling rules speak often: in the picture of a year their marks can still be told apart.
        chart.show(candles, selling ? Math.max(first, candles.size() - SELLS_SHOWN) : first, zone);
        List<ReviewTrade> trades = !checked ? List.of() : hold ? List.of(holding(review, candles)) : trial.map(StrategyTrial::trades).orElse(List.of());
        List<StrategySignal> sells = checked && selling ? review.sells().getOrDefault(strategy.id(), List.of()) : List.of();
        picking = true;
        try {
            chart.purchases(trades);
            chart.signals(marks(trial, sells));
            List<Entry> rows = new ArrayList<>();
            for (int i = trades.size() - 1; i >= 0; i--) rows.add(new Entry(trades.get(i), null));
            for (int i = sells.size() - 1; i >= 0; i--) rows.add(new Entry(null, sells.get(i)));
            entries.getItems().setAll(rows);
        } finally {
            picking = false;
        }
        entries.setPlaceholder(new Label(past == null || review == null ? "" : selling ? sellerNote(strategy) : "Kein Kauf in dieser Zeit."));
        figures(hold, trial.orElse(null), checked ? review : null);
        judgement.setText(checked && !hold ? trial.map(made -> StrategyWords.judgement(made, review)).orElse("") : "");
        judgement.setTooltip(checked && !judgement.getText().isEmpty() ? PlanPriceField.tip(StrategyWords.provenMeans(review)) : null);
        judgement.setVisible(!judgement.getText().isEmpty());
        judgement.setManaged(judgement.isVisible());
        judged.setVisible(judgement.isVisible());
        judged.setManaged(judgement.isVisible());
        String outcome = summary(strategy, hold, trial.orElse(null), checked ? review : null, past);
        summary.setText(Ui.unitsKept(signal.isBlank() || outcome.isBlank() ? signal + outcome : signal + "\n" + outcome));
        summary.setVisible(!summary.getText().isBlank());
        summary.setManaged(summary.isVisible());
        if (strategy != null) rule.show(strategy, spec, defaults, trial.map(StrategyTrial::sellRule).orElse(""));
        // Holding has no rule, and a selling rule can only be asked step by step with a position.
        List<Tab> offered = hold || strategy == null ? List.of(entriesTab) : selling || spec == null ? List.of(entriesTab, ruleTab)
                : List.of(entriesTab, ruleTab, exactTab);
        if (!tabs.getTabs().equals(offered)) {
            Tab open = tabs.getSelectionModel().getSelectedItem();
            tabs.getTabs().setAll(offered);
            tabs.getSelectionModel().select(offered.contains(open) ? open : entriesTab);
        }
        if (tabs.getSelectionModel().getSelectedItem() == exactTab) exact.check();
    }

    /** Selling rules that only work on a position have no past of their own. */
    private static String sellerNote(StrategyDefinition strategy) {
        return CatalogStrategyIds.entryOf(strategy.id()).isPresent()
                ? "Kein Verkaufssignal in dieser Zeit." : "Rechnet mit deinem Kaufkurs und meldet sich, sobald sie im Handelsplan steht.";
    }

    private static int firstShown(List<Candle> candles, Instant from) {
        int first = 0;
        while (first < candles.size() - 1 && candles.get(first).time().isBefore(from)) first++;
        return first;
    }

    private static ReviewTrade holding(StrategyReview review, List<Candle> candles) {
        Candle first = candles.get(firstShown(candles, review.from().atStartOfDay(ZoneId.of("UTC")).toInstant())), last = candles.get(candles.size() - 1);
        return new ReviewTrade(first.time(), first.time(), first.open(), null, last.close(), review.hold(), "", "");
    }

    private static List<CandleChart.SignalMark> marks(Optional<StrategyTrial> trial, List<StrategySignal> sells) {
        List<CandleChart.SignalMark> marks = new ArrayList<>();
        trial.filter(value -> value.state() == StrategyTrial.State.BUY && value.since() != null)
                .ifPresent(value -> marks.add(new CandleChart.SignalMark(value.since(), value.price(), true, value.strategy().name())));
        for (StrategySignal sell : sells) marks.add(new CandleChart.SignalMark(sell.confirmedAt(), sell.referencePrice(), false, "Verkaufssignal"));
        return marks;
    }

    private void figures(boolean holding, StrategyTrial trial, StrategyReview review) {
        String costs = review == null ? "" : review.costs().basis();
        String when = review == null ? "" : " in " + StrategyWords.period(review);
        hold.meaning(HOLD_NAME);
        if (review == null || !holding && (trial == null || !trial.checked())) {
            result.show("", "");
            won.show("", "");
        } else if (holding) {
            result.show(TradingText.signedPercent(review.hold()), "Ein Kauf am ersten Tag, ein Verkauf am letzten. " + costs, review.hold());
            won.show("", "");
        } else {
            result.show(TradingText.signedPercent(trial.result()), "Was aus dem Einsatz geworden wäre, nach Kosten. " + costs, trial.result());
            won.show(StrategyWords.won(trial), "Beendete Käufe, die nach Kosten im Plus lagen.");
        }
        result.meaning("Ergebnis" + when);
        hold.show(review == null ? "" : TradingText.signedPercent(review.hold()), "Am ersten Tag gekauft und behalten, nach denselben Kosten. Dividenden sind bei beiden nicht dabei.",
                review == null ? 0 : review.hold());
    }

    private static String summary(StrategyDefinition strategy, boolean hold, StrategyTrial trial, StrategyReview review, PastOfSecurity past) {
        if (hold) return review == null ? "" : "Größter Rückschlag unterwegs " + TradingText.wholePercent(review.holdSetback()) + ".";
        if (strategy == null || strategy.kind() == StrategyDefinition.Kind.EXIT) return "";
        if (trial == null) return "";
        return review == null ? trial.note() : StrategyWords.summary(trial, review, TypicalTrade.of(trial, past.daily().closedCandles()));
    }

    /**
     * What came of the signal at all measured shares; empty when nothing is measured.
     *
     * @param more the whole statement for the tooltip
     * @param open shows the figures behind the sentence, at the place of the sentence
     */
    void evidence(String text, String more, Consumer<Node> open) {
        measured.setText(Ui.unitsKept(text));
        measuredTip.setText(more);
        measured.setOnAction(action -> {
            measured.setVisited(false);
            if (open != null) open.accept(measured);
        });
        measured.setVisible(!text.isEmpty());
        measured.setManaged(!text.isEmpty());
    }

    /** @param reason why it is not possible at the moment; empty when it is */
    void planAction(String tooltip, String reason) {
        toPlan.setDisable(!reason.isEmpty());
        toPlanTip.setText(reason.isEmpty() ? tooltip : reason);
    }

    SignalChart chart() {
        return chart;
    }

    @Override public void close() {
        chart.close();
        exact.close();
    }
}
