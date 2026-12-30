package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.Comparison;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Other securities over the candles, in percent. All of them begin with the charted security at the left edge
 * of the picture (a whole day at the close before it), so a line above the candles did better since then and
 * one below did worse. The price axis stays as it is: a line stands where the charted security would stand,
 * had it moved like the other one.
 *
 * <p>Name and percentage stand at the end of each line beside the axis, so nobody has to tell the lines apart
 * by their colour; the legend at the top says the same for the candle under the mouse, and since when. While the
 * other security is not traded, e.g. a German share in the American evening, its line is only dotted.
 */
final class ComparisonLayer {
    /**
     * One security as the chart draws it.
     *
     * @param id      stays the same while the user keeps the comparison
     * @param colour  as {@link ComparisonColours} reads it
     * @param candles its prices, oldest first
     * @param before  its close before the first candle of the chart; NaN when not known
     */
    record Line(String id, String label, String colour, List<Candle> candles, AggregationPeriod period, double before) {
        Line {
            candles = candles == null ? List.of() : candles;
        }
    }

    /**
     * Everything that is compared.
     *
     * @param own       short name of the charted security
     * @param before    its close before the first candle of the chart; NaN when not known
     * @param beforeDay the day of that close; null when not known
     */
    record Group(String own, double before, LocalDate beforeDay, List<Line> lines) {
        static final Group NONE = new Group("", Double.NaN, null, List.of());

        Group {
            own = own == null ? "" : own;
            lines = List.copyOf(lines);
        }
    }

    /** What a security moved since the beginning of the picture; NaN while nothing is known. */
    record Reading(String id, String label, double percent) {
    }

    /** The prices of one line for each candle of the chart, and where they are only the last ones known. */
    private record Aligned(double[] prices, boolean[] resting) {
    }

    private record Shown(Line line, Aligned aligned, double base) {
        double percent(int index) {
            return index < 0 || index >= aligned.prices().length ? Double.NaN : Comparison.percent(aligned.prices()[index], base);
        }
    }

    private static final Font NAME = Font.font("System", 9.5);
    private static final double LABEL_HEIGHT = 25, FLAT_LABEL_HEIGHT = 15;
    /** One row of the legend. */
    static final double LINE_HEIGHT = 15;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.");
    private static final DateTimeFormatter DAY_CLOCK = DateTimeFormatter.ofPattern("dd.MM. HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private Group group = Group.NONE;
    /** The lines' prices per candle, for the candles and the period they were lined up with. */
    private List<Aligned> aligned;
    private List<Candle> alignedCandles;
    private AggregationPeriod alignedPeriod;
    private final List<Shown> shown = new ArrayList<>();
    private double ownBase = Double.NaN;
    private String since = "";
    /** Where the last pass wrote names beside the axis and in the legend: left, top, right, bottom. */
    private final List<double[]> named = new ArrayList<>(), listed = new ArrayList<>();

    void set(Group next) {
        group = next == null ? Group.NONE : next;
        aligned = null;
    }

    Group group() {
        return group;
    }

    boolean empty() {
        return group.lines().isEmpty();
    }

    // ── Reckoning ──────────────────────────────────────────────

    /**
     * Brings the lines up to date for the window the next picture shows.
     *
     * @return the lowest and the highest place on the price axis they need; empty when nothing is drawn
     */
    double[] prepare(List<Candle> candles, AggregationPeriod period, int first, int count, ZoneId zone) {
        shown.clear();
        ownBase = Double.NaN;
        since = "";
        if (group.lines().isEmpty() || candles.isEmpty() || count <= 0) return new double[0];
        if (aligned == null || alignedCandles != candles || alignedPeriod != period) {
            aligned = new ArrayList<>();
            for (Line line : group.lines()) {
                aligned.add(new Aligned(Comparison.align(candles, period, line.candles(), line.period(), line.before(), zone),
                        Comparison.resting(candles, period, line.candles(), line.period(), zone)));
            }
            alignedCandles = candles;
            alignedPeriod = period;
        }
        // A close before the picture counts only where it is known for all of them: they begin at one moment or say nothing.
        boolean whole = period != AggregationPeriod.ONE_DAY && !Double.isNaN(group.before())
                && group.lines().stream().allMatch(line -> !Double.isNaN(line.before()) || line.candles().isEmpty());
        double before = whole ? group.before() : Double.NaN;
        ownBase = Comparison.ownBase(candles, first, before);
        since = since(candles, period, first, count, whole, zone);
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < aligned.size(); i++) {
            Line line = group.lines().get(i);
            double[] prices = aligned.get(i).prices();
            Shown next = new Shown(line, aligned.get(i), Comparison.otherBase(prices, first, before, line.before()));
            shown.add(next);
            for (int index = first; index < first + count && index < prices.length; index++) {
                double place = place(next, index);
                if (Double.isNaN(place)) continue;
                low = Math.min(low, place);
                high = Math.max(high, place);
            }
        }
        return low <= high ? new double[] {low, high} : new double[0];
    }

