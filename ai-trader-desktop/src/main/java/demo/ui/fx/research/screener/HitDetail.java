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
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.IconButton;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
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

/** The selected hit: its chart, what the search asked with this share's numbers, and the usual figures. */
final class HitDetail extends VBox implements AutoCloseable {
    private final Label name = new Label();
    private final Label about = new Label();
    private final ChoiceMenu<StockChart.Range> range = new ChoiceMenu<>("Zeitraum des Charts");
    private final IconButton large = new IconButton(Icons.CANDLES, "Großen Chart öffnen");
    private final IconButton more = new IconButton(Icons.MORE, "Was mit der Aktie möglich ist");
    private final StockChart chart = new StockChart("hit-chart");
    private final GridPane asked = new GridPane();
    private final Facts facts = new Facts();
    private final Label against = facts.add("Heute zur Branche"), size = facts.add("Börsenwert"), earnings = facts.add("KGV"), dividend = facts.add("Dividendenrendite"),
            high = facts.add("Zum Jahreshoch"), low = facts.add("Zum Jahrestief"), report = facts.add("Quartalszahlen");
    private HitTable.Row shown;
    private List<Condition> asking;
    private Consumer<StockFacts> onOpened = stock -> { };
    private Consumer<StockFacts> onMore = stock -> { };

    HitDetail() {
        getStyleClass().add("hit-detail");
        name.getStyleClass().add("hit-heading");
        name.setMinWidth(0);
        about.getStyleClass().add("caption");
        about.setMinWidth(0);
        VBox title = new VBox(0, name, about);
        title.setMinWidth(0);
        HBox.setHgrow(title, Priority.ALWAYS);
        for (StockChart.Range one : StockChart.Range.values()) range.add(one, one.label());
        range.setId("hit-range");
        large.setId("hit-open");
        large.setOnAction(event -> opened());
        more.setId("hit-more");
        more.setOnAction(event -> {
            if (shown != null) onMore.accept(shown.stock());
        });
        HBox head = new HBox(4, title, large, more);
        chart.tools(range);
        head.setAlignment(Pos.CENTER_LEFT);
        chart.chart().setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) opened();
        });
        VBox.setVgrow(chart, Priority.ALWAYS);
        chart.setMinHeight(130);
        chart.setPrefHeight(240);

        asked.setHgap(8);
        asked.setVgap(3);
        VBox text = new VBox(8, asked, facts);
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
        if (shown != null) onOpened.accept(shown.stock());
    }

    void onOpened(Consumer<StockFacts> listener) {
        onOpened = listener;
    }

    void onMore(Consumer<StockFacts> listener) {
        onMore = listener;
    }

    ChoiceMenu<StockChart.Range> range() {
        return range;
    }

    IconButton more() {
        return more;
    }

    StockChart chart() {
        return chart;
    }

    HitTable.Row shown() {
        return shown;
    }

    void clear() {
        shown = null;
        name.setText("");
        about.setText("");
        chart.show(null);
        asked.getChildren().clear();
        for (Label value : List.of(against, size, earnings, dividend, high, low, report)) value.setText("–");
        large.setDisable(true);
        more.setDisable(true);
    }

    void show(HitTable.Row row, StockSearch search) {
        shown = row;
        StockFacts stock = row.stock();
        MarketFacts market = row.market();
        large.setDisable(false);
        more.setDisable(false);
        name.setText(stock.name());
        name.setTooltip(new Tooltip(stock.name()));
        about.setText(Stream.of(stock.symbol(), stock.industry().isEmpty() ? stock.sector().map(Sector::label).orElse("") : stock.industry())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" · ")));
        chart.show(stock);
        asking = null;
        ask(search);
        against.setText(value(market, stock, Measure.AGAINST_SECTOR));
        size.setText(value(market, stock, Measure.MARKET_CAP));
        earnings.setText(value(market, stock, Measure.PE));
        dividend.setText(value(market, stock, Measure.DIVIDEND_YIELD));
        high.setText(value(market, stock, Measure.FROM_YEAR_HIGH));
        low.setText(value(market, stock, Measure.FROM_YEAR_LOW));
        report.setText(market.reports(stock).map(day -> BriefingText.until(day, market.today())).orElse("–"));
        report.setTooltip(market.reports(stock).map(day -> new Tooltip(BriefingText.day(day, market.today()))).orElse(null));
        facts.requestLayout();
    }

    /** The same share looked at with these questions. */
    void ask(StockSearch search) {
        if (shown == null || search.conditions().equals(asking)) return;
        asking = search.conditions();
        List<Check> checks = SearchRun.check(search, shown.market(), shown.stock(), 0);
        chart.mark(checks.stream().map(Check::pattern).filter(Objects::nonNull).distinct().toList());
        ask(checks, shown.stock());
    }

    private static String value(MarketFacts market, StockFacts stock, Measure measure) {
        double value = market.value(stock, measure, 0);
        return Double.isNaN(value) ? "–" : ConditionText.value(measure, value, stock.currency());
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

    List<PatternMatch> patterns() {
        return chart.chart().patterns();
    }

    @Override public void close() {
        chart.close();
    }
}
