package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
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
 * "Heute" on the right. The longest visible timeframe may be backed by a soft area. Hovering
 * highlights the nearest line and shows the actual date and price of every line at that spot.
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
    private final MultiTimeframeAnalysis analysis;
    private final Set<Timeframe> visible = EnumSet.allOf(Timeframe.class);
    private TimeframeMode mode = TimeframeMode.ABSOLUTE;
    private boolean areaForLongest = true;
    private String placeholder = "Kein Instrument ausgewählt";
    private double mouseX = -1;
    private double mouseY = -1;
    private Timeframe hovered;
    private Consumer<Timeframe> onHover = timeframe -> { };
    private Color background = Color.WHITE;
    private Color grid = Color.web("#eceef1");
    private Color axis = Color.web("#a0a4ab");
    private Color text = Color.web("#1f2328");
    private Color tooltipFill = Color.web("#ffffff", 0.94);

    public MultiTimeframeChart(MultiTimeframeAnalysis analysis) {
        this.analysis = analysis;
        getChildren().add(canvas);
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
        tooltipFill = dark ? Color.web("#1b1e23", 0.94) : Color.web("#ffffff", 0.94);
        draw();
    }

    @Override protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    // ── Rendering ──────────────────────────────────────────────

    private void draw() {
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
        drawGrid(graphics, scale);
        Timeframe nearest = nearestLine(shown, scale);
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

    private void drawPlaceholder(GraphicsContext graphics, double width, double height) {
        graphics.setFont(LABEL);
        graphics.setFill(axis);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(placeholder, width / 2, height / 2);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawGrid(GraphicsContext graphics, Scale scale) {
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
        String[] labels = {"Beginn", "25 %", "50 %", "75 %", "Heute"};
        for (int i = 0; i < labels.length; i++) {
            double x = snap(scale.x(i / 4.0));
            graphics.setStroke(grid);
            if (i > 0 && i < 4) graphics.strokeLine(x, TOP, x, scale.plotBottom);
            graphics.setTextAlign(i == 0 ? TextAlignment.LEFT : i == 4 ? TextAlignment.RIGHT : TextAlignment.CENTER);
            graphics.fillText(labels[i], x, scale.plotBottom + 6);
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawLine(GraphicsContext graphics, Timeframe timeframe, Scale scale, boolean dim, boolean area) {
        List<TimeframePoint> points = analysis.points(timeframe, mode);
        if (points.isEmpty()) return;
        Color colour = Color.web(timeframe.colour());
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

    /** Abbreviation tags at each line's start, pushed apart so they never overlap. */
    private void drawTags(GraphicsContext graphics, List<Timeframe> shown, Scale scale, Timeframe nearest) {
        List<double[]> slots = new ArrayList<>();
        for (Timeframe timeframe : shown) {
            List<TimeframePoint> points = analysis.points(timeframe, mode);
            if (points.isEmpty()) continue;
            slots.add(new double[] {scale.y(points.get(0).value()), timeframe.ordinal()});
        }
        slots.sort((a, b) -> Double.compare(a[0], b[0]));
        double previous = Double.NEGATIVE_INFINITY;
        for (double[] slot : slots) {
            slot[0] = Math.max(slot[0], previous + 15);
            previous = slot[0];
        }
        graphics.setFont(TAG);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setTextAlign(TextAlignment.CENTER);
        for (double[] slot : slots) {
            Timeframe timeframe = Timeframe.values()[(int) slot[1]];
            Color colour = Color.web(timeframe.colour());
            boolean dim = nearest != null && nearest != timeframe;
            double y = Math.min(Math.max(slot[0], TOP + 7), scale.plotBottom - 7);
            graphics.setFill(dim ? colour.deriveColor(0, 1, 1, 0.35) : colour);
            graphics.fillRoundRect(4, y - 7, LEFT - 10, 14, 4, 4);
            graphics.setFill(Color.web(dim ? "#ffffff80" : "#ffffff"));
            graphics.fillText(timeframe.abbreviation(), 4 + (LEFT - 10) / 2, y);
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawCrosshair(GraphicsContext graphics, List<Timeframe> shown, Scale scale, Timeframe nearest) {
        double ratio = (mouseX - LEFT) / (scale.plotRight - LEFT);
        graphics.setStroke(axis);
        graphics.setLineDashes(3, 3);
        graphics.strokeLine(snap(mouseX), TOP, snap(mouseX), scale.plotBottom);
        graphics.setLineDashes((double[]) null);
        List<String> lines = new ArrayList<>();
        List<Color> colours = new ArrayList<>();
        DecimalFormat price = AxisTicks.priceFormat(2);
        for (Timeframe timeframe : shown) {
            Optional<TimeframePoint> point = analysis.nearest(timeframe, mode, ratio);
            if (point.isEmpty()) continue;
            Color colour = Color.web(timeframe.colour());
            double y = scale.y(point.get().value());
            graphics.setFill(colour);
            graphics.fillOval(scale.x(point.get().x()) - 3, y - 3, 6, 6);
            boolean intraday = timeframe == Timeframe.ONE_DAY || timeframe == Timeframe.ONE_WEEK;
            String when = (intraday ? DATE_TIME : DATE).format(point.get().time());
            String value = mode.percent() ? String.format(Locale.GERMANY, "%+.1f %%", point.get().value())
                    : price.format(point.get().price().doubleValue());
            lines.add(timeframe.abbreviation() + "  " + when + "  " + value);
            colours.add(colour);
        }
        drawSynchronisedMarkers(graphics, shown, scale, nearest, ratio);
        if (lines.isEmpty()) return;
        graphics.setFont(LABEL);
        double boxWidth = 0;
        for (String line : lines) boxWidth = Math.max(boxWidth, textWidth(line));
        boxWidth += 16;
        double boxHeight = lines.size() * 15 + 8;
        double x = mouseX + 14 + boxWidth > scale.plotRight ? mouseX - 14 - boxWidth : mouseX + 14;
        double y = Math.min(TOP + 4, scale.plotBottom - boxHeight);
        graphics.setFill(tooltipFill);
        graphics.fillRoundRect(x, y, boxWidth, boxHeight, 5, 5);
        graphics.setStroke(axis);
        graphics.strokeRoundRect(x, y, boxWidth, boxHeight, 5, 5);
        graphics.setTextBaseline(VPos.TOP);
        for (int i = 0; i < lines.size(); i++) {
            Color colour = colours.get(i);
            Timeframe timeframe = shown.get(i);
            graphics.setFill(colour);
            graphics.fillOval(x + 6, y + 8 + i * 15, 6, 6);
            graphics.setFill(nearest == null || nearest == timeframe ? text : text.deriveColor(0, 1, 1, 0.55));
            graphics.fillText(lines.get(i), x + 16, y + 5 + i * 15);
        }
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
            graphics.setStroke(Color.web(timeframe.colour()));
            graphics.setLineWidth(2);
            graphics.strokeOval(x - 5.5, y - 5.5, 11, 11);
        }
    }

    private Timeframe nearestLine(List<Timeframe> shown, Scale scale) {
        if (mouseX < LEFT || mouseX > scale.plotRight || mouseY < TOP || mouseY > scale.plotBottom) return null;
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