    /** Where the line stands on the price axis at a candle; NaN where nothing is known. */
    private double place(Shown line, int index) {
        return ownBase * (1 + line.percent(index) / 100);
    }

    /** Since when the percentages count: the close before the picture, the moment its first candle began, or its first day. */
    private String since(List<Candle> candles, AggregationPeriod period, int first, int count, boolean whole, ZoneId zone) {
        if (first <= 0 && whole) return group.beforeDay() == null ? "" : "seit " + DAY.format(group.beforeDay());
        Candle base = candles.get(Math.min(Math.max(0, first - 1), candles.size() - 1));
        if (period == AggregationPeriod.ONE_DAY) return "seit " + DATE.format(base.time().atZone(zone));
        Instant end = base.time().plus(period.length());
        LocalDate last = candles.get(Math.min(candles.size(), first + count) - 1).time().atZone(zone).toLocalDate();
        return "seit " + (end.atZone(zone).toLocalDate().equals(last) ? CLOCK : DAY_CLOCK).format(end.atZone(zone));
    }

    /** Where the lines stand at the latest candle, for a held price range that is to keep them in view. */
    List<Double> latest() {
        List<Double> places = new ArrayList<>();
        for (Shown line : shown) {
            double place = place(line, line.aligned().prices().length - 1);
            if (!Double.isNaN(place)) places.add(place);
        }
        return places;
    }

    /** The charted security first, then the others, each with its move up to this candle. */
    List<Reading> readings(List<Candle> candles, int index) {
        List<Reading> readings = new ArrayList<>();
        if (shown.isEmpty() || index < 0 || index >= candles.size()) return readings;
        readings.add(new Reading("", group.own(), Comparison.percent(candles.get(index).close().doubleValue(), ownBase)));
        for (Shown line : shown) readings.add(new Reading(line.line().id(), line.line().label(), line.percent(index)));
        return readings;
    }

    /** "seit 15:30", "seit 29.12." …; empty without lines. */
    String since() {
        return since;
    }

    // ── Painting ───────────────────────────────────────────────

    /** The place all of them begin at, as a hairline behind the candles; only while it lies in the picture. */
    void drawBase(GraphicsContext graphics, ChartPlot plot) {
        if (shown.isEmpty() || Double.isNaN(ownBase)) return;
        double y = plot.y(ownBase);
        if (y < plot.top() || y > plot.priceBottom()) return;
        graphics.setStroke(plot.colours().axis().deriveColor(0, 1, 1, 0.65));
        graphics.setLineWidth(1);
        graphics.setLineDashes(1, 3);
        graphics.strokeLine(plot.left(), ChartPlot.snap(y), plot.right(), ChartPlot.snap(y));
        graphics.setLineDashes((double[]) null);
        graphics.setFill(plot.colours().axis());
        graphics.setFont(NAME);
        graphics.setTextBaseline(VPos.BOTTOM);
        graphics.fillText("0 %", plot.left() + 3, y - 1);
        graphics.setTextBaseline(VPos.BASELINE);
        graphics.setFont(CandleChart.LABEL);
    }

