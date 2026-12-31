package demo.ui.fx.present;

import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.application.chart.ChartEvents;
import com.aresstack.aitrader.application.chart.ChartEvents.Event;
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
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Where the security in a chart is heading, the patterns the chart has recognised, what happened to the security and what is
 * drawn into it, for an advisor to name and to show: the chart moves to the pattern and draws its lines, as it does for the mouse. Which patterns the chart
 * looks for and whether the user hid them is left alone, so a chart with hidden patterns has none to show; the same
 * holds for the kinds of events at its time axis.
 */
public final class ChartPresentation implements Presentable {
    /** So many of the newest candlestick patterns are listed; a day of minutes has hundreds. */
    private static final int CANDLE_PATTERNS = 25;
    /** So many of the latest events at the time axis are listed. */
    private static final int EVENTS = 25;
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
        return "Trend, Zeichnungen, erkannte Muster und Ereignisse im Chart";
    }

    @Override public boolean loading() {
        return view.chart().candles().isEmpty();
    }

    @Override public List<Item> items() {
        return listed(false);
    }

    /** Every pattern, also the candlestick patterns the short list leaves out; a search and an id look here. */
    @Override public List<Item> all() {
        return listed(true);
    }

    /**
     * What was drawn, then the patterns in the order an advisor reads them: formations, what is still open or confirmed first; then
     * the candlestick patterns, those that glow for a highlight first (the user or an advisor marked them),
     * then the rare ones before the frequent ones, the newest first. The short list ends after some of them.
     */
    private List<Item> listed(boolean everything) {
        CandleChart chart = view.chart();
        List<Candle> candles = chart.candles();
        Map<String, String> glowing = glowing();
        List<PatternMatch> formations = new ArrayList<>();
        List<PatternMatch> marks = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (PatternMatch match : patterns()) {
            if (match.endIndex() >= candles.size() || !seen.add(PatternLayer.id(match))) continue;
            (match.kind().category() == PatternCategory.CANDLE ? marks : formations).add(match);
        }
        formations.sort(Comparator.comparing((PatternMatch match) -> !match.alive())
                .thenComparing(Comparator.comparingInt(PatternMatch::endIndex).reversed()));
        marks.sort(Comparator.comparing((PatternMatch match) -> !glowing.containsKey(PatternLayer.id(match)))
                .thenComparing(match -> match.kind().frequent())
                .thenComparing(Comparator.comparingInt(PatternMatch::endIndex).reversed()));
        int most = CANDLE_PATTERNS;
        if (!everything) {
            // Whatever glows is listed, however many; it is what the conversation is about.
            most = Math.max(most, (int) marks.stream().filter(match -> glowing.containsKey(PatternLayer.id(match))).count());
        }
        List<Item> items = new ArrayList<>(view.trend().named());
        // Someone drew them, so they are spoken about; behind many patterns and events the list would end before them.
        for (Drawing drawing : view.drawings().drawings()) {
            String words = drawing.attribute("text");
            items.add(new Item(drawing.id(), "Zeichnung · " + view.drawings().tools().find(drawing.tool()).map(DrawingTool::label).orElse(drawing.tool())
                    + (words.isEmpty() ? "" : " · „" + words + "“") + ChanceRiskTool.levels(drawing).map(levels -> " · Einstieg " + price(levels.entry())
                    + ", Stopp " + price(levels.stop()) + ", Ziel " + price(levels.target())).orElse("")));
        }
        for (PatternMatch match : formations) items.add(item(match, candles, glowing));
        for (PatternMatch match : everything ? marks : marks.subList(0, Math.min(most, marks.size()))) {
            items.add(item(match, candles, glowing));
        }
        List<Event> events = events();
        for (Event event : events.reversed().subList(0, everything ? events.size() : Math.min(EVENTS, events.size()))) {
            items.add(new Item(id(event), event.kind().label() + " · " + chart.describe(event)));
        }
        return items;
    }

    /** What the marks at the time axis stand for, earliest first. */
    private List<Event> events() {
        return view.chart().eventMarks().stream().flatMap(mark -> mark.events().stream()).map(ChartEvents.Shown::event)
                .sorted(Comparator.comparing(Event::at)).toList();
    }

    /** The name an advisor uses for an event of the chart. */
    public static String id(Event event) {
        return "ereignis:" + event.id();
    }

    private static Item item(PatternMatch match, List<Candle> candles, Map<String, String> glowing) {
        String id = PatternLayer.id(match);
        String glow = glowing.get(id);
        return new Item(id, describe(match, candles) + (glow == null ? "" : " · leuchtet " + glow));
    }

    /** What the chart shows of patterns and what glows for a highlight, which need not be shown otherwise. */
    private List<PatternMatch> patterns() {
        CandleChart chart = view.chart();
        List<PatternMatch> found = new ArrayList<>(chart.patterns());
        for (demo.ui.fx.chart.GlowLayer.Highlight highlight : chart.glow().highlights()) found.addAll(chart.glow().matches(highlight));
        return found;
    }

    /** Pattern id to the colour and name of the highlight it glows for, e.g. "Türkis (Hervorhebung h1 „Doji“)". */
    private Map<String, String> glowing() {
        Map<String, String> glowing = new java.util.HashMap<>();
        CandleChart chart = view.chart();
        for (demo.ui.fx.chart.GlowLayer.Highlight highlight : chart.glow().highlights()) {
            for (PatternMatch match : chart.glow().matches(highlight)) {
                glowing.putIfAbsent(PatternLayer.id(match), highlight.colour() + " (Hervorhebung " + highlight.id() + " „" + highlight.label() + "“)");
            }
        }
        return glowing;
    }

    private Optional<PatternMatch> byId(String id) {
        return patterns().stream().filter(match -> PatternLayer.id(match).equals(id)).findFirst();
    }

    @Override public Optional<Spot> show(String id) {
        CandleChart chart = view.chart();
        Optional<Event> event = events().stream().filter(known -> id(known).equals(id)).findFirst();
        if (event.isPresent()) {
            chart.presentEvent(event.get().id());
            return Optional.of(new Spot(chart, () -> chart.eventMark(event.get().id())));
        }
        Optional<Spot> trend = view.trend().spot(id, view.lookup("#chart-settings"));
        if (trend.isPresent()) return trend;
        if (view.drawings().drawings().stream().anyMatch(drawing -> drawing.id().equals(id))) {
            chart.presentDrawing(id);
            return Optional.of(new Spot(chart, () -> chart.drawingArea(id)));
        }
        Optional<PatternMatch> match = byId(id);
        if (match.isEmpty()) return Optional.empty();
        chart.presentPattern(match.get());
        // The pattern is looked up anew every frame: the same shape found again in newer candles keeps its name.
        return Optional.of(new Spot(chart, () -> byId(id).map(chart::patternArea).orElse(null)));
    }

    @Override public void release() {
        view.chart().presentPattern(null);
        view.chart().presentEvent(null);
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
