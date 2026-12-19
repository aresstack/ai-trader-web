package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Price and volume chart on a compressed trading-time axis.
 *
 * <p>Interaction follows the original AiTrader chart: the mouse wheel zooms the time axis,
 * over the price axis or with Shift it zooms the price axis; dragging pans; a double click
 * restores automatic scaling and the latest candles.
 *
 * <p>Drawings (trend lines, channels, marks) live in a {@link DrawingLayer}; a press on a drawing or
 * in drawing mode goes to the layer, everything else keeps the behaviour above.
 */
public final class CandleChart extends Region {
    private static final double LEFT = 8;
    private static final double RIGHT = 76;
    private double TOP = 42;
    private static final double BOTTOM = 24;
    private static final double VOLUME_SHARE = 0.22;
    private Color UP = Color.web("#1f9d61");
    private Color DOWN = Color.web("#d7433d");
    private Color LINE = Color.web("#3574f0");
    private Color background = Color.WHITE;
    private Color GRID = Color.web("#eeeeee");
    private Color AXIS = Color.web("#9e9e9e");
    private Color TEXT = Color.web("#424242");
    private Color CROSSHAIR = Color.web("#616161");
    private static final Font LABEL = Font.font("System", 11);
    private static final Font CAPTION = Font.font("System", FontWeight.BOLD, 12);

    private final Canvas canvas = new Canvas();
    private final ChartViewport viewport = new ChartViewport();
    private final ZoneId zone = ZoneId.systemDefault();
    private List<Candle> candles = Collections.emptyList();
    private ChartStyle style = ChartStyle.CANDLESTICK;
    private AggregationPeriod period = AggregationPeriod.FIVE_MINUTES;
    private boolean showVolume = true;
    private List<IndicatorResult> indicators = List.of();
    private String caption = "";
    private String placeholder = "Keine Daten.";
    private double mouseX = -1;
    private double mouseY = -1;
    private double dragX;
    private double dragY;
    private int dragFirst;
    private double dragMinimum;
    private double dragMaximum;
    private DragMode dragMode = DragMode.NONE;
    private Frame frame;
    private final DrawingLayer drawingLayer = new DrawingLayer(ChartDrawingTools.create());
    private com.aresstack.aitrader.analysis.drawing.TradingTimeAxis timeAxis;
    private com.aresstack.aitrader.analysis.drawing.ChartProjection projection;
    private java.util.function.BiConsumer<Double, Double> onDrawingMenu = (x, y) -> { };

    private enum DragMode { NONE, PAN, PRICE_SCALE, DRAWING }

