package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.research.screener.Condition;
import com.aresstack.aitrader.analysis.research.screener.Condition.Comparison;
import com.aresstack.aitrader.analysis.research.screener.Condition.InSector;
import com.aresstack.aitrader.analysis.research.screener.Condition.PatternSeen;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.Operand;
import com.aresstack.aitrader.analysis.research.screener.SearchRun;
import com.aresstack.aitrader.analysis.research.screener.SearchRun.Check;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One share of a market looked at closely, beside the list or the picture it was picked from: its chart, what a search asked
 * with this share's numbers, and the usual figures. The same in every window about whole markets.
 */
public final class StockDetail extends VBox implements AutoCloseable {
    private final PanelKind from;
    private final Label name = new Label();
    private final Label about = new Label();
    private final ChoiceMenu<StockChart.Range> range = new ChoiceMenu<>("Zeitraum des Charts");
    private final IconButton large = new IconButton(Icons.CANDLES, "Großen Chart öffnen");
    private final IconButton more = new IconButton(Icons.MORE, "Was mit der Aktie möglich ist");
    private final StockChart chart;
    private final GridPane asked = new GridPane();
    private final Facts facts = new Facts();
    private final Label against, size, earnings, dividend, high, low, report;
    private MarketFacts market;
    private StockFacts shown;
    private List<Condition> asking;
    private Consumer<StockFacts> onOpened = stock -> { };