    void draw(GraphicsContext graphics, ChartPlot plot) {
        if (shown.isEmpty()) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(plot.left(), plot.top(), plot.right() - plot.left(), plot.priceBottom() - plot.top());
        graphics.clip();
        graphics.setLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        for (Shown line : shown) {
            graphics.setStroke(ComparisonColours.of(line.line().colour(), plot.dark()));
            stroke(graphics, plot, line, false);
            stroke(graphics, plot, line, true);
        }
        graphics.restore();
        graphics.setLineWidth(1);
    }

    /** One stroke for the prices of the time, a second, dotted one where an old price is only carried along. */
    private void stroke(GraphicsContext graphics, ChartPlot plot, Shown line, boolean resting) {
        graphics.setLineWidth(resting ? 1 : 2);
        if (resting) graphics.setLineDashes(1.5, 3);
        graphics.beginPath();
        boolean drawn = false;
        int joined = -1;
        int before = -1;
        double y = Double.NaN;
        for (int index = plot.first(); index <= plot.last(); index++) {
            double place = place(line, index);
            if (Double.isNaN(place)) continue;
            double next = plot.y(place);
            if (before >= 0 && line.aligned().resting()[index] == resting) {
                if (joined != before) graphics.moveTo(plot.x(before), y);
                graphics.lineTo(plot.x(index), next);
                joined = index;
                drawn = true;
            }
            before = index;
            y = next;
        }
        if (drawn) graphics.stroke();
        if (resting) graphics.setLineDashes((double[]) null);
    }

    /**
     * Name and percentage beside the axis, at the height each line ends.
     *
     * @param axis middles of the labels already on the axis; the new ones are added
     */
    void drawLabels(GraphicsContext graphics, ChartPlot plot, List<Double> axis) {
        named.clear();
        if (shown.isEmpty()) return;
        List<double[]> taken = new ArrayList<>();
        for (double middle : axis) taken.add(new double[] {middle - 8, middle + 8});
        boolean withName = plot.priceBottom() - plot.top() >= (shown.size() + 3) * LABEL_HEIGHT;
        double height = withName ? LABEL_HEIGHT : FLAT_LABEL_HEIGHT;
        for (Shown line : shown) {
            double percent = line.percent(plot.last());
            if (Double.isNaN(percent)) continue;
            double middle = free(plot.y(place(line, plot.last())), height, taken, plot.top(), plot.priceBottom());
            taken.add(new double[] {middle - height / 2, middle + height / 2});
            label(graphics, plot, line.line(), percent, middle, height, withName);
            if (withName) named.add(new double[] {plot.right() + 6, middle - height / 2 + 1, plot.right() + CandleChart.RIGHT - 3, middle - height / 2 + 13});
            if (withName) axis.addAll(List.of(middle - height / 4, middle + height / 4));
            else axis.add(middle);
        }
        graphics.setTextBaseline(VPos.BASELINE);
        graphics.setFont(CandleChart.LABEL);
    }

    private static void label(GraphicsContext graphics, ChartPlot plot, Line line, double percent, double middle, double height, boolean named) {
        double left = plot.right() + 1;
        double width = CandleChart.RIGHT - 3;
        double top = middle - height / 2;
        Color colour = ComparisonColours.of(line.colour(), plot.dark());
        graphics.setFill(plot.colours().background());
        graphics.fillRect(left, top, width, height);
        graphics.setStroke(colour);
        graphics.strokeRect(Math.floor(left) + 0.5, Math.floor(top) + 0.5, Math.floor(width) - 1, Math.floor(height) - 1);
        graphics.setFill(colour);
        graphics.fillRect(left, top, 4, height);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setFill(plot.colours().text());
        if (named) {
            graphics.setFont(NAME);
            graphics.fillText(fitting(line.label(), width - 10), left + 8, top + 7);
        }
        graphics.setFont(CandleChart.LABEL);
        graphics.fillText(percent(percent), left + 8, named ? top + 18 : middle);
    }

    /** Where the names stand, beside the axis and in the legend: left, top, right, bottom. */
    List<double[]> names() {
        List<double[]> all = new ArrayList<>(named);
        if (!shown.isEmpty()) all.addAll(listed);
        return all;
    }

