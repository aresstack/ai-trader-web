package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.PatternLayer;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The stored days of one share as a small chart with its 50 and 200 day lines: beside the hits of a search and wherever else
 * a share of a whole market is looked at. It asks nobody for anything, so it is there at once.
 */
public final class StockChart extends VBox implements AutoCloseable {
    /** How far back the chart looks. */
    public enum Range {
        MONTH("1 Monat", 21), QUARTER("3 Monate", 63), HALF("6 Monate", 126), YEAR("1 Jahr", 252), TWO_YEARS("2 Jahre", 504);

        private final String label;
        private final int days;

        Range(String label, int days) {
            this.label = label;
            this.days = days;
        }

        public String label() {
            return label;
        }

        /** How many trading days. */
        public int days() {
            return days;
        }

        public static Range of(String name) {
            for (Range range : values()) if (range.name().equals(name)) return range;
            return HALF;
        }
    }

    private static final IndicatorSpec SHORT = IndicatorSpec.of(IndicatorType.SMA).with("period", 50);
    private static final IndicatorSpec LONG = IndicatorSpec.of(IndicatorType.SMA).with("period", 200);

    private final CandleChart chart = new CandleChart();
    private final HBox names = new HBox(10);
    private final HBox line = new HBox(6, names);
    private final Label readout = new Label();
    private final Map<IndicatorSpec, Label> labels = new LinkedHashMap<>();
    private final Map<IndicatorSpec, Line> strokes = new LinkedHashMap<>();
    private final Subscription theme;
    private Range range = Range.HALF;
    private StockFacts shown;
    private List<Candle> candles = List.of();

    public StockChart(String id) {
        setId(id);
        chart.setId(id + "-canvas");
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setShowVolume(false);
        chart.setNamesOutside(true);
        chart.setPatternFilter(PatternLayer.Filter.ALL);
        // The day under the pointer is named in the line above, in place of the names of the lines.
        chart.setOnReadout(now -> {
            String day = chart.isHover() ? now.candle() : "";
            if (day.equals(readout.getText())) return;
            readout.setText(day);
            name();
        });
        chart.setMinSize(120, 90);
        readout.getStyleClass().add("caption");
        readout.setMinWidth(0);
        readout.setVisible(false);
        readout.setManaged(false);
        names.setAlignment(Pos.CENTER_LEFT);
        names.setMinWidth(0);
        HBox.setHgrow(names, Priority.ALWAYS);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(16);
        line.getStyleClass().add("stock-chart-names");
        for (IndicatorSpec spec : List.of(SHORT, LONG)) {
            Line stroke = new Line(0, 0, 14, 0);
            stroke.setStrokeWidth(1.6);
            Label name = new Label(spec.intValue("period") + " Tage", stroke);
            name.getStyleClass().add("caption");
            name.setTooltip(new Tooltip(spec.intValue("period") + "-Tage-Linie: der Durchschnitt der Schlusskurse der letzten " + spec.intValue("period") + " Handelstage"));
            name.setGraphicTextGap(5);
            labels.put(spec, name);
            strokes.put(spec, stroke);
            names.getChildren().add(name);
        }
        names.getChildren().add(readout);
        VBox.setVgrow(chart, Priority.ALWAYS);
        getChildren().addAll(line, chart);
        setMinSize(0, 0);
        dress();
        theme = ThemeManager.get().onChange(changed -> dress());
    }

    /** Puts controls of the chart at the right end of the line above it. */
    public void tools(Node... controls) {
        line.getChildren().setAll(names);
        line.getChildren().addAll(controls);
    }

    /** Names the lines, or the day the pointer is at. */
    private void name() {
        boolean day = !readout.getText().isBlank();
        readout.setVisible(day);
        readout.setManaged(day);
        labels.forEach((spec, label) -> {
            boolean named = !day && candles.size() > spec.intValue("period");
            label.setVisible(named);
            label.setManaged(named);
        });
    }

    private void dress() {
        boolean dark = ThemeManager.get().dark();
        chart.setDark(dark);
        Map<IndicatorSpec, Color> colours = Map.of(SHORT, Color.web(dark ? "#5b9dff" : "#2979ff"), LONG, Color.web(dark ? "#e5a43a" : "#c97700"));
        chart.setIndicatorColours(colours);
        strokes.forEach((spec, stroke) -> stroke.setStroke(colours.get(spec)));
    }

    /** Shows a share; the same share with newer days keeps the part that is in view. */
    public void show(StockFacts stock) {
        if (stock == shown) return;
        boolean same = shown != null && stock != null && shown.isin().equals(stock.isin());
        shown = stock;
        candles = stock == null ? List.of() : stock.candles();
        chart.setPatterns(List.of());
        if (!same) chart.setCandles(List.of());
        chart.setCandles(candles);
        chart.setIndicators(candles.isEmpty() ? List.of() : new Ta4jIndicatorEngine().computeAll(List.of(SHORT, LONG), candles));
        name();
        if (!same) look();
    }

    public StockFacts shown() {
        return shown;
    }

    /** Draws the patterns a search found; their places count from the oldest known day. */
    public void mark(List<PatternMatch> found) {
        chart.setPatterns(found);
    }

    public Range range() {
        return range;
    }

    public void range(Range wanted) {
        range = wanted;
        look();
    }

    private void look() {
        if (candles.isEmpty()) return;
        int days = Math.min(range.days, candles.size());
        chart.showWindow(candles.size() - days, days + Math.max(1, days / 30));
    }

    public CandleChart chart() {
        return chart;
    }

    /** What to show while there is no share to show. */
    public void placeholder(String text) {
        chart.setPlaceholder(text);
    }

    @Override public void close() {
        theme.close();
    }
}
