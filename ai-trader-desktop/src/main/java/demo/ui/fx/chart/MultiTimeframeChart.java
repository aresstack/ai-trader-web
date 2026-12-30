package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframeCoverage;
import com.aresstack.aitrader.analysis.timeframe.TimeframeMode;
import com.aresstack.aitrader.analysis.timeframe.TimeframePoint;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.text.DecimalFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Lines of several timeframes on one relative time axis and one shared price scale. Each
 * timeframe keeps its fixed colour, starts with a small tag at the left edge and ends at
 * "Heute" on the right. The axis of every line spans its nominal length; when the provider
 * delivered less history, the line begins further right and the stretch before it stays empty.
 * The longest visible timeframe may be backed by a soft area. Hovering highlights the nearest
 * line and shows the actual date and price of every line at that spot; hovering a tag
 * highlights its line the same way.
 */
public final class MultiTimeframeChart extends Region {
    private static final double LEFT = 46;
    private static final double RIGHT = 68;
    private static final double TOP = 14;
    private static final double BOTTOM = 24;
    private static final Font LABEL = Font.font("System", 11);
    private static final Font TAG = Font.font("System", FontWeight.BOLD, 10);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final Canvas canvas = new Canvas();
    /** Six timeframes arrive one after the other and each asks for a new picture: together they cost one. */
    private final FramePaint painter = new FramePaint(this::paint);
    private final MultiTimeframeAnalysis analysis;
    private final Set<Timeframe> visible = EnumSet.allOf(Timeframe.class);
    private TimeframeMode mode = TimeframeMode.ABSOLUTE;
    private boolean areaForLongest = true;
    private String placeholder = "Kein Wertpapier ausgewählt";
    private double mouseX = -1;
    private double mouseY = -1;
    private Timeframe hovered;
    private Consumer<Timeframe> onHover = timeframe -> { };
    private java.util.function.Function<Timeframe, String> palette = Timeframe::colour;
    private com.aresstack.aitrader.analysis.reference.ReferenceLevels levels;
    private Set<com.aresstack.aitrader.analysis.reference.AnalysisLayer> layers =
            com.aresstack.aitrader.analysis.reference.AnalysisLayer.defaults();
    private Color background = Color.WHITE;
    private Color grid = Color.web("#eceef1");
    private Color axis = Color.web("#a0a4ab");
    private Color text = Color.web("#1f2328");

    public MultiTimeframeChart(MultiTimeframeAnalysis analysis) {
        this.analysis = analysis;
        getChildren().addAll(canvas, painter);
        setMinSize(240, 160);
        canvas.setOnMouseMoved(event -> {
            mouseX = event.getX();
            mouseY = event.getY();
            draw();
        });
        canvas.setOnMouseExited(event -> {
            mouseX = -1;
            mouseY = -1;
            draw();
        });
    }

    /** The reference values to draw on the price axis; null clears them. */
    public void setLevels(com.aresstack.aitrader.analysis.reference.ReferenceLevels value) {
        levels = value;
        draw();
    }

    /** Which reference layers are drawn. */
    public void setLayers(Set<com.aresstack.aitrader.analysis.reference.AnalysisLayer> value) {
        layers = value == null ? com.aresstack.aitrader.analysis.reference.AnalysisLayer.defaults() : EnumSet.copyOf(value);
        if (value != null && value.isEmpty()) layers = EnumSet.noneOf(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class);
        draw();
    }

    /** Colours per timeframe, e.g. the user's preferences; null restores the built-in spectrum. */
    public void setPalette(java.util.function.Function<Timeframe, String> value) {
        palette = value == null ? Timeframe::colour : value;
        draw();
    }

    private Color colour(Timeframe timeframe) {
        String hex = palette.apply(timeframe);
        try {
            return Color.web(hex == null || hex.isBlank() ? timeframe.colour() : hex);
        } catch (IllegalArgumentException invalid) {
            return Color.web(timeframe.colour());
        }
    }