    /** The free height nearest to the wanted one; where everything is taken, the wanted one. */
    static double free(double wanted, double height, List<double[]> taken, double top, double bottom) {
        double lowest = top + height / 2;
        double highest = Math.max(lowest, bottom - height / 2);
        double clamped = Math.max(lowest, Math.min(highest, wanted));
        List<Double> candidates = new ArrayList<>(List.of(clamped));
        for (double[] box : taken) candidates.addAll(List.of(box[0] - height / 2 - 1, box[1] + height / 2 + 1));
        double best = Double.NaN;
        for (double candidate : candidates) {
            if (candidate < lowest || candidate > highest) continue;
            if (taken.stream().anyMatch(box -> box[0] < candidate + height / 2 && box[1] > candidate - height / 2)) continue;
            if (Double.isNaN(best) || Math.abs(candidate - wanted) < Math.abs(best - wanted)) best = candidate;
        }
        return Double.isNaN(best) ? clamped : best;
    }

    /** What the mouse points at: a dot on every line at that candle. */
    void drawHover(GraphicsContext graphics, ChartPlot plot, int index) {
        for (Shown line : shown) {
            double y = plot.y(place(line, index));
            if (Double.isNaN(y) || y < plot.top() || y > plot.priceBottom()) continue;
            double x = plot.x(index);
            graphics.setFill(plot.colours().background());
            graphics.fillOval(x - 5.5, y - 5.5, 11, 11);
            graphics.setFill(ComparisonColours.of(line.line().colour(), plot.dark()));
            graphics.fillOval(x - 3.5, y - 3.5, 7, 7);
        }
    }

    /**
     * The legend: since when, and what each of them moved up to this candle.
     *
     * @return the height it takes
     */
    double drawLegend(GraphicsContext graphics, ChartPlot plot, int index, double x, double y) {
        List<Reading> readings = readings(plot.candles(), index);
        listed.clear();
        if (readings.isEmpty()) return 0;
        graphics.setFont(CandleChart.LABEL);
        graphics.setTextBaseline(VPos.TOP);
        double at = x;
        double line = y;
        if (!since.isEmpty()) {
            backdrop(graphics, plot, at, line, width(since));
            graphics.setFill(plot.colours().text().deriveColor(0, 1, 1, 0.65));
            graphics.fillText(since, at, line);
            at += width(since) + 12;
        }
        for (int i = 0; i < readings.size(); i++) {
            Reading reading = readings.get(i);
            boolean own = i == 0;
            String text = (reading.label().isEmpty() ? "Kurs" : reading.label()) + "  " + percent(reading.percent());
            double mark = own ? 0 : 16;
            double width = mark + width(text);
            if (at > x && at + width > plot.right() - 4) {
                at = x;
                line += LINE_HEIGHT;
            }
            backdrop(graphics, plot, at, line, width);
            if (!own) {
                graphics.setFill(ComparisonColours.of(shown.get(i - 1).line().colour(), plot.dark()));
                graphics.fillRoundRect(at, line + 5.5, 12, 3, 2, 2);
            }
            graphics.setFill(plot.colours().text());
            graphics.fillText(text, at + mark, line);
            if (!reading.label().isEmpty()) listed.add(new double[] {at + mark, line - 1, at + mark + width(reading.label()), line - 1 + LINE_HEIGHT});
            at += width + 14;
        }
        graphics.setTextBaseline(VPos.BASELINE);
        return line - y + LINE_HEIGHT;
    }

    /** Text over candles and lines stays readable on a thin veil of the background. */
    private static void backdrop(GraphicsContext graphics, ChartPlot plot, double x, double y, double width) {
        graphics.setFill(plot.colours().background().deriveColor(0, 1, 1, 0.72));
        graphics.fillRect(x - 3, y - 1, width + 6, LINE_HEIGHT);
    }

    static String percent(double value) {
        return Double.isNaN(value) ? "–" : String.format(Locale.GERMANY, "%+.2f %%", value);
    }

    private static String fitting(String text, double width) {
        if (width(text, NAME) <= width) return text;
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", NAME) > width) cut = cut.substring(0, cut.length() - 1);
        return cut.strip() + "…";
    }

    private static double width(String text) {
        return width(text, CandleChart.LABEL);
    }

    private static double width(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }
}