    public CandleChart() {
        getChildren().add(canvas);
        setMinSize(220, 150);
        setFocusTraversable(true);
        canvas.setOnMouseMoved(this::track);
        canvas.setOnMouseExited(event -> {
            mouseX = -1;
            mouseY = -1;
            draw();
        });
        canvas.setOnScroll(this::scroll);
        canvas.setOnMousePressed(this::press);
        canvas.setOnMouseDragged(this::drag);
        canvas.setOnMouseReleased(event -> {
            if (dragMode == DragMode.DRAWING && projection != null) {
                drawingLayer.release(event.getX(), event.getY(), projection);
                draw();
            }
            dragMode = DragMode.NONE;
        });
        canvas.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                    && !drawingLayer.drawingMode() && drawingLayer.selected().isEmpty()) resetView();
        });
        canvas.setOnContextMenuRequested(event -> {
            if (projection == null || !inPriceArea(event.getX(), event.getY())) return;
            if (drawingLayer.selectAt(event.getX(), event.getY(), projection).isPresent()) {
                draw();
                onDrawingMenu.accept(event.getScreenX(), event.getScreenY());
                event.consume();
            }
        });
        setOnKeyPressed(event -> {
            if (handleKey(event.getCode())) event.consume();
        });
    }

    public void setCandles(List<Candle> values) {
        candles = Collections.unmodifiableList(new ArrayList<>(values));
        timeAxis = null;
        if (candles.isEmpty()) viewport.clear();
        else viewport.resize(candles.size());
        draw();
    }

    public void setStyle(ChartStyle value) {
        style = value == null ? ChartStyle.CANDLESTICK : value;
        draw();
    }

    public ChartStyle style() {
        return style;
    }

    public void setPeriod(AggregationPeriod value) {
        period = value == null ? AggregationPeriod.FIVE_MINUTES : value;
        timeAxis = null;
        draw();
    }

    public void setShowVolume(boolean value) {
        showVolume = value;
        draw();
    }

    /** Computed indicators for the current candles; overlays share the price scale, panes stack below. */
    public void setIndicators(List<IndicatorResult> values) {
        indicators = values == null ? List.of() : List.copyOf(values);
        draw();
    }

    public List<IndicatorResult> indicators() {
        return indicators;
    }

    public boolean showVolume() {
        return showVolume;
    }

    public void setCaption(String value) {
        caption = value == null ? "" : value;
        TOP = caption.isEmpty() ? 24 : 42;
        draw();
    }

    public void setPlaceholder(String value) {
        placeholder = value == null ? "" : value;
        draw();
    }

    /** Switch between the light and dark canvas palette. */
    public void setDark(boolean dark) {
        background = dark ? Color.web("#252930") : Color.WHITE;
        GRID = dark ? Color.web("#30353d") : Color.web("#eceef1");
        AXIS = dark ? Color.web("#6c7480") : Color.web("#a0a4ab");
        TEXT = dark ? Color.web("#e3e7ed") : Color.web("#1f2328");
        CROSSHAIR = dark ? Color.web("#989faa") : Color.web("#6c707e");
        UP = dark ? Color.web("#35b88a") : Color.web("#1f9d61");
        DOWN = dark ? Color.web("#e06464") : Color.web("#d7433d");
        LINE = dark ? Color.web("#528bdb") : Color.web("#3574f0");
        draw();
    }

    /** Drawings of this chart: model access, tool selection and change notifications. */
    public DrawingLayer drawings() {
        return drawingLayer;
    }

    /** Repaint after the drawing layer changed outside a mouse gesture, e.g. from a menu. */
    public void refresh() {
        draw();
    }

    /** Called with screen coordinates when a drawing is right-clicked; the drawing is selected. */
    public void setOnDrawingMenu(java.util.function.BiConsumer<Double, Double> handler) {
        onDrawingMenu = handler == null ? (x, y) -> { } : handler;
    }

    /** Projection of the last rendering pass, or {@code null} without candles; for tests and tools. */
    public com.aresstack.aitrader.analysis.drawing.ChartProjection projection() {
        return projection;
    }

    public void resetView() {
        viewport.showLatest();
        draw();
    }

    @Override protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    // ── Interaction ────────────────────────────────────────────

    private void track(MouseEvent event) {
        mouseX = event.getX();
        mouseY = event.getY();
        if (projection != null) {
            drawingLayer.hover(mouseX, mouseY, projection);
            canvas.setCursor(inPriceArea(mouseX, mouseY) ? drawingLayer.cursor(mouseX, mouseY, projection)
                    : javafx.scene.Cursor.DEFAULT);
        }
        draw();
    }

    private boolean inPriceArea(double x, double y) {
        return frame != null && x >= LEFT && x < frame.plotRight && y >= TOP && y <= frame.priceBottom;
    }

    private void scroll(ScrollEvent event) {
        if (frame == null || event.getDeltaY() == 0) return;
        boolean zoomIn = event.getDeltaY() > 0;
        if (event.isShiftDown() || event.getX() > frame.plotRight) {
            double anchor = event.getY() <= frame.priceBottom ? frame.price(event.getY()) : frame.center();
            viewport.zoomPrice(zoomIn ? 0.85 : 1 / 0.85, anchor, frame.minimum, frame.maximum);
        } else {
            viewport.zoomTime(zoomIn ? 0.8 : 1.25, (event.getX() - LEFT) / frame.plotWidth());
        }
        draw();
        event.consume();
    }

    private void press(MouseEvent event) {
        requestFocus();
        if (event.getButton() != MouseButton.PRIMARY || frame == null) return;
        if (projection != null && inPriceArea(event.getX(), event.getY())
                && drawingLayer.press(event.getX(), event.getY(), projection)) {
            dragMode = DragMode.DRAWING;
            draw();
            return;
        }
        dragX = event.getX();
        dragY = event.getY();
        dragFirst = viewport.first();
        dragMinimum = frame.minimum;
        dragMaximum = frame.maximum;
        dragMode = event.getX() > frame.plotRight ? DragMode.PRICE_SCALE : DragMode.PAN;
    }

    private void drag(MouseEvent event) {
        if (!event.isPrimaryButtonDown() || frame == null || candles.isEmpty()) return;
        if (dragMode == DragMode.DRAWING) {
            if (projection != null) drawingLayer.drag(event.getX(), event.getY(), projection);
            mouseX = event.getX();
            mouseY = event.getY();
            draw();
            return;
        }
        double dy = event.getY() - dragY;
        if (dragMode == DragMode.PRICE_SCALE) {
            double factor = Math.exp(dy / 150);
            viewport.zoomPrice(factor, (dragMinimum + dragMaximum) / 2, dragMinimum, dragMaximum);
        } else if (dragMode == DragMode.PAN) {
            int shift = (int) Math.round((event.getX() - dragX) / frame.step);
            viewport.panCandles(dragFirst - shift - viewport.first());
            if (viewport.manualPrice() || Math.abs(dy) > 12) {
                double perPixel = (dragMaximum - dragMinimum) / Math.max(1, frame.priceBottom - TOP);
                viewport.panPrice(dy * perPixel, dragMinimum, dragMaximum);
            }
        }
        mouseX = event.getX();
        mouseY = event.getY();
        draw();
    }

    private boolean handleKey(KeyCode code) {
        switch (code) {
            case LEFT -> viewport.panCandles(-Math.max(1, viewport.count() / 10));
            case RIGHT -> viewport.panCandles(Math.max(1, viewport.count() / 10));
            case PLUS, ADD, UP -> viewport.zoomTime(0.8, 1);
            case MINUS, SUBTRACT, DOWN -> viewport.zoomTime(1.25, 1);
            case ESCAPE -> {
                if (!drawingLayer.cancel()) viewport.showLatest();
            }
            case DELETE, BACK_SPACE -> {
                if (!drawingLayer.deleteSelected()) return false;
            }
            case HOME -> viewport.showLatest();
            default -> { return false; }
        }
        draw();
        return true;
    }

    // ── Rendering ──────────────────────────────────────────────

    private void draw() {
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, height);
        graphics.setFont(LABEL);
        frame = null;
        projection = null;
        if (width < 150 || height < 120) return;
        if (candles.isEmpty() || viewport.count() == 0) {
            drawPlaceholder(graphics, width, height);
            return;
        }
        frame = Frame.of(candles, viewport, width, height, showVolume, TOP, indicators);
        drawGrid(graphics);
        drawSeries(graphics);
        drawOverlays(graphics);
        drawDrawings(graphics);
        drawPanes(graphics);
        if (showVolume) drawVolume(graphics);
        drawTimeAxis(graphics, height);
        drawLastPrice(graphics);
        drawCrosshair(graphics, height);
        drawHeader(graphics);
    }

    private void drawPlaceholder(GraphicsContext graphics, double width, double height) {
        graphics.setFill(TEXT);
        graphics.setFont(CAPTION);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.TOP);
        if (!caption.isEmpty()) graphics.fillText(caption, LEFT, 6);
        graphics.setFont(LABEL);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.setFill(AXIS);
        graphics.fillText(placeholder, width / 2, height / 2);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawGrid(GraphicsContext graphics) {
        AxisTicks ticks = AxisTicks.between(frame.minimum, frame.maximum,
                Math.max(2, (int) ((frame.priceBottom - TOP) / 45)));
        frame.priceFormat = AxisTicks.priceFormat(ticks.decimals());
        graphics.setLineWidth(1);
        graphics.setTextBaseline(VPos.CENTER);
        for (double value : ticks.values()) {
            double y = snap(frame.y(value));
            graphics.setStroke(GRID);
            graphics.strokeLine(LEFT, y, frame.plotRight, y);
            graphics.setStroke(AXIS);
            graphics.strokeLine(frame.plotRight, y, frame.plotRight + 4, y);
            graphics.setFill(TEXT);
            graphics.fillText(frame.priceFormat.format(value), frame.plotRight + 7, y);
        }
        graphics.setStroke(AXIS);
        graphics.strokeLine(snap(frame.plotRight), TOP, snap(frame.plotRight), frame.volumeBottom);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawSeries(GraphicsContext graphics) {
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, frame.plotWidth(), frame.priceBottom - TOP);
        graphics.clip();
        switch (style) {
            case CANDLESTICK -> drawCandles(graphics);
            case BAR -> drawBars(graphics);
            case LINE -> drawLine(graphics, false);
            case STEP -> drawLine(graphics, true);
            case MOUNTAIN -> drawMountain(graphics);
            case DOT -> drawDots(graphics);
        }
        graphics.restore();
    }

    private void drawCandles(GraphicsContext graphics) {
        double body = Math.max(1, frame.step * 0.65);
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double x = frame.x(i);
            double openY = frame.y(candle.open().doubleValue());
            double closeY = frame.y(candle.close().doubleValue());
            Color color = rising(candle) ? UP : DOWN;
            graphics.setStroke(color);
            graphics.setFill(color);
            graphics.strokeLine(snap(x), frame.y(candle.high().doubleValue()), snap(x), frame.y(candle.low().doubleValue()));
            graphics.fillRect(x - body / 2, Math.min(openY, closeY), body, Math.max(1, Math.abs(openY - closeY)));
        }
    }

    private void drawBars(GraphicsContext graphics) {
        double tick = Math.max(1, frame.step * 0.35);
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double x = snap(frame.x(i));
            graphics.setStroke(rising(candle) ? UP : DOWN);
            graphics.strokeLine(x, frame.y(candle.high().doubleValue()), x, frame.y(candle.low().doubleValue()));
            double openY = snap(frame.y(candle.open().doubleValue()));
            double closeY = snap(frame.y(candle.close().doubleValue()));
            graphics.strokeLine(x - tick, openY, x, openY);
            graphics.strokeLine(x, closeY, x + tick, closeY);
        }
    }

    private void drawLine(GraphicsContext graphics, boolean step) {
        graphics.setStroke(LINE);
        graphics.setLineWidth(1.5);
        graphics.beginPath();
        for (int i = 0; i < frame.count; i++) {
            double x = frame.x(i);
            double y = frame.y(candles.get(frame.first + i).close().doubleValue());
            if (i == 0) graphics.moveTo(x, y);
            else if (step) {
                graphics.lineTo(x, frame.y(candles.get(frame.first + i - 1).close().doubleValue()));
                graphics.lineTo(x, y);
            } else graphics.lineTo(x, y);
        }
        graphics.stroke();
        graphics.setLineWidth(1);
    }

    private void drawMountain(GraphicsContext graphics) {
        graphics.beginPath();
        graphics.moveTo(frame.x(0), frame.priceBottom);
        for (int i = 0; i < frame.count; i++) {
            graphics.lineTo(frame.x(i), frame.y(candles.get(frame.first + i).close().doubleValue()));
        }
        graphics.lineTo(frame.x(frame.count - 1), frame.priceBottom);
        graphics.closePath();
        graphics.setFill(LINE.deriveColor(0, 1, 1, 0.18));
        graphics.fill();
        drawLine(graphics, false);
    }

    private void drawDots(GraphicsContext graphics) {
        double radius = Math.max(1.5, Math.min(3, frame.step * 0.25));
        graphics.setFill(LINE);
        for (int i = 0; i < frame.count; i++) {
            double y = frame.y(candles.get(frame.first + i).close().doubleValue());
            graphics.fillOval(frame.x(i) - radius, y - radius, radius * 2, radius * 2);
        }
    }

    private void drawVolume(GraphicsContext graphics) {
        graphics.setStroke(AXIS);
        graphics.strokeLine(LEFT, snap(frame.volumeTop - 3), frame.plotRight, snap(frame.volumeTop - 3));
        if (frame.volumeMaximum <= 0) return;
        double body = Math.max(1, frame.step * 0.65);
        double height = frame.volumeBottom - frame.volumeTop;
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double barHeight = candle.volume().doubleValue() / frame.volumeMaximum * height;
            graphics.setFill((rising(candle) ? UP : DOWN).deriveColor(0, 1, 1, 0.55));
            graphics.fillRect(frame.x(i) - body / 2, frame.volumeBottom - barHeight, body, barHeight);
        }
        graphics.setFill(TEXT);
        graphics.setTextBaseline(VPos.TOP);
        graphics.fillText(AxisTicks.compactVolume(frame.volumeMaximum), frame.plotRight + 7, frame.volumeTop);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawTimeAxis(GraphicsContext graphics, double height) {
        boolean daily = period == AggregationPeriod.ONE_DAY;
        List<TimeTicks.Tick> ticks = TimeTicks.select(candles, frame.first, frame.count, frame.step, 90, daily, zone);
        graphics.setStroke(AXIS);
        graphics.strokeLine(LEFT, snap(frame.volumeBottom), frame.plotRight, snap(frame.volumeBottom));
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.TOP);
        for (TimeTicks.Tick tick : ticks) {
            double x = snap(frame.x(tick.index() - frame.first));
            if (tick.newDay()) {
                graphics.setStroke(AXIS);
                graphics.setLineDashes(3, 3);
                graphics.strokeLine(x, TOP, x, frame.volumeBottom);
                graphics.setLineDashes((double[]) null);
            } else if (!tick.label().isEmpty()) {
                graphics.setStroke(GRID);
                graphics.strokeLine(x, TOP, x, frame.priceBottom);
            }
            if (!tick.label().isEmpty()) {
                double half = textWidth(tick.label()) / 2;
                graphics.setFill(TEXT);
                graphics.fillText(tick.label(), Math.max(LEFT + half, Math.min(frame.plotRight - half, x)),
                        frame.volumeBottom + 5);
            }
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawLastPrice(GraphicsContext graphics) {
        Candle last = candles.get(candles.size() - 1);
        double value = last.close().doubleValue();
        double y = frame.y(value);
        if (y < TOP || y > frame.priceBottom) return;
        Color color = rising(last) ? UP : DOWN;
        graphics.setStroke(color);
        graphics.setLineDashes(2, 3);
        graphics.strokeLine(LEFT, snap(y), frame.plotRight, snap(y));
        graphics.setLineDashes((double[]) null);
        axisLabel(graphics, frame.priceFormat.format(value), y, color);
    }

    private void drawCrosshair(GraphicsContext graphics, double height) {
        if (mouseX < LEFT || mouseX >= frame.plotRight || mouseY < TOP || mouseY > frame.volumeBottom) return;
        int index = hoveredIndex();
        double x = snap(frame.x(index));
        graphics.setStroke(CROSSHAIR);
        graphics.setLineDashes(4, 4);
        graphics.strokeLine(x, TOP, x, frame.volumeBottom);
        Frame.Pane hoveredPane = frame.paneAt(mouseY);
        if (mouseY <= frame.priceBottom || hoveredPane != null) graphics.strokeLine(LEFT, snap(mouseY), frame.plotRight, snap(mouseY));
        graphics.setLineDashes((double[]) null);
        if (mouseY <= frame.priceBottom) axisLabel(graphics, frame.priceFormat.format(frame.price(mouseY)), mouseY, CROSSHAIR);
        else if (hoveredPane != null) axisLabel(graphics, hoveredPane.format(hoveredPane.value(mouseY)), mouseY, CROSSHAIR);
        String time = TimeTicks.crosshairLabel(candles.get(frame.first + index), period == AggregationPeriod.ONE_DAY, zone);
        double labelWidth = textWidth(time) + 10;
        double left = Math.max(LEFT, Math.min(frame.plotRight - labelWidth, x - labelWidth / 2));
        graphics.setFill(CROSSHAIR);
        graphics.fillRect(left, frame.volumeBottom + 2, labelWidth, 17);
        graphics.setFill(Color.WHITE);
        graphics.setTextBaseline(VPos.TOP);
        graphics.fillText(time, left + 5, frame.volumeBottom + 4);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawHeader(GraphicsContext graphics) {
        graphics.setFill(background);
        graphics.fillRect(0, 0, canvas.getWidth(), TOP - 2);
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFill(TEXT);
        graphics.setFont(CAPTION);
        graphics.fillText(caption, LEFT, 4);
        graphics.setFont(LABEL);
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        graphics.fillText(ohlcv(index), LEFT, caption.isEmpty() ? 5 : 22);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private String ohlcv(int index) {
        Candle candle = candles.get(index);
        DecimalFormat format = frame.priceFormat;
        String text = TimeTicks.crosshairLabel(candle, period == AggregationPeriod.ONE_DAY, zone)
                + "   O " + format.format(candle.open()) + "   H " + format.format(candle.high())
                + "   L " + format.format(candle.low()) + "   C " + format.format(candle.close())
                + "   V " + AxisTicks.compactVolume(candle.volume().doubleValue());
        if (index > 0) {
            BigDecimal previous = candles.get(index - 1).close();
            if (previous.signum() != 0) {
                BigDecimal change = candle.close().subtract(previous).multiply(BigDecimal.valueOf(100))
                        .divide(previous, MathContext.DECIMAL64);
                text += String.format(java.util.Locale.GERMANY, "   %+.2f %%", change.doubleValue());
            }
        }
        return text;
    }

    // ── Drawings ───────────────────────────────────────────────

    private void drawDrawings(GraphicsContext graphics) {
        if (frame.priceBottom - TOP < 10 || frame.maximum <= frame.minimum) return;
        if (timeAxis == null) timeAxis = new com.aresstack.aitrader.analysis.drawing.TradingTimeAxis(
                increasingTimes(candles), com.aresstack.aitrader.analysis.drawing.TradingTimeAxis.duration(period));
        DecimalFormat format = frame.priceFormat;
        projection = new com.aresstack.aitrader.analysis.drawing.LinearChartProjection(timeAxis, candles, LEFT,
                frame.plotRight, TOP, frame.priceBottom, frame.first, frame.step, frame.minimum, frame.maximum, format::format);
        drawingLayer.render(graphics, projection, LINE, background);
    }

    /** Candle times made strictly increasing; providers occasionally repeat a timestamp. */
    private static List<java.time.Instant> increasingTimes(List<Candle> candles) {
        List<java.time.Instant> times = new ArrayList<>(candles.size());
        java.time.Instant previous = null;
        for (Candle candle : candles) {
            java.time.Instant time = candle.time();
            if (previous != null && !time.isAfter(previous)) time = previous.plusMillis(1);
            times.add(time);
            previous = time;
        }
        return times;
    }

    // ── Indicators ─────────────────────────────────────────────

    /** Price-scale indicators drawn over the series, plus a legend with their current values. */
    private void drawOverlays(GraphicsContext graphics) {
        List<IndicatorResult> overlays = indicators.stream().filter(result -> result.placement() == IndicatorPlacement.OVERLAY
                && !result.lines().isEmpty()).toList();
        if (overlays.isEmpty()) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, frame.plotWidth(), frame.priceBottom - TOP);
        graphics.clip();
        for (IndicatorResult result : overlays) {
            int instance = IndicatorColours.instance(indicators, result);
            IndicatorLine upper = result.line("upper").orElse(null);
            IndicatorLine lower = result.line("lower").orElse(null);
            if (upper != null && lower != null) fillBand(graphics, upper, lower, frame::y,
                    IndicatorColours.of(result.spec().type(), "upper", instance).deriveColor(0, 1, 1, 0.10));
            for (IndicatorLine line : result.lines()) {
                strokeLine(graphics, line, frame::y, IndicatorColours.of(result.spec().type(), line.key(), instance),
                        line.style() == IndicatorLine.Style.BAND ? 1.0 : 1.5);
            }
        }
        graphics.restore();
        // Legend: name and value at the hovered or latest candle, each in its own colour.
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        double x = LEFT + 4;
        double y = TOP + 4;
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFont(LABEL);
        for (IndicatorResult result : overlays) {
            int instance = IndicatorColours.instance(indicators, result);
            IndicatorLine primary = result.lines().get(result.lines().size() > 1 && result.line("middle").isPresent() ? 1 : 0);
            double value = primary.at(index);
            if (result.spec().type() == com.aresstack.aitrader.analysis.indicator.IndicatorType.SUPERTREND) {
                double up = result.line("up").map(line -> line.at(index)).orElse(Double.NaN);
                value = Double.isNaN(up) ? result.line("down").map(line -> line.at(index)).orElse(Double.NaN) : up;
            }
            String text = result.spec().label() + (Double.isNaN(value) ? "" : "  " + frame.priceFormat.format(value));
            graphics.setFill(IndicatorColours.of(result.spec().type(), primary.key(), instance));
            graphics.fillText(text, x, y);
            x += textWidth(text) + 14;
        }
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** One synchronised pane per oscillator: own scale, guides, lines or histogram, read-out. */
    private void drawPanes(GraphicsContext graphics) {
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        for (Frame.Pane pane : frame.panes) {
            graphics.setStroke(AXIS);
            graphics.strokeLine(LEFT, snap(pane.top - 4), frame.plotRight, snap(pane.top - 4));
            graphics.setLineWidth(1);
            for (double guide : pane.result.spec().type().guides()) {
                if (guide < pane.minimum || guide > pane.maximum) continue;
                double y = snap(pane.y(guide));
                graphics.setStroke(GRID);
                graphics.setLineDashes(3, 3);
                graphics.strokeLine(LEFT, y, frame.plotRight, y);
                graphics.setLineDashes((double[]) null);
            }
            graphics.save();
            graphics.beginPath();
            graphics.rect(LEFT, pane.top, frame.plotWidth(), pane.bottom - pane.top);
            graphics.clip();
            int instance = IndicatorColours.instance(indicators, pane.result);
            for (IndicatorLine line : pane.result.lines()) {
                Color colour = IndicatorColours.of(pane.result.spec().type(), line.key(), instance);
                if (line.style() == IndicatorLine.Style.HISTOGRAM) {
                    double zero = pane.y(0);
                    double body = Math.max(1, frame.step * 0.6);
                    for (int i = 0; i < frame.count; i++) {
                        double value = line.at(frame.first + i);
                        if (Double.isNaN(value)) continue;
                        double y = pane.y(value);
                        graphics.setFill((value >= 0 ? UP : DOWN).deriveColor(0, 1, 1, 0.7));
                        graphics.fillRect(frame.x(i) - body / 2, Math.min(y, zero), body, Math.max(1, Math.abs(zero - y)));
                    }
                } else {
                    strokeLine(graphics, line, pane::y, colour, 1.3);
                }
            }
            graphics.restore();
            // Axis: range ends; read-out: name and values at the hovered or latest candle.
            graphics.setFill(TEXT);
            graphics.setTextBaseline(VPos.TOP);
            graphics.fillText(pane.format(pane.maximum), frame.plotRight + 7, pane.top);
            graphics.setTextBaseline(VPos.BOTTOM);
            graphics.fillText(pane.format(pane.minimum), frame.plotRight + 7, pane.bottom);
            graphics.setTextBaseline(VPos.TOP);
            double x = LEFT + 4;
            String name = pane.result.spec().label();
            graphics.setFill(TEXT);
            graphics.fillText(name, x, pane.top + 2);
            x += textWidth(name) + 10;
            for (IndicatorLine line : pane.result.lines()) {
                double value = line.at(index);
                if (Double.isNaN(value)) continue;
                String text = pane.format(value);
                graphics.setFill(IndicatorColours.of(pane.result.spec().type(), line.key(), instance));
                graphics.fillText(text, x, pane.top + 2);
                x += textWidth(text) + 10;
            }
            graphics.setTextBaseline(VPos.BASELINE);
        }
    }

    private void strokeLine(GraphicsContext graphics, IndicatorLine line, java.util.function.DoubleUnaryOperator scale,
                            Color colour, double width) {
        graphics.setStroke(colour);
        graphics.setLineWidth(width);
        if (line.style() == IndicatorLine.Style.DASHED) graphics.setLineDashes(4, 3);
        graphics.beginPath();
        boolean pen = false;
        for (int i = 0; i < frame.count; i++) {
            double value = line.at(frame.first + i);
            if (Double.isNaN(value)) {
                pen = false;
                continue;
            }
            double x = frame.x(i);
            double y = scale.applyAsDouble(value);
            if (pen) graphics.lineTo(x, y);
            else graphics.moveTo(x, y);
            pen = true;
        }
        graphics.stroke();
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1);
    }

    private void fillBand(GraphicsContext graphics, IndicatorLine upper, IndicatorLine lower,
                          java.util.function.DoubleUnaryOperator scale, Color fill) {
        graphics.setFill(fill);
        graphics.beginPath();
        boolean started = false;
        int last = -1;
        for (int i = 0; i < frame.count; i++) {
            double value = upper.at(frame.first + i);
            if (Double.isNaN(value) || Double.isNaN(lower.at(frame.first + i))) continue;
            if (!started) graphics.moveTo(frame.x(i), scale.applyAsDouble(value));
            else graphics.lineTo(frame.x(i), scale.applyAsDouble(value));
            started = true;
            last = i;
        }
        if (!started) return;
        for (int i = last; i >= 0; i--) {
            double value = lower.at(frame.first + i);
            if (Double.isNaN(value)) continue;
            graphics.lineTo(frame.x(i), scale.applyAsDouble(value));
        }
        graphics.closePath();
        graphics.fill();
    }

    private void axisLabel(GraphicsContext graphics, String text, double y, Color background) {
        graphics.setFill(background);
        graphics.fillRect(frame.plotRight + 1, y - 8, RIGHT - 2, 16);
        graphics.setFill(Color.WHITE);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(text, frame.plotRight + 7, y);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private static double textWidth(String text) {
        Text measure = new Text(text);
        measure.setFont(LABEL);
        return measure.getLayoutBounds().getWidth();
    }

    private int hoveredIndex() {
        return Math.max(0, Math.min(frame.count - 1, (int) ((mouseX - LEFT) / frame.step)));
    }

    private static boolean rising(Candle candle) {
        return candle.close().compareTo(candle.open()) >= 0;
    }

    private static double snap(double value) {
        return Math.floor(value) + 0.5;
    }

    /** Geometry and value ranges of one rendering pass. */
    private static final class Frame {
        int first;
        int count;
        double step;
        double plotRight;
        double priceBottom;
        double volumeTop;
        double volumeBottom;
        double minimum;
        double maximum;
        double volumeMaximum;
        DecimalFormat priceFormat = AxisTicks.priceFormat(2);
        List<Pane> panes = new ArrayList<>();

        double top;

        /** A synchronised indicator pane with its own value scale. */
        static final class Pane {
            final IndicatorResult result;
            double top;
            double bottom;
            double minimum;
            double maximum;
            DecimalFormat format = AxisTicks.priceFormat(2);

            Pane(IndicatorResult result) {
                this.result = result;
            }

            double y(double value) {
                return top + (maximum - value) / (maximum - minimum) * (bottom - top);
            }

            double value(double y) {
                return maximum - (y - top) / (bottom - top) * (maximum - minimum);
            }

            String format(double value) {
                return Math.abs(maximum) >= 100_000 ? AxisTicks.compactVolume(value) : format.format(value);
            }
        }

        Pane paneAt(double y) {
            for (Pane pane : panes) {
                if (y >= pane.top && y <= pane.bottom) return pane;
            }
            return null;
        }

        static Frame of(List<Candle> candles, ChartViewport viewport, double width, double height,
                        boolean showVolume, double top, List<IndicatorResult> indicators) {
            Frame frame = new Frame();
            frame.top = top;
            frame.first = viewport.first();
            frame.count = viewport.count();
            frame.plotRight = width - RIGHT;
            frame.step = frame.plotWidth() / frame.count;
            frame.volumeBottom = height - BOTTOM;
            double plotHeight = frame.volumeBottom - top;
            frame.volumeTop = showVolume ? frame.volumeBottom - (plotHeight * VOLUME_SHARE - 3) : frame.volumeBottom;
            for (IndicatorResult result : indicators) {
                if (result.placement() == IndicatorPlacement.PANE && !result.lines().isEmpty()) frame.panes.add(new Pane(result));
            }
            // Panes stack above the volume; the price keeps at least 40 % of the height.
            double cursor = showVolume ? frame.volumeTop - 9 : frame.volumeBottom;
            if (!frame.panes.isEmpty()) {
                double available = cursor - top - plotHeight * 0.4;
                double paneHeight = Math.max(36, Math.min(110, available / frame.panes.size() - 9));
                for (int i = frame.panes.size() - 1; i >= 0; i--) {
                    Pane pane = frame.panes.get(i);
                    pane.bottom = cursor;
                    pane.top = cursor - paneHeight;
                    cursor = pane.top - 9;
                }
            }
            frame.priceBottom = cursor - (cursor < frame.volumeBottom ? 6 : 0);
            frame.scale(candles, viewport);
            for (Pane pane : frame.panes) frame.scalePane(pane);
            return frame;
        }

        private void scalePane(Pane pane) {
            double[] fixed = pane.result.spec().type().fixedRange();
            double low = Double.POSITIVE_INFINITY;
            double high = Double.NEGATIVE_INFINITY;
            if (fixed != null) {
                low = fixed[0];
                high = fixed[1];
            } else {
                for (IndicatorLine line : pane.result.lines()) {
                    for (int i = first; i < first + count; i++) {
                        double value = line.at(i);
                        if (Double.isNaN(value)) continue;
                        low = Math.min(low, value);
                        high = Math.max(high, value);
                    }
                }
                for (double guide : pane.result.spec().type().guides()) {
                    low = Math.min(low, guide);
                    high = Math.max(high, guide);
                }
                if (low == Double.POSITIVE_INFINITY) {
                    low = 0;
                    high = 1;
                }
                double padding = (high - low) * 0.08;
                if (padding == 0) padding = Math.max(Math.abs(high) * 0.01, 0.5);
                low -= padding;
                high += padding;
            }
            pane.minimum = low;
            pane.maximum = high;
            double span = high - low;
            pane.format = AxisTicks.priceFormat(span < 5 ? 2 : span < 100 ? 1 : 0);
        }

        private void scale(List<Candle> candles, ChartViewport viewport) {
            double low = Double.POSITIVE_INFINITY;
            double high = Double.NEGATIVE_INFINITY;
            for (int i = first; i < first + count; i++) {
                Candle candle = candles.get(i);
                low = Math.min(low, candle.low().doubleValue());
                high = Math.max(high, candle.high().doubleValue());
                volumeMaximum = Math.max(volumeMaximum, candle.volume().doubleValue());
            }
            if (viewport.manualPrice()) {
                low = viewport.priceMinimum();
                high = viewport.priceMaximum();
            } else {
                double padding = (high - low) * 0.06;
                if (padding == 0) padding = Math.max(Math.abs(high) * 0.005, 0.01);
                low -= padding;
                high += padding;
            }
            minimum = low;
            maximum = high;
        }

        double plotWidth() {
            return Math.max(1, plotRight - LEFT);
        }

        double x(int offset) {
            return LEFT + (offset + 0.5) * step;
        }

        double y(double price) {
            return top + (maximum - price) / (maximum - minimum) * (priceBottom - top);
        }

        double price(double y) {
            return maximum - (y - top) / (priceBottom - top) * (maximum - minimum);
        }

        double center() {
            return (minimum + maximum) / 2;
        }
    }
}