    public void setVisible(Timeframe timeframe, boolean shown) {
        if (shown) visible.add(timeframe);
        else visible.remove(timeframe);
        draw();
    }

    public boolean isVisible(Timeframe timeframe) {
        return visible.contains(timeframe);
    }

    public void setMode(TimeframeMode value) {
        mode = value == null ? TimeframeMode.ABSOLUTE : value;
        draw();
    }

    public TimeframeMode mode() {
        return mode;
    }

    public void setAreaForLongest(boolean value) {
        areaForLongest = value;
        draw();
    }

    public boolean areaForLongest() {
        return areaForLongest;
    }

    public void setPlaceholder(String value) {
        placeholder = value == null ? "" : value;
        draw();
    }

    /** Called with the highlighted timeframe or null, so a legend can mirror the hover. */
    /** Draw one timeframe's line stronger, as the mouse over it does; null ends it. */
    public void highlight(Timeframe timeframe) {
        hovered = timeframe;
        draw();
    }

    public void setOnHover(Consumer<Timeframe> handler) {
        onHover = handler == null ? timeframe -> { } : handler;
    }

    public void refresh() {
        draw();
    }

    public void setDark(boolean dark) {
        background = dark ? Color.web("#252930") : Color.WHITE;
        grid = dark ? Color.web("#30353d") : Color.web("#eceef1");
        axis = dark ? Color.web("#6c7480") : Color.web("#a0a4ab");
        text = dark ? Color.web("#e3e7ed") : Color.web("#1f2328");
        draw();
    }

    @Override protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    // ── Rendering ──────────────────────────────────────────────

    /** Something changed: the picture is painted anew in the next frame. */
    private void draw() {
        painter.request();
    }

