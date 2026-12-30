package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.replay.PatternCases;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplaySession;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import com.aresstack.aitrader.domain.replay.SeenBar;
import com.aresstack.aitrader.domain.replay.SeenWarrant;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.ChartPlot;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.DoubleConsumer;

/**
 * The picture of a case: the candles up to the day the user has reached, beside them the room the days to come will
 * take, and the lines to drag. The usual chart paints it; what an exercise adds lies on a pane above that the mouse
 * does not notice. It is given a {@link ReplaySnapshot} and therefore cannot show more than the user may see.
 */
final class ReplayChart extends Pane {
    private static final String STOP = "stop", TARGET = "target", ENTRY = "entry", LEVEL = "level", STRIKE = "strike ";
    /** So many pixels a day takes where there is room; from it follows how much of the past is shown. */
    private static final double DAY = 7.5;
    private static final int LEAST_PAST = 45, MOST_PAST = 120;
    /** The chart keeps this much at its right edge for the prices. */
    private static final double PRICES = 64;
    /** Lower than this there is no picture at all; below the other height it is a low one. */
    static final double LOWEST = 124;
    private static final double LOW = 170;
    /** Until a case is over its candles carry days nobody can take for real ones. */
    private static final LocalDate NOWHEN = LocalDate.of(1970, 1, 1);
    private static final int BETWEEN_CASES = 2_000;

    /** What can be pointed at in the picture. */
    enum Place { ASKED, NOW, FUTURE, SPAN, STOP, TARGET, ENTRY, EXIT, LEVEL, PATTERN, STRIKES }

    /** Hears where the two lines stand while the user drags one of them; NaN for a line that is not there. */
    interface Lines {
        void at(double stop, double target);
    }

    private final CandleChart chart = new CandleChart();
    private final Canvas cover = new Canvas();
    private final Label hint = new Label();
    private final IndicatorEngine engine = new Ta4jIndicatorEngine();
    private final PatternCases formations = new PatternCases();
    /** The lines belong to no part of the program beyond this picture. */
    private final PriceLines.Source own = (instrument, listing) -> List.of();
    private final Runnable afterLayout = this::coverAgain;
    private DoubleConsumer onStop = price -> { };
    private DoubleConsumer onTarget = price -> { };
    private Lines onMoving = (stop, target) -> { };
    /** Where the mouse has brought a line that is not let go yet; NaN while it holds none. */
    private double heldStop = Double.NaN, heldTarget = Double.NaN;
    private List<IndicatorSpec> indicators = List.of();
    private ReplaySnapshot seen;
    private int until;
    private int number;
    private boolean dated;
    private ChartPlot covered;
    private boolean uncovered = true;
    private int first, slots;

    /** Whether the turnover is wanted, and whether it is there; a chart begins with it. */
    private boolean volume = true, turnover = true;

