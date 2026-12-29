package demo.ui.fx.present;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.PatternLayer;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The patterns a chart has recognised, for an advisor to name and to show: the chart moves to the pattern and
 * draws its lines, as it does for the mouse. Which patterns the chart looks for and whether the user hid them is
 * left alone, so a chart with hidden patterns has none to show.
 */
public final class ChartPresentation implements Presentable {
    /** So many of the newest candlestick patterns are listed; a day of minutes has hundreds. */
    private static final int CANDLE_PATTERNS = 25;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.GERMANY)
            .withZone(ZoneId.systemDefault());

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY).withZone(ZoneId.systemDefault());

    private final HistoricalChartView view;
    private final java.util.function.Supplier<List<Choice>> choices;

    /** @param choices the chart's range, interval and style, which its window sets through the workspace */
    public ChartPresentation(HistoricalChartView view, java.util.function.Supplier<List<Choice>> choices) {
        this.view = view;
        this.choices = choices;
    }

    /** The chart this presents, for the tools that draw into it. */
    public HistoricalChartView view() {
        return view;
    }

    @Override public List<Choice> choices() {
        return choices.get();
    }

    @Override public String heading() {
        return "Erkannte Muster im Chart";
    }

    @Override public boolean loading() {
        return view.chart().candles().isEmpty();
    }

    @Override public List<Item> items() {
        CandleChart chart = view.chart();
        List<Candle> candles = chart.candles();
        List<PatternMatch> formations = new ArrayList<>();
        List<PatternMatch> marks = new ArrayList<>();
        for (PatternMatch match : chart.patterns()) {
            if (match.endIndex() >= candles.size()) continue;
            (match.kind().category() == PatternCategory.CANDLE ? marks : formations).add(match);
        }
        // What is still open or confirmed first, the newest first within that.
        formations.sort(Comparator.comparing((PatternMatch match) -> !match.alive())
                .thenComparing(Comparator.comparingInt(PatternMatch::endIndex).reversed()));
        marks.sort(Comparator.comparing((PatternMatch match) -> match.kind().frequent())
                .thenComparing(Comparator.comparingInt(PatternMatch::endIndex).reversed()));
        List<Item> items = new ArrayList<>();
        for (PatternMatch match : formations) items.add(new Item(PatternLayer.id(match), describe(match, candles)));
        for (PatternMatch match : marks.subList(0, Math.min(CANDLE_PATTERNS, marks.size()))) {
            items.add(new Item(PatternLayer.id(match), describe(match, candles)));
        }
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        CandleChart chart = view.chart();
        Optional<PatternMatch> match = chart.patternLayer(id);
        if (match.isEmpty()) return Optional.empty();
        chart.presentPattern(match.get());
        // The pattern is looked up anew every frame: the same shape found again in newer candles keeps its name.
        return Optional.of(new Spot(chart, () -> chart.patternLayer(id).map(chart::patternArea).orElse(null)));
    }

    @Override public void release() {
        view.chart().presentPattern(null);
    }

    /** A pattern in words, with its span and values, as an advisor reads it. */
    public static String describe(PatternMatch match, List<Candle> candles) {
        StringBuilder text = new StringBuilder(match.kind().label());
        if (!match.kind().englishName().isBlank() && !match.kind().englishName().equalsIgnoreCase(match.kind().label())) {
            text.append(" (").append(match.kind().englishName()).append(')');
        }
        if (match.kind().category() == PatternCategory.CANDLE) text.append(" · Kerzenmuster");
        else if (match.kind() != PatternKind.AUTO_TREND) text.append(" · ").append(match.status().label());
        OptionalInt score = PatternQuality.score(match);
        if (score.isPresent()) text.append(" · ").append(score.getAsInt()).append("% Übereinstimmung mit der Lehrbuchform");
        text.append(" · ").append(match.direction().label());
        // Candles of a day or more are named by their day alone.
        DateTimeFormatter time = candles.size() > 1 && java.time.Duration.between(candles.get(0).time(), candles.get(1).time()).toHours() >= 20
                ? DAY : TIME;
        text.append(" · ").append(time.format(candles.get(Math.max(0, match.startIndex())).time()));
        if (match.endIndex() > match.startIndex()) text.append(" bis ").append(time.format(candles.get(match.endIndex()).time()));
        if (!match.note().isBlank()) text.append(" · ").append(match.note());
        List<String> points = new ArrayList<>();
        // Named points always; the unnamed turning points only while they are few, a cup has a dozen.
        boolean few = match.points().size() <= 6;
        for (PatternMatch.Point point : match.points()) {
            if (point.label().isBlank() && !few) continue;
            points.add((point.label().isBlank() ? "Wendepunkt" : point.label()) + " " + price(point.price()));
        }
        if (!points.isEmpty()) text.append(" · ").append(String.join(", ", points));
        for (PatternMatch.Line line : match.lines()) {
            if (line.role() == PatternMatch.LineRole.TRIGGER) {
                text.append(" · Auslöselinie bei ").append(price(line.at(Math.min(candles.size() - 1, Math.max(match.endIndex(), match.resolvedIndex())))));
                break;
            }
        }
        return text.toString();
    }

    private static String price(double value) {
        return String.format(Locale.GERMANY, Math.abs(value) >= 1000 ? "%,.1f" : "%,.2f", value);
    }
}