    /**
     * @param from     the window it is part of
     * @param prefix   begins the ids of its nodes, e.g. "hit" for "hit-chart"
     * @param memory   keeps the period of the chart; null keeps none
     * @param compared shown above the figures, e.g. the share beside its sector; null for nothing
     */
    public StockDetail(DesktopContext context, PanelKind from, String prefix, ViewMemory memory, Node compared) {
        this.from = from;
        chart = new StockChart(prefix + "-chart");
        getStyleClass().add("hit-detail");
        name.getStyleClass().add("hit-heading");
        name.setMinWidth(0);
        about.getStyleClass().add("caption");
        about.setMinWidth(0);
        VBox title = new VBox(0, name, about);
        title.setMinWidth(0);
        HBox.setHgrow(title, Priority.ALWAYS);
        for (StockChart.Range one : StockChart.Range.values()) range.add(one, one.label());
        range.setId(prefix + "-range");
        StockChart.Range kept = StockChart.Range.of(memory == null ? "" : memory.get("range").orElse(""));
        range.setWanted(kept);
        chart.range(kept);
        range.setOnChosen(chosen -> {
            chart.range(chosen);
            if (memory != null) memory.put("range", chosen.name());
        });
        large.setId(prefix + "-open");
        large.setOnAction(event -> opened());
        more.setId(prefix + "-more");
        more.setOnAction(event -> menu(context));
        HBox head = new HBox(4, title, large, more);
        chart.tools(range);
        head.setAlignment(Pos.CENTER_LEFT);
        chart.chart().setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) opened();
        });
        VBox.setVgrow(chart, Priority.ALWAYS);
        chart.setMinHeight(130);
        chart.setPrefHeight(240);

        // Beside a comparison with the very groups of the window another one would only confuse.
        against = compared == null ? facts.add("Heute zur Branche") : new Label();
        size = facts.add("Börsenwert");
        earnings = facts.add("KGV");
        dividend = facts.add("Dividendenrendite");
        high = facts.add("Zum Jahreshoch");
        low = facts.add("Zum Jahrestief");
        report = facts.add("Quartalszahlen");
        asked.setHgap(8);
        asked.setVgap(3);
        VBox text = new VBox(8, asked, facts);
        if (compared != null) text.getChildren().add(1, compared);
        text.setPadding(new Insets(0, 2, 2, 0));
        ScrollPane below = new ScrollPane(text);
        below.getStyleClass().add("hit-text");
        below.setFitToWidth(true);
        below.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        below.setMinHeight(54);
        // The chart gets what the lines below do not need.
        text.heightProperty().addListener((observable, before, height) -> below.setPrefHeight(height.doubleValue() + 4));
        setSpacing(6);
        setPadding(new Insets(6, 8, 6, 8));
        setMinWidth(220);
        getChildren().addAll(head, chart, below);
        clear();
    }

    private void opened() {
        if (shown != null) onOpened.accept(shown);
    }

    /** The user wants the share's large chart. */
    public void onOpened(Consumer<StockFacts> listener) {
        onOpened = listener;
    }

    private void menu(DesktopContext context) {
        if (shown == null || context == null || context.research() == null) return;
        var at = more.localToScreen(0, more.getHeight() + 2);
        InstrumentActions.show(context.research(), StockInstruments.target(shown, from, more), at.getX(), at.getY());
    }

    public StockChart chart() {
        return chart;
    }

    /** The state of the market the figures are from; null while there is none. */
    public MarketFacts market() {
        return market;
    }

    /** The share that is shown; null while there is none. */
    public StockFacts shown() {
        return shown;
    }

    public void clear() {
        market = null;
        shown = null;
        name.setText("");
        about.setText("");
        chart.show(null);
        asked.getChildren().clear();
        for (Label value : List.of(against, size, earnings, dividend, high, low, report)) value.setText("–");
        large.setDisable(true);
        more.setDisable(true);
    }

    /** @param search the questions answered with this share's numbers; null for none */
    public void show(MarketFacts facts, StockFacts stock, StockSearch search) {
        market = facts;
        shown = stock;
        large.setDisable(false);
        more.setDisable(false);
        name.setText(stock.name());
        name.setTooltip(new Tooltip(stock.name()));
        about.setText(Stream.of(stock.symbol(), stock.industry().isEmpty() ? stock.sector().map(Sector::label).orElse("") : stock.industry())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" · ")));
        chart.show(stock);
        asking = null;
        ask(search);
        against.setText(value(Measure.AGAINST_SECTOR));
        size.setText(value(Measure.MARKET_CAP));
        earnings.setText(value(Measure.PE));
        dividend.setText(value(Measure.DIVIDEND_YIELD));
        high.setText(value(Measure.FROM_YEAR_HIGH));
        low.setText(value(Measure.FROM_YEAR_LOW));
        report.setText(facts.reports(stock).map(day -> BriefingText.until(day, facts.today())).orElse("–"));
        report.setTooltip(facts.reports(stock).map(day -> new Tooltip(BriefingText.day(day, facts.today()))).orElse(null));
        this.facts.requestLayout();
    }

    /** The same share looked at with these questions. */
    void ask(StockSearch search) {
        if (shown == null) return;
        List<Condition> questions = search == null ? List.of() : search.conditions();
        if (questions.equals(asking)) return;
        asking = questions;
        List<Check> checks = search == null ? List.of() : SearchRun.check(search, market, shown, 0);
        chart.mark(checks.stream().map(Check::pattern).filter(Objects::nonNull).distinct().toList());
        asked.setVisible(!checks.isEmpty());
        asked.setManaged(!checks.isEmpty());
        ask(checks, shown);
    }

    private String value(Measure measure) {
        double value = market.value(shown, measure, 0);
        return Double.isNaN(value) ? "–" : ConditionText.value(measure, value, shown.currency());
    }

    /** One line for each condition: met or not, what was asked, and this share's number. */
    private void ask(List<Check> checks, StockFacts stock) {
        asked.getChildren().clear();
        int row = 0;
        for (Check check : checks) {
            Label mark = new Label(switch (check.verdict()) {
                case PASS -> "✓";
                case FAIL -> "–";
                case UNKNOWN -> "?";
            });
            mark.getStyleClass().add(check.verdict() == SearchRun.Verdict.PASS ? "hit-met" : "hit-missed");
            mark.setMinWidth(12);
            mark.setTooltip(new Tooltip(switch (check.verdict()) {
                case PASS -> "Erfüllt";
                case FAIL -> "Nicht erfüllt";
                case UNKNOWN -> "Zu dieser Aktie nicht bekannt";
            }));
            Label text = new Label(ConditionText.describe(check.condition()));
            text.setWrapText(true);
            text.setMinHeight(Region.USE_PREF_SIZE);
            GridPane.setHgrow(text, Priority.ALWAYS);
            Label now = new Label(now(check, stock));
            now.getStyleClass().add("hit-now");
            now.setMinWidth(Region.USE_PREF_SIZE);
            asked.addRow(row++, mark, text, now);
            GridPane.setValignment(mark, javafx.geometry.VPos.TOP);
            GridPane.setValignment(now, javafx.geometry.VPos.TOP);
            GridPane.setHalignment(now, javafx.geometry.HPos.RIGHT);
        }
    }

    private static String now(Check check, StockFacts stock) {
        Condition condition = check.condition();
        return switch (condition) {
            case Comparison one -> one.right() instanceof Operand.OfIndicator && check.target() > 0 && check.value() > 0
                    && !(one.left() instanceof Operand.OfIndicator left && left.spec().type().placement() == IndicatorPlacement.PANE)
                    ? BriefingText.signed((check.value() / check.target() - 1) * 100)
                    : ConditionText.value(one.left(), check.value(), stock.currency());
            case PatternSeen ignored -> check.pattern() == null ? "" : check.pattern().kind().label();
            case InSector ignored -> stock.sector().map(Sector::label).orElse("");
        };
    }

    /** What stands in the text below the chart, for tests and for the advisor's picture. */
    List<String> asked() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i + 2 < asked.getChildren().size(); i += 3) {
            lines.add(((Label) asked.getChildren().get(i)).getText() + " " + ((Label) asked.getChildren().get(i + 1)).getText() + ": "
                    + ((Label) asked.getChildren().get(i + 2)).getText());
        }
        return lines;
    }

    public List<PatternMatch> patterns() {
        return chart.chart().patterns();
    }

    @Override public void close() {
        chart.close();
    }
}