    ReplayChart() {
        getStyleClass().add("replay-chart");
        cover.setMouseTransparent(true);
        cover.setManaged(false);
        hint.getStyleClass().add("replay-hint");
        hint.setMouseTransparent(true);
        hint.setManaged(false);
        hint.setVisible(false);
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setPlaceholder("");
        chart.setDark(ThemeManager.get().dark());
        chart.setTimeNames(names());
        chart.setOnPriceLineMoved((line, price) -> {
            if (line.line().id().equals(STOP)) onStop.accept(price.doubleValue());
            else if (line.line().id().equals(TARGET)) onTarget.accept(price.doubleValue());
        });
        chart.setOnPriceLineMoving((line, price) -> {
            if (seen == null) return;
            if (line.line().id().equals(STOP)) heldStop = seen.stopAt(price.doubleValue());
            else if (line.line().id().equals(TARGET)) heldTarget = seen.targetAt(price.doubleValue());
            uncovered = true;
            requestLayout();
            onMoving.at(stop(), target());
        });
        getChildren().addAll(chart, cover, hint);
        setMinSize(0, 0);
        // The chart's own way back leads to its latest candles; here it leads back to the case.
        chart.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getClickCount() == 2) frame();
        });
        chart.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.HOME) {
                frame();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                Platform.runLater(this::frame);
            }
        });
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) before.removePostLayoutPulseListener(afterLayout);
            if (now != null) now.addPostLayoutPulseListener(afterLayout);
        });
    }

    /** Hear of a line the user let go, with its new price. */
    void setOnMoved(DoubleConsumer stop, DoubleConsumer target) {
        onStop = stop;
        onTarget = target;
    }

    /** Hear of a line while the mouse holds it, with the prices the two would have if it were let go now. */
    void setOnMoving(Lines moving) {
        onMoving = moving;
    }

    private double stop() {
        return Double.isNaN(heldStop) ? seen.stop() : heldStop;
    }

    private double target() {
        return Double.isNaN(heldTarget) ? seen.target() : heldTarget;
    }

    void setDark(boolean dark) {
        chart.setDark(dark);
        uncovered = true;
    }

    void setIndicators(List<IndicatorSpec> chosen) {
        indicators = List.copyOf(chosen);
        if (seen != null) computeIndicators();
    }

    void setVolume(boolean wanted) {
        volume = wanted;
        turnover();
    }

    /** In a low picture of warrants to choose from the prices have all the room: the turnover says nothing about them. */
    private void turnover() {
        boolean shown = volume && (getHeight() >= LOW || seen == null || seen.offers().isEmpty());
        if (shown != turnover) chart.setShowVolume(turnover = shown);
    }

    CandleChart chart() {
        return chart;
    }

    /** Another case: the picture begins anew. */
    void begin(ReplaySnapshot snapshot, int until) {
        number++;
        dated = false;
        chart.setCandles(List.of());
        chart.setPriceAutomatic(true);
        chart.setTimeNames(names());
        show(snapshot, until);
        frame();
    }

    /** The case as it stands, with the candles up to this day. */
    void show(ReplaySnapshot snapshot, int until) {
        boolean another = seen == null || snapshot.first(0) != seen.first(0);
        this.seen = snapshot;
        this.until = Math.min(until, snapshot.days());
        heldStop = Double.NaN;
        heldTarget = Double.NaN;
        // Only the finished picture is dated: while days still pass, "+5" says more than a date.
        boolean date = snapshot.over() && this.until >= snapshot.days();
        if (date != dated) {
            dated = date;
            chart.setTimeNames(date ? null : names());
        }
        turnover();
        List<Candle> candles = candles();
        chart.setCandles(candles);
        if (another) frame();
        lines();
        computeIndicators();
        if (date) formation();
        uncovered = true;
        requestLayout();
    }

    void clear() {
        seen = null;
        chart.setCandles(List.of());
        chart.setPriceLines(List.of());
        chart.setIndicators(List.of());
        hint(null);
        uncovered = true;
        requestLayout();
    }

    private List<Candle> candles() {
        List<SeenBar> bars = seen.bars().subList(0, seen.first(until) + 1);
        List<Candle> candles = new ArrayList<>(bars.size());
        List<LocalDate> days = dated ? seen.reveal().days() : null;
        for (int i = 0; i < bars.size(); i++) {
            SeenBar bar = bars.get(i);
            LocalDate day = days != null ? days.get(i) : NOWHEN.plusDays((long) number * BETWEEN_CASES + i);
            Instant time = day.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC);
            candles.add(new Candle(time, price(bar.open()), price(bar.high()), price(bar.low()), price(bar.close()), BigDecimal.valueOf(Math.round(bar.volume()))));
        }
        return candles;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    /** The names of the days while their dates are hidden: "−20", "Start", "+5". */
    private CandleChart.TimeNames names() {
        return new CandleChart.TimeNames() {
            @Override public String name(int index) {
                int day = index - origin();
                return day == 0 ? "Start" : (day < 0 ? "−" : "+") + Math.abs(day);
            }

            @Override public int origin() {
                return seen == null ? 0 : seen.first(0);
            }
        };
    }

    // ---- the window over the days

    /** Shows the case as a whole: enough of the past, and the room for all days to come. */
    void frame() {
        if (seen == null) return;
        int moment = seen.first(0), days = seen.days();
        int bought = seen.position() == null ? 0 : Math.max(0, -seen.position().day());
        int least = Math.max(LEAST_PAST, Math.max(seen.span(), bought) + 12);
        int past = (int) Math.round(Math.max(0, getWidth() - PRICES) / DAY) - days;
        past = Math.min(moment, Math.max(least, Math.min(MOST_PAST, past)));
        first = moment - past;
        slots = past + 1 + days;
        chart.showWindow(first, slots);
    }

    /** Whether the user has moved or zoomed the picture. */
    private boolean moved() {
        return chart.visibleSlots() != slots || chart.firstVisible() != Math.max(0, first);
    }

    @Override protected void layoutChildren() {
        boolean wider = Math.abs(chart.getWidth() - getWidth()) > 0.5;
        boolean follow = wider && seen != null && (chart.getWidth() <= 0 || !moved());
        turnover();
        chart.resizeRelocate(0, 0, getWidth(), getHeight());
        if (cover.getWidth() != getWidth() || cover.getHeight() != getHeight()) {
            cover.setWidth(getWidth());
            cover.setHeight(getHeight());
            uncovered = true;
        }
        if (follow) frame();
    }

    // ---- lines, indicators, formation

    private void lines() {
        List<PriceLines.Shown> lines = new ArrayList<>();
        ReplaySnapshot.Position position = seen.position();
        boolean open = !seen.over();
        if (!Double.isNaN(seen.level())) lines.add(line(LEVEL, PriceLines.Kind.IDEA, seen.level(), "Altes Hoch", false));
        if (!Double.isNaN(seen.stop()) && (open || position != null)) lines.add(line(STOP, PriceLines.Kind.STOP, seen.stop(), "Stopp", open));
        if (!Double.isNaN(seen.target()) && (open || position != null)) lines.add(line(TARGET, PriceLines.Kind.TARGET, seen.target(), "Ziel", open));
        if (position != null && seen.offers().isEmpty()) lines.add(line(ENTRY, PriceLines.Kind.ENTRY, position.entry(), "Kauf", false));
        strikes().forEach((strike, names) -> lines.add(line(STRIKE + names, names.contains(taken()) ? PriceLines.Kind.ENTRY : PriceLines.Kind.IDEA, strike, names, false)));
        chart.setPriceLines(lines);
        chart.includePrices(lines.stream().mapToDouble(shown -> shown.line().price().doubleValue()).toArray());
    }

    /** The warrants to choose from by their strikes, "A" or "A, C" where two of them share one. */
    private Map<Double, String> strikes() {
        Map<Double, String> strikes = new TreeMap<>();
        for (SeenWarrant offer : seen.offers()) strikes.merge(offer.strike(), offer.name(), (one, other) -> one + ", " + other);
        return strikes;
    }

    /** The name of the warrant the user took; one that matches nothing before. */
    private String taken() {
        return seen.chosen().isEmpty() ? "–" : seen.chosen().toUpperCase(Locale.ROOT);
    }

    /** Named without its price, which stands on the axis: the shorter the name, the less of the candles it hides. */
    private PriceLines.Shown line(String id, PriceLines.Kind kind, double at, String name, boolean movable) {
        return new PriceLines.Shown(own, new PriceLines.Line(id, kind, price(at), name, movable));
    }

    /** From the candles that can be seen and no other, so no line knows what is still to come. */
    private void computeIndicators() {
        List<IndicatorSpec> wanted = indicators.stream().filter(spec -> !spec.type().fundamental()).toList();
        chart.setIndicators(wanted.isEmpty() || chart.candles().isEmpty() ? List.of() : engine.computeAll(wanted, chart.candles()));
    }

    /** Draws the formation a finished case was about. */
    private void formation() {
        if (seen.exercise() != ReplayExercise.PATTERN || seen.reveal().answer() == null) return;
        List<SeenBar> bars = seen.bars().subList(0, seen.first(0) + 1);
        formations.shown(bars.stream().mapToDouble(SeenBar::open).toArray(), bars.stream().mapToDouble(SeenBar::high).toArray(),
                bars.stream().mapToDouble(SeenBar::low).toArray(), bars.stream().mapToDouble(SeenBar::close).toArray(), seen.reveal().answer().id())
                .ifPresent(match -> {
                    chart.setPatterns(List.of(match));
                    chart.presentPattern(match);
                });
    }

    // ---- what lies above the chart

    /** Follows the chart: it has just painted, or not, and what lies above has to fit in the same frame. */
    private void coverAgain() {
        ChartPlot plot = seen == null ? null : chart.plotted();
        if (!uncovered && Objects.equals(plot, covered)) return;
        covered = plot;
        uncovered = false;
        GraphicsContext graphics = cover.getGraphicsContext2D();
        graphics.clearRect(0, 0, cover.getWidth(), cover.getHeight());
        if (plot != null) paint(graphics, plot);
        placeHint();
    }

    private void paint(GraphicsContext graphics, ChartPlot plot) {
        graphics.save();
        graphics.beginPath();
        graphics.rect(plot.left(), plot.top(), plot.right() - plot.left(), plot.bottom() - plot.top());
        graphics.clip();
        boolean dark = plot.dark();
        double asked = after(plot, 0), now = after(plot, until), end = after(plot, seen.days());
        double height = plot.bottom() - plot.top();
        if (seen.span() > 0) {
            double from = after(plot, -seen.span());
            graphics.setFill(plot.colours().line().deriveColor(0, 1, 1, dark ? 0.13 : 0.09));
            graphics.fillRect(from, plot.top(), asked - from, height);
        }
        if (until < seen.days()) {
            // What nobody knows yet.
            graphics.setFill(dark ? Color.web("#000000", 0.17) : Color.web("#1f2328", 0.045));
            graphics.fillRect(now, plot.top(), end - now, height);
        }
        if (!seen.over()) chances(graphics, plot, now, end);
        if (seen.phase() == ReplaySession.Phase.ASKING && until == 0) question(graphics, plot, now, end);
        dashed(graphics, plot, asked);
        if (seen.position() != null) trade(graphics, plot);
        graphics.restore();
    }

    /** What there is to win and to lose, as two areas beside the price. */
    private void chances(GraphicsContext graphics, ChartPlot plot, double now, double end) {
        ReplaySnapshot.Position position = seen.position();
        double base = plot.y(position == null ? seen.now().close() : position.entry());
        double from = position == null ? now : plot.x(seen.first(position.day()));
        double stop = plot.y(stop()), target = plot.y(target());
        if (!Double.isNaN(target())) {
            graphics.setFill(tint(plot, true));
            graphics.fillRect(from, target, end - from, base - target);
        }
        if (!Double.isNaN(stop()) && stop > base) {
            graphics.setFill(tint(plot, false));
            graphics.fillRect(from, base, end - from, stop - base);
        }
    }

    /** The colours of the lines they reach to, as a wash. */
    private static Color tint(ChartPlot plot, boolean target) {
        Color colour = Color.web(target ? plot.dark() ? "#5fb3c9" : "#1f7f99" : plot.dark() ? "#d98a5b" : "#b3591f");
        return colour.deriveColor(0, 1, 1, plot.dark() ? 0.13 : 0.10);
    }

    private static void question(GraphicsContext graphics, ChartPlot plot, double from, double to) {
        double size = Math.min(110, Math.min((to - from) * 0.45, (plot.priceBottom() - plot.top()) * 0.4));
        if (size < 24) return;
        graphics.setFont(Font.font("System", FontWeight.BOLD, size));
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setFill(plot.colours().text().deriveColor(0, 1, 1, plot.dark() ? 0.10 : 0.09));
        graphics.fillText("?", (from + to) / 2, plot.top() + (plot.priceBottom() - plot.top()) * 0.5);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private static void dashed(GraphicsContext graphics, ChartPlot plot, double x) {
        graphics.setStroke(plot.colours().axis());
        graphics.setLineWidth(1);
        graphics.setLineDashes(4, 4);
        graphics.strokeLine(ChartPlot.snap(x), plot.top(), ChartPlot.snap(x), plot.bottom());
        graphics.setLineDashes((double[]) null);
    }

    /** Where the share was bought and, once it is over, where it went: the way between them in the colour of its result. */
    private void trade(GraphicsContext graphics, ChartPlot plot) {
        ReplaySnapshot.Position position = seen.position();
        double x = plot.x(seen.first(position.day())), y = plot.y(position.entry());
        boolean ended = seen.over() && until >= seen.reveal().result().exitDay();
        if (ended) {
            ReplayResult result = seen.reveal().result();
            double toX = plot.x(seen.first(result.exitDay())), toY = plot.y(result.exit());
            Color colour = result.exit() >= result.entry() ? plot.colours().up() : plot.colours().down();
            graphics.setStroke(colour);
            graphics.setLineWidth(2);
            graphics.strokeLine(x, y, toX, toY);
            dot(graphics, plot, toX, toY, colour);
        }
        dot(graphics, plot, x, y, plot.colours().text());
    }

    private static void dot(GraphicsContext graphics, ChartPlot plot, double x, double y, Color colour) {
        graphics.setFill(plot.colours().background());
        graphics.fillOval(x - 6.5, y - 6.5, 13, 13);
        graphics.setFill(colour);
        graphics.fillOval(x - 4.5, y - 4.5, 9, 9);
    }

    /** The right edge of a day's candle. */
    private double after(ChartPlot plot, int day) {
        return plot.x(seen.first(day)) + plot.step() / 2;
    }

    // ---- the hint for new users

    /** A word beside the stop for whoever sees the lines for the first time; null takes it away. */
    void hint(String text) {
        hint.setText(text == null ? "" : text);
        hint.setVisible(text != null);
        placeHint();
    }

    private void placeHint() {
        if (!hint.isVisible()) return;
        Bounds tag = seen == null ? null : chart.priceLineTag(STOP);
        if (tag == null) {
            hint.setOpacity(0);
            return;
        }
        hint.setOpacity(1);
        hint.autosize();
        double x = Math.max(4, tag.getMaxX() - hint.getWidth());
        double below = tag.getMaxY() + 7;
        hint.relocate(Math.round(x), Math.round(below + hint.getHeight() < getHeight() - 24 ? below : tag.getMinY() - hint.getHeight() - 7));
    }

    // ---- for whoever points at something

    /** Where something lies in this pane; empty while it is not in view. */
    Optional<Bounds> area(Place place) {
        ChartPlot plot = seen == null ? null : chart.plotted();
        if (plot == null) return Optional.empty();
        double height = plot.bottom() - plot.top();
        Bounds bounds = switch (place) {
            case ASKED -> candle(plot, 0);
            case NOW -> candle(plot, until);
            case FUTURE -> until >= seen.days() ? null : box(after(plot, until), plot.top(), after(plot, seen.days()), plot.top() + height);
            case SPAN -> seen.span() <= 0 ? null : box(after(plot, -seen.span()), plot.top(), after(plot, 0), plot.top() + height);
            case STOP -> chart.priceLineTag(STOP);
            case TARGET -> chart.priceLineTag(TARGET);
            case LEVEL -> chart.priceLineTag(LEVEL);
            case STRIKES -> tags();
            case ENTRY -> seen.position() == null ? null : around(plot.x(seen.first(seen.position().day())), plot.y(seen.position().entry()));
            case EXIT -> !seen.over() || !seen.reveal().result().bought() ? null
                    : around(plot.x(seen.first(seen.reveal().result().exitDay())), plot.y(seen.reveal().result().exit()));
            case PATTERN -> chart.patterns().isEmpty() ? null : chart.patternArea(chart.patterns().get(0));
        };
        return Optional.ofNullable(bounds);
    }

    /** The tags of all strikes, null while there are none in view. */
    private Bounds tags() {
        List<Bounds> tags = strikes().values().stream().map(names -> chart.priceLineTag(STRIKE + names)).filter(Objects::nonNull).toList();
        if (tags.isEmpty()) return null;
        return box(tags.stream().mapToDouble(Bounds::getMinX).min().getAsDouble(), tags.stream().mapToDouble(Bounds::getMinY).min().getAsDouble(),
                tags.stream().mapToDouble(Bounds::getMaxX).max().getAsDouble(), tags.stream().mapToDouble(Bounds::getMaxY).max().getAsDouble());
    }

    private Bounds candle(ChartPlot plot, int day) {
        SeenBar bar = seen.bars().get(seen.first(day));
        double x = plot.x(seen.first(day));
        return box(x - Math.max(5, plot.step()), plot.y(bar.high()) - 4, x + Math.max(5, plot.step()), plot.y(bar.low()) + 4);
    }

    private static Bounds around(double x, double y) {
        return new BoundingBox(x - 9, y - 9, 18, 18);
    }

    private static Bounds box(double left, double top, double right, double bottom) {
        return new BoundingBox(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
    }

    /** The last day in the picture, counted from the day asked about. */
    int until() {
        return until;
    }

    ReplaySnapshot seen() {
        return seen;
    }
}