    private void paint() {
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, height);
        if (width < 160 || height < 100) return;
        List<Timeframe> shown = new ArrayList<>();
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            if (visible.contains(timeframe) && analysis.available().contains(timeframe)) shown.add(timeframe);
        }
        Optional<double[]> range = analysis.range(shown, mode);
        if (shown.isEmpty() || range.isEmpty()) {
            drawPlaceholder(graphics, width, height);
            updateHover(null);
            return;
        }
        double plotRight = width - RIGHT;
        double plotBottom = height - BOTTOM;
        Scale scale = new Scale(range.get()[0], range.get()[1], plotRight, plotBottom);
        Timeframe nearest = nearestLine(shown, scale);
        drawGrid(graphics, scale, nearest);
        drawReferenceLevels(graphics, scale);
        updateHover(nearest);
        Optional<Timeframe> longest = areaForLongest ? analysis.longest(shown) : Optional.empty();
        for (Timeframe timeframe : shown) {
            boolean dim = nearest != null && nearest != timeframe;
            drawLine(graphics, timeframe, scale, dim, longest.isPresent() && longest.get() == timeframe);
        }
        drawTags(graphics, shown, scale, nearest);
        if (mouseX >= LEFT && mouseX <= plotRight && mouseY >= TOP && mouseY <= plotBottom) {
            drawCrosshair(graphics, shown, scale, nearest);
        }
    }

    /**
     * Reference values on the shared price axis: moving averages as dashed lines, 52-week marks
     * and the historic high as dotted lines, support and resistance zones as soft bands. They are
     * prices, so they appear in the absolute and the relative-to-current mode; the performance mode
     * has a different base per line and shows none.
     */
    private void drawReferenceLevels(GraphicsContext graphics, Scale scale) {
        if (levels == null || mode == TimeframeMode.PERFORMANCE || levels.current() <= 0) return;
        java.util.function.DoubleUnaryOperator plotted = price -> mode == TimeframeMode.ABSOLUTE ? price : (price / levels.current() - 1) * 100;
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, scale.plotRight - LEFT, scale.plotBottom - TOP);
        graphics.clip();
        graphics.setFont(TAG);
        graphics.setTextBaseline(VPos.BOTTOM);
        graphics.setTextAlign(TextAlignment.LEFT);
        if (layers.contains(com.aresstack.aitrader.analysis.reference.AnalysisLayer.ZONES)) {
            for (com.aresstack.aitrader.analysis.reference.PriceZone zone : levels.zones()) {
                boolean support = zone.kind() == com.aresstack.aitrader.analysis.reference.PriceZone.Kind.SUPPORT;
                Color colour = support ? Color.web("#35B88A") : Color.web("#E06464");
                double top = scale.y(plotted.applyAsDouble(zone.high()));
                double bottom = scale.y(plotted.applyAsDouble(zone.low()));
                graphics.setFill(colour.deriveColor(0, 1, 1, 0.12));
                graphics.fillRect(LEFT, Math.min(top, bottom), scale.plotRight - LEFT, Math.max(2, Math.abs(bottom - top)));
                graphics.setFill(colour.deriveColor(0, 1, 1, 0.8));
                graphics.fillText((support ? "Unterstützung " : "Widerstand ") + AxisTicks.priceFormat(2).format(zone.middle())
                        + " · " + zone.touches() + "×", LEFT + 6, Math.min(top, bottom) - 2);
            }
        }
        if (layers.contains(com.aresstack.aitrader.analysis.reference.AnalysisLayer.RANGE_52W)) {
            dotted(graphics, scale, plotted, levels.high52(), "52W-Hoch", Color.web("#9AA3AE"));
            dotted(graphics, scale, plotted, levels.low52(), "52W-Tief", Color.web("#9AA3AE"));
        }
        if (layers.contains(com.aresstack.aitrader.analysis.reference.AnalysisLayer.HISTORIC_HIGH) && levels.historicHigh() != null
                && (levels.high52() == null || !levels.historicHigh().equals(levels.high52()))) {
            dotted(graphics, scale, plotted, levels.historicHigh(), "Hoch seit " + levels.from().getYear(), Color.web("#C9A227"));
        }
        for (int period : com.aresstack.aitrader.analysis.reference.ReferenceAnalysis.AVERAGE_PERIODS) {
            boolean main = period == 50 || period == 200;
            if (main && !layers.contains(com.aresstack.aitrader.analysis.reference.AnalysisLayer.MOVING_AVERAGES)) continue;
            if (!main && !layers.contains(com.aresstack.aitrader.analysis.reference.AnalysisLayer.EXTRA_AVERAGES)) continue;
            levels.average(period).ifPresent(value -> {
                double y = snap(scale.y(plotted.applyAsDouble(value)));
                Color colour = period == 200 ? Color.web("#D9534F") : period == 50 ? Color.web("#4A90E2") : Color.web("#8C96A3");
                graphics.setStroke(colour.deriveColor(0, 1, 1, main ? 0.9 : 0.6));
                graphics.setLineWidth(main ? 1.4 : 1);
                graphics.setLineDashes(6, 4);
                graphics.strokeLine(LEFT, y, scale.plotRight, y);
                graphics.setLineDashes((double[]) null);
                graphics.setFill(colour);
                graphics.fillText("SMA " + period + "  " + AxisTicks.priceFormat(2).format(value), scale.plotRight - 110, y - 2);
            });
        }
        graphics.restore();
    }

    private void dotted(GraphicsContext graphics, Scale scale, java.util.function.DoubleUnaryOperator plotted, Double price, String label, Color colour) {
        if (price == null) return;
        double y = snap(scale.y(plotted.applyAsDouble(price)));
        graphics.setStroke(colour.deriveColor(0, 1, 1, 0.8));
        graphics.setLineWidth(1);
        graphics.setLineDashes(2, 3);
        graphics.strokeLine(LEFT, y, scale.plotRight, y);
        graphics.setLineDashes((double[]) null);
        graphics.setFill(colour);
        graphics.fillText(label + "  " + AxisTicks.priceFormat(2).format(price), LEFT + 6, y - 2);
    }

    private void drawPlaceholder(GraphicsContext graphics, double width, double height) {
        graphics.setFont(LABEL);
        graphics.setFill(axis);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(placeholder, width / 2, height / 2);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawGrid(GraphicsContext graphics, Scale scale, Timeframe nearest) {
        graphics.setFont(LABEL);
        graphics.setLineWidth(1);
        AxisTicks ticks = AxisTicks.between(scale.minimum, scale.maximum, Math.max(2, (int) ((scale.plotBottom - TOP) / 48)));
        DecimalFormat format = mode.percent() ? new DecimalFormat("+0.0 %;-0.0 %") : AxisTicks.priceFormat(ticks.decimals());
        graphics.setTextBaseline(VPos.CENTER);
        for (double value : ticks.values()) {
            double y = snap(scale.y(value));
            graphics.setStroke(grid);
            graphics.strokeLine(LEFT, y, scale.plotRight, y);
            graphics.setFill(text);
            graphics.fillText(mode.percent() ? format.format(value / 100) : format.format(value), scale.plotRight + 8, y);
        }
        graphics.setStroke(axis);
        graphics.strokeLine(snap(scale.plotRight), TOP, snap(scale.plotRight), scale.plotBottom);
        graphics.strokeLine(LEFT, snap(scale.plotBottom), scale.plotRight, snap(scale.plotBottom));
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFill(axis);
        drawTimeTicks(graphics, scale, nearest);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /**
     * The time axis belongs to the highlighted line only: its real calendar (hours, days, months
     * or years) is laid out along the relative axis; without a highlighted line the axis stays blank.
     */
    private void drawTimeTicks(GraphicsContext graphics, Scale scale, Timeframe nearest) {
        if (nearest == null) return;
        List<TimeframePoint> points = analysis.points(nearest, mode);
        Optional<TimeframeCoverage> coverage = analysis.coverage(nearest);
        if (points.size() < 2 || coverage.isEmpty()) return;
        Color colour = colour(nearest);
        graphics.setFont(LABEL);
        graphics.setTextBaseline(VPos.TOP);
        graphics.setTextAlign(TextAlignment.CENTER);
        double lastRight = Double.NEGATIVE_INFINITY;
        for (Tick tick : ticks(nearest, points, coverage.get())) {
            double x = snap(scale.x(tick.x()));
            double half = textWidth(tick.label()) / 2 + 6;
            if (x - half < lastRight || x + half > scale.plotRight) continue;
            lastRight = x + half;
            graphics.setStroke(grid);
            graphics.strokeLine(x, TOP, x, scale.plotBottom);
            graphics.setStroke(axis);
            graphics.strokeLine(x, scale.plotBottom, x, scale.plotBottom + 3);
            graphics.setFill(colour.deriveColor(0, 0.6, 1, 0.9));
            graphics.fillText(tick.label(), x, scale.plotBottom + 6);
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private record Tick(double x, String label) { }

    /**
     * Calendar boundaries of the timeframe's own scale along the nominal span: inside the empty
     * stretch of missing history they sit proportional to time, inside the data at the first
     * candle at or after each boundary.
     */
    private static List<Tick> ticks(Timeframe timeframe, List<TimeframePoint> points, TimeframeCoverage coverage) {
        ZoneId zone = ZoneId.systemDefault();
        java.time.ZonedDateTime first = coverage.nominalStart().atZone(zone);
        java.time.ZonedDateTime last = points.get(points.size() - 1).time().atZone(zone);
        List<Tick> result = new ArrayList<>();
        java.time.ZonedDateTime cursor;
        java.util.function.UnaryOperator<java.time.ZonedDateTime> step;
        DateTimeFormatter format;
        switch (timeframe) {
            case ONE_DAY -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
                step = time -> time.plusHours(1);
                format = DateTimeFormatter.ofPattern("HH:mm");
            }
            case ONE_AND_HALF_WEEKS, THREE_WEEKS -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                step = time -> time.plusDays(1);
                format = DateTimeFormatter.ofPattern("ccc dd.MM.", Locale.GERMAN);
            }
            case SIX_WEEKS -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                step = time -> time.plusDays(1);
                format = DateTimeFormatter.ofPattern("dd.MM.");
            }
            case THREE_MONTHS, SIX_MONTHS -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS).withDayOfMonth(1);
                step = time -> time.getDayOfMonth() == 1 ? time.withDayOfMonth(15) : time.plusMonths(1).withDayOfMonth(1);
                format = DateTimeFormatter.ofPattern("dd.MM.");
            }
            case ONE_YEAR, TWO_YEARS -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS).withDayOfMonth(1);
                step = time -> time.plusMonths(1);
                format = DateTimeFormatter.ofPattern(timeframe == Timeframe.ONE_YEAR ? "MMM" : "MMM yy", Locale.GERMAN);
            }
            case FOUR_YEARS -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS).withDayOfYear(1);
                step = time -> time.plusMonths(3);
                format = DateTimeFormatter.ofPattern("MMM yy", Locale.GERMAN);
            }
            default -> {
                cursor = first.truncatedTo(java.time.temporal.ChronoUnit.DAYS).withDayOfYear(1);
                step = time -> time.plusMonths(6);
                format = DateTimeFormatter.ofPattern("MMM yyyy", Locale.GERMAN);
            }
        }
        // The last trading day is not always today: its first hour carries the date.
        DateTimeFormatter opening = timeframe == Timeframe.ONE_DAY ? DateTimeFormatter.ofPattern("ccc dd.MM. HH:mm", Locale.GERMAN) : format;
        boolean yearAtJanuary = timeframe == Timeframe.EIGHT_YEARS || timeframe == Timeframe.FOUR_YEARS;
        int index = 0;
        int guard = 0;
        while (!cursor.isAfter(last) && guard++ < 2000) {
            java.time.Instant boundary = cursor.toInstant();
            if (!boundary.isBefore(coverage.nominalStart())) {
                double x;
                if (boundary.isBefore(coverage.first())) {
                    x = coverage.leadX(boundary);
                } else {
                    while (index < points.size() && points.get(index).time().isBefore(boundary)) index++;
                    if (index >= points.size()) break;
                    x = points.get(index).x();
                }
                String label = yearAtJanuary && cursor.getMonthValue() == 1
                        ? String.valueOf(cursor.getYear()) : (result.isEmpty() ? opening : format).format(cursor);
                result.add(new Tick(x, label));
            }
            cursor = step.apply(cursor);
        }
        return result;
    }

    private void drawLine(GraphicsContext graphics, Timeframe timeframe, Scale scale, boolean dim, boolean area) {
        List<TimeframePoint> points = analysis.points(timeframe, mode);
        if (points.isEmpty()) return;
        Color colour = colour(timeframe);
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, scale.plotRight - LEFT, scale.plotBottom - TOP);
        graphics.clip();
        if (area) {
            graphics.setFill(colour.deriveColor(0, 1, 1, dim ? 0.08 : 0.16));
            graphics.beginPath();
            graphics.moveTo(scale.x(points.get(0).x()), scale.plotBottom);
            for (TimeframePoint point : points) graphics.lineTo(scale.x(point.x()), scale.y(point.value()));
            graphics.lineTo(scale.x(points.get(points.size() - 1).x()), scale.plotBottom);
            graphics.closePath();
            graphics.fill();
        }
        graphics.setStroke(dim ? colour.deriveColor(0, 1, 1, 0.3) : colour);
        graphics.setLineWidth(dim ? 1.2 : hovered == timeframe ? 2.4 : 1.6);
        graphics.beginPath();
        boolean first = true;
        for (TimeframePoint point : points) {
            double x = scale.x(point.x());
            double y = scale.y(point.value());
            if (first) {
                graphics.moveTo(x, y);
                first = false;
            } else {
                graphics.lineTo(x, y);
            }
        }
        graphics.stroke();
        graphics.restore();
    }

    /** Vertical centres of the abbreviation tags, pushed apart so they never overlap; ordinal in [1]. */
    private List<double[]> tagSlots(List<Timeframe> shown, Scale scale) {
        List<double[]> slots = new ArrayList<>();
        for (Timeframe timeframe : shown) {
            List<TimeframePoint> points = analysis.points(timeframe, mode);
            if (points.isEmpty()) continue;
            slots.add(new double[] {scale.y(points.get(0).value()), timeframe.ordinal()});
        }
        slots.sort((a, b) -> Double.compare(a[0], b[0]));
        double previous = Double.NEGATIVE_INFINITY;
        for (double[] slot : slots) {
            slot[0] = Math.min(Math.max(Math.max(slot[0], previous + 15), TOP + 7), scale.plotBottom - 7);
            previous = slot[0];
        }
        return slots;
    }

    /** The tag under the pointer, so hovering a badge highlights its line like hovering the line itself. */
    private Timeframe tagAt(List<Timeframe> shown, Scale scale) {
        if (mouseX < 4 || mouseX > LEFT - 6) return null;
        for (double[] slot : tagSlots(shown, scale)) {
            if (Math.abs(mouseY - slot[0]) <= 7) return Timeframe.values()[(int) slot[1]];
        }
        return null;
    }

    /** Abbreviation tags at each line's start. */
    private void drawTags(GraphicsContext graphics, List<Timeframe> shown, Scale scale, Timeframe nearest) {
        graphics.setFont(TAG);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setTextAlign(TextAlignment.CENTER);
        for (double[] slot : tagSlots(shown, scale)) {
            Timeframe timeframe = Timeframe.values()[(int) slot[1]];
            Color colour = colour(timeframe);
            boolean dim = nearest != null && nearest != timeframe;
            double y = slot[0];
            graphics.setFill(dim ? colour.deriveColor(0, 1, 1, 0.35) : colour);
            graphics.fillRoundRect(4, y - 7, LEFT - 10, 14, 4, 4);
            graphics.setFill(Color.web(dim ? "#ffffff80" : "#ffffff"));
            graphics.fillText(timeframe.abbreviation(), 4 + (LEFT - 10) / 2, y);
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /**
     * Vertical line at the pointer with a dot on every line; for the highlighted line the exact
     * value sits on the price axis and the actual date on the time axis, both in the line's colour.
     * No floating box: the plot stays free.
     */
    private void drawCrosshair(GraphicsContext graphics, List<Timeframe> shown, Scale scale, Timeframe nearest) {
        double ratio = (mouseX - LEFT) / (scale.plotRight - LEFT);
        graphics.setStroke(axis);
        graphics.setLineWidth(1);
        graphics.setLineDashes(3, 3);
        graphics.strokeLine(snap(mouseX), TOP, snap(mouseX), scale.plotBottom);
        graphics.setLineDashes((double[]) null);
        for (Timeframe timeframe : shown) {
            Optional<TimeframePoint> point = analysis.nearest(timeframe, mode, ratio);
            if (point.isEmpty()) continue;
            graphics.setFill(colour(timeframe));
            graphics.fillOval(scale.x(point.get().x()) - 3, scale.y(point.get().value()) - 3, 6, 6);
        }
        drawSynchronisedMarkers(graphics, shown, scale, nearest, ratio);
        if (nearest == null) return;
        Optional<TimeframePoint> origin = analysis.nearest(nearest, mode, ratio);
        if (origin.isEmpty()) return;
        Color colour = colour(nearest);
        graphics.setFont(LABEL);
        // Value tag on the price axis.
        String value = mode.percent() ? String.format(Locale.GERMANY, "%+.1f %%", origin.get().value())
                : AxisTicks.priceFormat(2).format(origin.get().price().doubleValue());
        double y = Math.min(Math.max(scale.y(origin.get().value()), TOP + 8), scale.plotBottom - 8);
        graphics.setFill(colour);
        graphics.fillRoundRect(scale.plotRight + 2, y - 8, RIGHT - 4, 16, 3, 3);
        graphics.setFill(Color.WHITE);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.fillText(value, scale.plotRight + 8, y);
        // Date tag on the time axis.
        boolean intraday = nearest.intraday();
        String when = (intraday ? DATE_TIME : DATE).format(origin.get().time());
        double width = textWidth(when) + 12;
        double x = Math.min(Math.max(mouseX - width / 2, LEFT), scale.plotRight - width);
        graphics.setFill(colour);
        graphics.fillRoundRect(x, scale.plotBottom + 3, width, 16, 3, 3);
        graphics.setFill(Color.WHITE);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.fillText(when, x + width / 2, scale.plotBottom + 11);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /**
     * The hovered point's actual instant, marked on every other line at the candle that covers
     * it: a red open ring, so the line underneath stays visible and the long-term context of a
     * short-term point is obvious even though it sits elsewhere horizontally.
     */
    private void drawSynchronisedMarkers(GraphicsContext graphics, List<Timeframe> shown, Scale scale,
                                         Timeframe nearest, double ratio) {
        if (nearest == null) return;
        Optional<TimeframePoint> origin = analysis.nearest(nearest, mode, ratio);
        if (origin.isEmpty()) return;
        // Horizontal leg of the crosshair at the hovered point, so the rings are found along one line.
        double originY = snap(scale.y(origin.get().value()));
        graphics.setStroke(axis);
        graphics.setLineWidth(1);
        graphics.setLineDashes(3, 3);
        graphics.strokeLine(LEFT, originY, scale.plotRight, originY);
        graphics.setLineDashes((double[]) null);
        for (Timeframe timeframe : shown) {
            if (timeframe == nearest) continue;
            Optional<TimeframePoint> match = analysis.at(timeframe, mode, origin.get().time());
            if (match.isEmpty()) continue;
            double x = scale.x(match.get().x());
            double y = scale.y(match.get().value());
            // Halo in the background colour keeps the ring legible over the dimmed line, then the line's own colour.
            graphics.setStroke(background);
            graphics.setLineWidth(4);
            graphics.strokeOval(x - 5.5, y - 5.5, 11, 11);
            graphics.setStroke(colour(timeframe));
            graphics.setLineWidth(2);
            graphics.strokeOval(x - 5.5, y - 5.5, 11, 11);
        }
    }

    private Timeframe nearestLine(List<Timeframe> shown, Scale scale) {
        if (mouseX < LEFT) return tagAt(shown, scale);
        if (mouseX > scale.plotRight || mouseY < TOP || mouseY > scale.plotBottom) return null;
        double ratio = (mouseX - LEFT) / (scale.plotRight - LEFT);
        Timeframe best = null;
        double bestDistance = 18;
        for (Timeframe timeframe : shown) {
            Optional<TimeframePoint> point = analysis.nearest(timeframe, mode, ratio);
            if (point.isEmpty()) continue;
            double distance = Math.abs(scale.y(point.get().value()) - mouseY);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = timeframe;
            }
        }
        return best;
    }

    private void updateHover(Timeframe timeframe) {
        if (hovered != timeframe) {
            hovered = timeframe;
            onHover.accept(timeframe);
        }
    }

    private static double textWidth(String text) {
        javafx.scene.text.Text measure = new javafx.scene.text.Text(text);
        measure.setFont(LABEL);
        return measure.getLayoutBounds().getWidth();
    }

    private static double snap(double value) {
        return Math.round(value) + 0.5;
    }

    private record Scale(double minimum, double maximum, double plotRight, double plotBottom) {
        double x(double ratio) {
            return LEFT + ratio * (plotRight - LEFT);
        }

        double y(double value) {
            double padded = (maximum - minimum) * 0.05;
            double low = minimum - padded;
            double high = maximum + padded;
            return TOP + (high - value) / (high - low) * (plotBottom - TOP);
        }
    }
}
