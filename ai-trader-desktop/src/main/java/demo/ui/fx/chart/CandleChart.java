package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.domain.OrderDraft;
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
 * <p>The mouse wheel zooms the time axis and keeps the candle under the mouse in place. With Ctrl
 * it zooms both axes, with Alt or over the price axis only the price axis, with Shift it moves the
 * window sideways. Dragging moves the plot in every direction like a sheet of paper; a double click
 * or Home shows the latest candles and fits the prices once.
 * Zooming or moving the time axis never changes the price axis, in a freshly opened chart as
 * little as later: the range is held from the first movement on and fitted anew only on request
 * (double click, Home) or for another series. A held range gives way only to the latest price, so
 * a running price never leaves the picture; once the user has moved or scaled the prices, not even that.
 *
 * <p>Drawings (trend lines, channels, marks) live in a {@link DrawingLayer}; a press on a drawing or
 * in drawing mode goes to the layer, everything else keeps the behaviour above.
 */
public final class CandleChart extends Region {
    private static final double PAD = 8;
    /** Left edge of the plot; wider while a synchronised pane below needs room for its row names. */
    private double LEFT = PAD;
    static final double RIGHT = 76;
    private double TOP = 42;
    private static final double BOTTOM = 24;
    private static final double VOLUME_SHARE = 0.22;
    /** Widest slot per candle in pixels; a chart with few candles leaves the rest of the plot empty. */
    static final double MAX_STEP = 48;
    private Color UP = Color.web("#1f9d61");
    private Color DOWN = Color.web("#d7433d");
    private Color LINE = Color.web("#3574f0");
    private Color background = Color.WHITE;
    private Color GRID = Color.web("#eeeeee");
    private Color AXIS = Color.web("#9e9e9e");
    private Color TEXT = Color.web("#424242");
    private Color CROSSHAIR = Color.web("#616161");
    private Color ENTRY = Color.web("#b7791f");
    private Color TOOLTIP = Color.web("#ffffff");
    static final Font LABEL = Font.font("System", 11);
    private static final Font CAPTION = Font.font("System", FontWeight.BOLD, 12);

    /** The picture itself: series, axes, indicators, drawings, markers. Repainted when one of them changes. */
    private final Canvas canvas = new Canvas();
    /** What follows the mouse: crosshair, read-outs, marker details. Lies on top, so moving the mouse never repaints the picture. */
    private final Canvas overlay = new Canvas();
    /**
     * What of the patterns answers the mouse: symbols, candlestick markers and the clear lines of the
     * formations pointed at. Between picture and crosshair, so pointing at a pattern repaints only this.
     */
    private final Canvas patternCanvas = new Canvas();
    private boolean patternDirty = true;
    private long patternPasses;
    private final FramePaint painter = new FramePaint(this::paint);
    private boolean sceneDirty = true;
    private boolean hoverDirty = true;
    private TimeView reported;
    private long scenePasses;
    private long hoverPasses;
    private final ChartViewport viewport = new ChartViewport();
    /** What mouse and keys do in the chart, one line each; shown on request in the chart's settings menu. */
    public static final List<String> HELP = List.of(
            "Mausrad: Zeitachse an der Maus zoomen",
            "Strg + Mausrad: beide Achsen zoomen",
            "Alt + Mausrad oder Mausrad über der Preisachse: Preisachse zoomen",
            "Umschalt + Mausrad: nach links und rechts schieben",
            "Ziehen: in alle Richtungen verschieben",
            "Rechte Maustaste ziehen: verschieben, auch mit gewähltem Zeichenwerkzeug",
            "Preisachse ziehen: Preisachse strecken und stauchen",
            "Doppelklick oder Pos1: neueste Kerzen zeigen und neu einpassen",
            "Rechtsklick: was bei diesem Kurs möglich ist",
            "Preislinie ziehen (Alarm, Order, Stopp, Ziel): verschieben, Esc bricht ab",
            "Klick auf eine Marke an der Zeitachse: Ereignis öffnen",
            "Umschalt + Ziehen: Zeitraum für die Indexbeiträge markieren");
    /** The arrow in the corner between the axes: folds the area under the price (volume and indicator panes) away and back. */
    private final javafx.scene.control.Label lowerFold = new javafx.scene.control.Label();
    private final javafx.scene.control.Tooltip lowerFoldTip = new javafx.scene.control.Tooltip();
    private String lowerFoldLook = "";
    private boolean lowerCollapsed;
    private java.util.function.Consumer<Readout> onReadout;
    private boolean namesOutside;
    private boolean readoutOutside;
    private Readout lastReadout;
    /** Whether any candle carries a turnover; an index has none and its volume area takes no room. */
    private boolean hasVolume;
    private java.util.function.Consumer<Boolean> onLowerCollapsed = collapsed -> { };
    private boolean printing;
    private final ZoneId zone = ZoneId.systemDefault();
    private List<Candle> candles = Collections.emptyList();
    private ChartStyle style = ChartStyle.CANDLESTICK;
    private AggregationPeriod period = AggregationPeriod.FIVE_MINUTES;
    private boolean showVolume = true;
    private List<IndicatorResult> indicators = List.of();
    private java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, Color> indicatorColours = java.util.Map.of();
    private List<TradeMarker> tradeMarkers = List.of();
    /** Edge hints of off-screen lines from the last pass: marker and tag bounds {left, top, right, bottom}. */
    private final List<java.util.Map.Entry<TradeMarker, double[]>> edgeTags = new ArrayList<>();
    private final PriceScale scale = new PriceScale();
    /** The tags of the user's positions and orders and their prices on the axis, as painted last. */
    private final List<double[]> ownTags = new ArrayList<>();
    /** The box with the details of the position, order or execution under the mouse, null without one. */
    private double[] ownDetails;
    private String caption = "";
    private String placeholder = "Keine Daten.";
    private double mouseX = -1;
    private double mouseY = -1;
    private double dragX;
    private double dragY;
    private int dragStart;
    /** The drag has left the horizontal by more than a slip of the hand; from then on it moves prices as well. */
    private boolean dragVertical;
    private double dragMinimum;
    private double dragMaximum;
    private DragMode dragMode = DragMode.NONE;
    private Frame frame;
    private final DrawingLayer drawingLayer = new DrawingLayer(ChartDrawingTools.create());
    private com.aresstack.aitrader.analysis.drawing.TradingTimeAxis timeAxis;
    private com.aresstack.aitrader.analysis.drawing.ChartProjection projection;
    private java.util.function.BiConsumer<Double, Double> onDrawingMenu = (x, y) -> { };
    private PatternMenu onPatternMenu = (matches, x, y) -> { };

    /** A right-click on a pattern's symbol: the patterns it stands for and where on the screen the menu opens. */
    public interface PatternMenu {
        void open(List<com.aresstack.aitrader.analysis.pattern.PatternMatch> matches, double screenX, double screenY);
    }
    private final PriceLineLayer priceLines = new PriceLineLayer();
    private java.util.function.BiConsumer<com.aresstack.aitrader.application.chart.PriceLines.Shown, BigDecimal> onPriceLineMoved = (line, price) -> { };
    private java.util.function.BiConsumer<com.aresstack.aitrader.application.chart.PriceLines.Shown, BigDecimal> onPriceLineMoving = (line, price) -> { };
    private java.util.function.Consumer<Spot> onSpotMenu = clicked -> { };
    private Spot spot = new Spot(null, -1, null, 0, 0);

    /**
     * A place in the chart that was right-clicked.
     *
     * @param price  the price at that height, rounded to what the picture tells apart; null outside the price area
     * @param candle index of the candle there
     * @param line   the price line there, or null
     */
    public record Spot(BigDecimal price, int candle, com.aresstack.aitrader.application.chart.PriceLines.Line line, double screenX, double screenY) {
    }

    private final GlowLayer glowLayer = new GlowLayer();
    private java.util.function.BiConsumer<GlowLayer.Found, javafx.geometry.Point2D> onGlowMenu = (found, at) -> { };
    /** Paints the picture again while a new highlight lights up, then stops by itself. */
    private final javafx.animation.AnimationTimer glowLight = new javafx.animation.AnimationTimer() {
        @Override public void handle(long now) {
            draw();
            if (!glowLayer.lightingUp()) stop();
        }
    };

    private enum DragMode { NONE, PAN, PRICE_SCALE, PRICE_LINE, DRAWING, SELECT }

    /** How far the right button may slip before a right click becomes a drag, in pixels. */
    private static final double RIGHT_DRAG_START = 4;
    /** A menu request of the system this soon after the right button came up belongs to that release. */
    private static final long MENU_AFTER_RELEASE_NANOS = 400_000_000L;
    /** The button the running gesture began with; {@code null} between gestures. */
    private MouseButton gestureButton;
    /** The right button moved far enough since its press: it drags the chart and opens no menu. */
    private boolean rightDragged;
    /** The menu request sent by the chart itself after a right click without movement. */
    private boolean ownMenuRequest;
    private long rightReleasedAt = Long.MIN_VALUE;

    /**
     * The time axis of the last rendering pass, for a pane that shows its columns exactly under
     * the candles: candle {@code first + n} spans {@code left + n * step .. left + (n + 1) * step}.
     *
     * @param count   0 when the chart shows no candles
     * @param left    left edge of the first visible candle; right of {@code edge} while the window
     *                reaches back beyond the first candle of the series
     * @param hovered absolute index of the candle under the crosshair, -1 without one
     * @param edge    left edge of the plot
     */
    public record TimeView(int first, int count, double left, double step, int hovered, double edge) {
        public TimeView(int first, int count, double left, double step, int hovered) {
            this(first, count, left, step, hovered, left);
        }
    }

    private java.util.function.Consumer<TimeView> onTimeView = view -> { };

    /** Names for the candles of a series whose dates are not to be seen, e.g. "−20" and "+5" around the day an exercise asks about. */
    public interface TimeNames {
        /** What the axis, the crosshair and the read-out call this candle; also asked for the empty slots beside the series. */
        String name(int index);

        /** The candle the axis counts its even steps from, so it carries a label itself. */
        default int origin() {
            return 0;
        }
    }

    private TimeNames timeNames;
    private double[] includedPrices = {};
    private java.util.function.BiConsumer<Integer, Integer> onRangeSelected = (from, to) -> { };
    private boolean rangeSelection;
    private int selectionFrom = -1;
    private int selectionTo = -1;
    private int selectionAnchor = -1;
    private int linkedIndex = -1;

    public CandleChart() {
        overlay.setMouseTransparent(true);
        patternCanvas.setMouseTransparent(true);
        getChildren().addAll(canvas, patternCanvas, overlay, painter, lowerFold);
        demo.ui.fx.setup.report.Confidential.painted(this, this::ownTags);
        demo.ui.fx.setup.report.Confidential.names(this, this::namesPainted);
        setMinSize(220, 150);
        setFocusTraversable(true);
        canvas.setOnMouseMoved(this::track);
        canvas.setOnMouseExited(event -> {
            mouseX = -1;
            mouseY = -1;
            priceLines.leave();
            drawingLayer.point(-1, -1, null);
            eventLayer.pointAt(null);
            if (patternLayer.point(-1, -1, -1, candles.size() - 1)) drawPatterns();
            else drawHover();
        });
        canvas.setOnScroll(this::scroll);
        canvas.setOnMousePressed(this::press);
        canvas.setOnMouseDragged(this::drag);
        canvas.setOnMouseReleased(this::release);
        canvas.setOnMouseClicked(event -> {
            // A click on a formation's symbol keeps its lines in the picture, the next one lets them go.
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1 && event.isStillSincePress()
                    && !drawingLayer.drawingMode() && patternLayer.click(event.getX(), event.getY())) {
                drawPatterns();
                return;
            }
            // A mark at the time axis opens what it stands for; a second click on it is no wish for another view.
            if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) {
                var mark = markAt(event.getX(), event.getY());
                if (mark.isPresent()) {
                    if (event.getClickCount() == 1) onEventClick.accept(new EventSpot(mark.get(), event.getScreenX(), event.getScreenY()));
                    return;
                }
            }
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 2
                    || drawingLayer.drawingMode() || !drawingLayer.selected().isEmpty()
                    || priceLines.hover(event.getX(), event.getY())) return;
            // A marked span goes first; the next double click resets the view as before.
            current();
            if (frame != null && event.getX() > frame.plotRight) setPriceAutomatic(true);
            else if (selectionFrom >= 0) onRangeSelected.accept(-1, -1);
            else resetView();
        });
        lowerFold.setId("chart-lower-fold");
        lowerFold.setTooltip(lowerFoldTip);
        lowerFold.setOnMouseClicked(event -> {
            setLowerCollapsed(!lowerCollapsed);
            onLowerCollapsed.accept(lowerCollapsed);
            event.consume();
        });
        lowerFold.setVisible(false);
        canvas.setOnContextMenuRequested(event -> {
            if (menuBelongsToRightGesture(event)) {
                event.consume();
                return;
            }
            current();
            if (frame == null || candles.isEmpty()) return;
            spot = spotAt(event);
            var mark = markAt(event.getX(), event.getY());
            if (mark.isPresent()) {
                onEventMenu.accept(new EventSpot(mark.get(), event.getScreenX(), event.getScreenY()));
                event.consume();
                return;
            }
            // Outside the price area and on a price line there is only what belongs to the place itself.
            if (projection == null || spot.price() == null || spot.line() != null) {
                onSpotMenu.accept(spot);
                event.consume();
                return;
            }
            if (drawingLayer.selectAt(event.getX(), event.getY(), projection).isPresent()) {
                draw();
                onDrawingMenu.accept(event.getScreenX(), event.getScreenY());
                event.consume();
                return;
            }
            var asked = patternLayer.matchesAt(event.getX(), event.getY());
            if (!asked.isEmpty()) {
                onPatternMenu.open(asked, event.getScreenX(), event.getScreenY());
                event.consume();
                return;
            }
            // A glowing pattern is removed like a drawing: by a right click on it.
            glowLayer.at(event.getX(), event.getY()).ifPresentOrElse(found -> {
                onGlowMenu.accept(found, new javafx.geometry.Point2D(event.getScreenX(), event.getScreenY()));
                event.consume();
            }, () -> {
                onSpotMenu.accept(spot);
                event.consume();
            });
        });
        setOnKeyPressed(event -> {
            if (handleKey(event.getCode())) event.consume();
        });
    }

    public void setCandles(List<Candle> values) {
        // Patterns belong to the series they were found in: another series starts without them.
        boolean another = candles.isEmpty() || values.isEmpty() || !candles.get(0).time().equals(values.get(0).time());
        if (another) {
            patternLayer.setMatches(List.of(), 0);
            patternResets++;
        }
        viewport.shift(dropped(candles, values));
        candles = Collections.unmodifiableList(new ArrayList<>(values));
        hasVolume = false;
        for (Candle candle : candles) {
            if (candle.volume() != null && candle.volume().signum() > 0) {
                hasVolume = true;
                break;
            }
        }
        timeAxis = null;
        if (candles.isEmpty()) viewport.clear();
        else viewport.resize(candles.size());
        // Another instrument, range or period arrives after an empty list and starts fitted anew. A list
        // that follows another one is the same chart, also when its first candle moved on (the
        // one-second history is renewed with a sliding start): it only gives way to its latest price.
        if (!candles.isEmpty() && viewport.first() + viewport.count() == candles.size()) {
            viewport.keepInView(candles.get(candles.size() - 1).close().doubleValue());
        }
        draw();
    }

    /** How many candles left at the beginning of a series that goes on, e.g. the first of five days; negative when as many came. */
    private static int dropped(List<Candle> before, List<Candle> after) {
        if (before.isEmpty() || after.isEmpty()) return 0;
        java.time.Instant first = after.getFirst().time();
        int dropped = 0;
        while (dropped < before.size() && before.get(dropped).time().isBefore(first)) dropped++;
        if (dropped > 0) return dropped;
        int added = 0;
        while (added < after.size() && after.get(added).time().isBefore(before.getFirst().time())) added++;
        return -added;
    }

    public void setStyle(ChartStyle value) {
        style = value == null ? ChartStyle.CANDLESTICK : value;
        draw();
    }

    public ChartStyle style() {
        return style;
    }

    public void setPeriod(AggregationPeriod value) {
        AggregationPeriod next = value == null ? AggregationPeriod.FIVE_MINUTES : value;
        if (next != period) viewport.autoPrice();
        period = next;
        timeAxis = null;
        draw();
    }

    public void setShowVolume(boolean value) {
        showVolume = value;
        draw();
    }

    /** Fold the area under the price away: volume and indicator panes stay configured but take no room. */
    public void setLowerCollapsed(boolean value) {
        if (lowerCollapsed == value) return;
        lowerCollapsed = value;
        draw();
    }

    public boolean lowerCollapsed() {
        return lowerCollapsed;
    }

    /** Hears of a fold or unfold the user did with the arrow under the price axis. */
    public void setOnLowerCollapsed(java.util.function.Consumer<Boolean> handler) {
        onLowerCollapsed = handler == null ? collapsed -> { } : handler;
    }

    /** Whether the candles carry any turnover at all; without one the volume has nothing to show. */
    public boolean hasVolume() {
        return hasVolume;
    }

    /** Whether something lies under the price that the arrow can fold away: volume with turnover or an indicator pane. */
    public boolean hasLowerContent() {
        if (showVolume && hasVolume) return true;
        for (IndicatorResult result : indicators) {
            if (result.placement() == IndicatorPlacement.PANE && !result.lines().isEmpty()) return true;
        }
        return false;
    }

    /** Height of the area under the price in the current picture; 0 while folded or empty. */
    public double lowerHeight() {
        current();
        return frame == null ? 0 : frame.volumeBottom - frame.priceBottom;
    }

    /** Computed indicators for the current candles; overlays share the price scale, panes stack below. */
    /** The user's colours per indicator; indicators without an entry keep their built-in colour. */
    public void setIndicatorColours(java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, Color> values) {
        indicatorColours = values == null ? java.util.Map.of() : java.util.Map.copyOf(values);
        draw();
    }

    private Color colourOf(IndicatorResult result, String key, int instance) {
        Color override = indicatorColours.get(result.spec());
        return override != null ? override : IndicatorColours.of(result.spec().type(), key, instance);
    }

    public void setIndicators(List<IndicatorResult> values) {
        indicators = values == null ? List.of() : List.copyOf(values);
        draw();
    }

    public List<IndicatorResult> indicators() {
        return indicators;
    }

    /**
     * Own orders, entry price and executions built for the current candles. They are drawn by
     * price and candle index, so zoom, pan and a new interval keep them in place; they react to
     * hovering only and cannot be dragged.
     */
    /**
     * The moment a rule confirmed a signal, at the close of the confirming candle. Drawn as a
     * hollow diamond so it is never mistaken for an execution, which is a filled circle: a
     * signal is no order, and the fill may come later or not at all.
     *
     * @param entry true for an entry signal, false for an exit signal or warning
     */
    public record SignalMark(java.time.Instant confirmedAt, java.math.BigDecimal price, boolean entry, String label) {
    }

    private List<SignalMark> signalMarks = List.of();
    private final PatternLayer patternLayer = new PatternLayer();
    private final HoursLayer hoursLayer = new HoursLayer();
    private final ComparisonLayer comparisonLayer = new ComparisonLayer();
    /** What the legend at the top takes away from the picture; what else stands up there stands below it. */
    private double legendHeight;
    private int patternResets;

    /** Counts how often another series removed the patterns; whoever computes them sees that its last result is gone. */
    public int patternResets() {
        return patternResets;
    }

    /**
     * Recognised chart and candlestick patterns for the current candles, by candle index. They are
     * computed elsewhere, off the JavaFX thread; the chart only draws them.
     */
    public void setPatterns(List<com.aresstack.aitrader.analysis.pattern.PatternMatch> values) {
        patternLayer.setMatches(values, candles.size());
        draw();
    }

    /** Which formations are drawn by their state. */
    public void setPatternFilter(PatternLayer.Filter filter) {
        if (patternLayer.filter() == filter) return;
        patternLayer.setFilter(filter);
        draw();
    }

    /** How visible the lines of formations are while nothing points at them, 0 to 100 percent. */
    public void setPatternLines(int percent) {
        if (patternLayer.restLines() == Math.max(0, Math.min(100, percent))) return;
        patternLayer.setRestLines(percent);
        draw();
    }

    public int patternLines() {
        return patternLayer.restLines();
    }

    public PatternLayer.Filter patternFilter() {
        return patternLayer.filter();
    }

    public List<com.aresstack.aitrader.analysis.pattern.PatternMatch> patterns() {
        return patternLayer.matches();
    }

    /**
     * An advisor points at a pattern: the window moves so that all of it is in view, widening when it is longer
     * than the window, and its lines are drawn. {@code null} ends it; the window stays where it is then.
     */
    public void presentPattern(com.aresstack.aitrader.analysis.pattern.PatternMatch match) {
        patternLayer.present(match);
        if (match != null && !candles.isEmpty()) {
            int to = Math.min(candles.size() - 1, Math.max(match.endIndex(), match.resolvedIndex()));
            int from = Math.max(0, Math.min(match.startIndex(), to));
            int wanted = to - from + 1 + 8;
            for (int tries = 0; tries < 24 && viewport.slots() < wanted; tries++) viewport.zoomTime(1.25, 1);
            if (from < viewport.start() + 2 || to > viewport.start() + viewport.slots() - 3) {
                viewport.panCandles(from - (viewport.slots() - (to - from + 1)) / 2 - viewport.start());
            }
        }
        draw();
    }

    /** Where a pattern lies in this chart, in its own coordinates; null while none of it is in view. */
    public javafx.geometry.Bounds patternArea(com.aresstack.aitrader.analysis.pattern.PatternMatch match) {
        current();
        if (frame == null || match == null) return null;
        double[] area = patternLayer.area(patternView(), match, candles);
        return area == null ? null : new javafx.geometry.BoundingBox(area[0], area[1], area[2] - area[0], area[3] - area[1]);
    }

    /** The candles the patterns' indices refer to. */
    public List<Candle> candles() {
        return candles;
    }

    /** The pattern with that name ({@link PatternLayer#id}), if the chart still shows it. */
    public java.util.Optional<com.aresstack.aitrader.analysis.pattern.PatternMatch> patternLayer(String id) {
        return patternLayer.byId(id);
    }

    /** The pattern layer, for tests that point at its symbols. */
    public PatternLayer patternLayer() {
        return patternLayer;
    }

    /** What the pattern layer says about a candle, as the hover box shows it; for tests. */
    public List<String> patternsAt(int index) {
        return patternLayer.describe(index, candles.size() - 1);
    }

    private PatternLayer.View patternView() {
        Frame current = frame;
        return new PatternLayer.View(current.first - current.lead, current.count + current.lead, LEFT, current.step, TOP, current.priceBottom, current::y);
    }

    private boolean dark;

    private ChartColours colours() {
        return new ChartColours(dark, background, TEXT, AXIS, GRID, UP, DOWN, LINE, TOOLTIP);
    }

    /** Geometry of the picture for the layers; only valid while {@link #frame} is. */
    private ChartPlot plot() {
        Frame current = frame;
        return new ChartPlot(candles, period, current.first, current.count, current.origin, current.step, LEFT, current.plotRight, TOP,
                current.priceBottom, current.volumeBottom, canvas.getHeight(), current.minimum, current.maximum, current.priceFormat, colours());
    }

    /** When the listing trades: candles before the open and after the close of the home exchange get a faint band. */
    public void setHours(com.aresstack.aitrader.application.chart.VenueHours value) {
        if (hoursLayer.setHours(value)) draw();
    }

    /** First and last candle of every band behind the visible candles, for tests. */
    List<HoursLayer.Band> hourBands() {
        current();
        return frame == null ? List.of() : hoursLayer.bands(plot());
    }

    /**
     * Other securities over the candles, in percent since the left edge.
     *
     * @param fit fits the price axis anew, so a line that has just been added is seen
     */
    void setComparisons(ComparisonLayer.Group group, boolean fit) {
        comparisonLayer.set(group);
        if (fit) viewport.autoPrice();
        // A held range gives way to the newest price of a line as it does to that of the candles.
        else if (!candles.isEmpty() && viewport.first() + viewport.count() == candles.size()) {
            comparisonLayer.prepare(candles, period, viewport.first(), viewport.count(), zone);
            comparisonLayer.latest().forEach(viewport::keepInView);
        }
        draw();
    }

    ComparisonLayer.Group comparisons() {
        return comparisonLayer.group();
    }

    /** What the charted security and the ones beside it moved since the left edge, up to the latest visible candle; empty without comparisons. */
    List<ComparisonLayer.Reading> comparisonReadings() {
        current();
        return frame == null ? List.of() : comparisonLayer.readings(candles, frame.first + frame.count - 1);
    }

    /** Since when those percentages count, e.g. "seit 15:30". */
    String comparisonSince() {
        current();
        return frame == null ? "" : comparisonLayer.since();
    }

    /** Horizontal price lines of other parts of the program: alarms, orders, entry, stop, target, knock-out. */
    public void setPriceLines(List<com.aresstack.aitrader.application.chart.PriceLines.Shown> values) {
        if (priceLines.setLines(values)) draw();
    }

    public List<com.aresstack.aitrader.application.chart.PriceLines.Shown> priceLines() {
        return priceLines.lines();
    }

    /** Hears of a line the user dragged and let go, with its new price. */
    public void setOnPriceLineMoved(java.util.function.BiConsumer<com.aresstack.aitrader.application.chart.PriceLines.Shown, BigDecimal> handler) {
        onPriceLineMoved = handler == null ? (line, price) -> { } : handler;
    }

    /**
     * Hears of a line while the user drags it, with the price it stands at right now, for whoever says at once what
     * that price would mean. Nothing has changed yet: Escape puts the line back, and its old price is told once more.
     */
    public void setOnPriceLineMoving(java.util.function.BiConsumer<com.aresstack.aitrader.application.chart.PriceLines.Shown, BigDecimal> handler) {
        onPriceLineMoving = handler == null ? (line, price) -> { } : handler;
    }

    /** The tag of a price line in the chart's own coordinates, null while the picture does not show it. */
    public javafx.geometry.Bounds priceLineTag(String id) {
        current();
        double[] tag = frame == null ? null : priceLines.tagOf(id);
        return tag == null ? null : new javafx.geometry.BoundingBox(tag[0], tag[1], tag[2] - tag[0], tag[3] - tag[1]);
    }

    /** The box that counts further lines above or below the visible prices, null without one; the mouse on it lists them. */
    javafx.geometry.Bounds priceLineCount(boolean above) {
        current();
        double[] box = frame == null ? null : priceLines.countAt(above);
        return box == null ? null : new javafx.geometry.BoundingBox(box[0], box[1], box[2] - box[0], box[3] - box[1]);
    }

    /** Hears of a right click where neither a drawing nor a pattern has a menu of its own. */
    public void setOnSpotMenu(java.util.function.Consumer<Spot> handler) {
        onSpotMenu = handler == null ? clicked -> { } : handler;
    }

    /**
     * Where candles and prices lie in the picture on screen, for a pane that draws over the chart;
     * null while there is none.
     */
    public ChartPlot plotted() {
        current();
        return frame == null ? null : plot();
    }

    // ── What happened ──────────────────────────────────────────

    private final EventLayer eventLayer = new EventLayer();
    /** Height of the row of marks between the picture and the time labels; 0 without any. */
    private double eventRow;
    private java.util.function.Consumer<EventSpot> onEventClick = clicked -> { };
    private java.util.function.Consumer<EventSpot> onEventMenu = clicked -> { };

    /** A mark at the time axis the user clicked, and where on the screen. */
    public record EventSpot(com.aresstack.aitrader.application.chart.EventPlaces.Mark mark, double screenX, double screenY) {
    }

    /** What happened to the charted security, as marks at the time axis. */
    public void setEvents(List<com.aresstack.aitrader.application.chart.ChartEvents.Shown> events) {
        if (eventLayer.setEvents(events)) draw();
    }

    /** The last price before the first candle, which says how far the first price of the day moved; may give null. */
    public void setPriceBefore(java.util.function.Supplier<BigDecimal> price) {
        eventLayer.setBefore(price);
    }

    /** Hears of a click on a mark and of a right click on one. */
    public void setOnEvents(java.util.function.Consumer<EventSpot> click, java.util.function.Consumer<EventSpot> menu) {
        onEventClick = click == null ? clicked -> { } : click;
        onEventMenu = menu == null ? clicked -> { } : menu;
    }

    /** What {@link #setEvents} was told last, also what has no place in this chart. */
    public List<com.aresstack.aitrader.application.chart.ChartEvents.Shown> events() {
        return eventLayer.events();
    }

    /** The marks of the whole chart, also those beside the part on screen. */
    public List<com.aresstack.aitrader.application.chart.EventPlaces.Mark> eventMarks() {
        current();
        return frame == null ? List.of() : eventLayer.marks();
    }

    /** The mark of an event in the chart's own coordinates; null while the picture does not show it. */
    public javafx.geometry.Bounds eventMark(String id) {
        current();
        double[] box = frame == null ? null : eventLayer.boxOf(id, plot());
        return box == null ? null : new javafx.geometry.BoundingBox(box[0], box[1], box[2] - box[0], box[3] - box[1]);
    }

    /**
     * An advisor points at an event: the window moves until its mark is in view, and the box beside it says what
     * happened. {@code null} ends it; the window stays where it is then.
     */
    public void presentEvent(String id) {
        eventLayer.present(id);
        if (id != null) {
            eventMarks().stream().filter(mark -> mark.events().stream().anyMatch(shown -> shown.event().id().equals(id))).findFirst().ifPresent(mark -> {
                if (mark.candle() < viewport.start() + 1 || mark.candle() > viewport.start() + viewport.slots() - 2) {
                    viewport.panCandles(mark.candle() - viewport.slots() / 2 - viewport.start());
                }
            });
        }
        draw();
    }

    /** Where a drawing lies in this chart, in its own coordinates; null while none of it is in view. */
    public javafx.geometry.Bounds drawingArea(String id) {
        current();
        if (frame == null || projection == null) return null;
        double[] box = drawingLayer.area(id, projection);
        if (box == null) return null;
        double left = Math.max(LEFT, box[0]), top = Math.max(TOP, box[1]), right = Math.min(frame.plotRight, box[2]), bottom = Math.min(frame.priceBottom, box[3]);
        return right < left || bottom < top ? null : new javafx.geometry.BoundingBox(left, top, right - left, bottom - top);
    }

    /** An advisor points at a drawing: the window moves until all of it is in view. The drawing itself stays as it is. */
    public void presentDrawing(String id) {
        current();
        var found = drawingLayer.drawings().stream().filter(drawing -> drawing.id().equals(id)).findFirst().orElse(null);
        if (found == null || projection == null || candles.isEmpty()) return;
        var places = found.anchors().stream().mapToDouble(anchor -> projection.index(anchor.time())).summaryStatistics();
        int from = (int) Math.floor(places.getMin()), to = (int) Math.ceil(places.getMax());
        for (int tries = 0; tries < 24 && viewport.slots() < to - from + 9; tries++) viewport.zoomTime(1.25, 1);
        if (from < viewport.start() + 2 || to > viewport.start() + viewport.slots() - 3) {
            viewport.panCandles(from - (viewport.slots() - (to - from + 1)) / 2 - viewport.start());
        }
        draw();
        reveal(found.anchors().stream().mapToDouble(com.aresstack.aitrader.analysis.drawing.ChartPoint::price));
    }

    /** The plain values that can be read at the price axis; for tests. */
    List<PriceScale.Value> axisValues() {
        current();
        return scale.shown();
    }

    /** What the box beside a mark says at the moment, line by line; empty while there is none. */
    List<String> eventBox() {
        return eventLayer.said();
    }

    /** An event and what the price made of it in one line. */
    public String describe(com.aresstack.aitrader.application.chart.ChartEvents.Event event) {
        current();
        return eventLayer.describe(event);
    }

    private java.util.Optional<com.aresstack.aitrader.application.chart.EventPlaces.Mark> markAt(double x, double y) {
        current();
        return frame == null || drawingLayer.drawingMode() ? java.util.Optional.empty() : eventLayer.at(x, y, plot());
    }

    public void setSignalMarks(List<SignalMark> values) {
        signalMarks = values == null ? List.of() : List.copyOf(values);
        draw();
    }

    public List<SignalMark> signalMarks() {
        return signalMarks;
    }

    /** Index of the candle a mark belongs to: the last one that opened before the confirmation; -1 when none. */
    static int confirmingCandle(List<Candle> candles, java.time.Instant confirmedAt) {
        int found = -1;
        for (int index = 0; index < candles.size(); index++) {
            if (candles.get(index).time().isBefore(confirmedAt)) found = index;
            else break;
        }
        return found;
    }

    private void drawSignalMarks(GraphicsContext graphics) {
        if (signalMarks.isEmpty() || frame == null) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, frame.plotWidth(), frame.priceBottom - TOP);
        graphics.clip();
        for (SignalMark mark : signalMarks) {
            int offset = confirmingCandle(candles, mark.confirmedAt()) - frame.first;
            if (offset < 0 || offset >= frame.count || mark.price() == null) continue;
            double x = frame.x(offset);
            double y = frame.y(mark.price().doubleValue());
            if (y < TOP || y > frame.priceBottom) continue;
            double size = executionRadius() + 3;
            graphics.setStroke(mark.entry() ? Color.web("#3fb0ff") : Color.web("#ffb347"));
            graphics.setLineWidth(1.6);
            graphics.strokePolygon(new double[] {x, x + size, x, x - size}, new double[] {y - size, y, y + size, y}, 4);
        }
        graphics.setLineWidth(1);
        graphics.restore();
    }

    public void setTradeMarkers(List<TradeMarker> values) {
        tradeMarkers = values == null ? List.of() : List.copyOf(values);
        draw();
    }

    public List<TradeMarker> tradeMarkers() {
        return tradeMarkers;
    }

    /** The marker under the mouse, whose details are shown; {@code null} when none. */
    public TradeMarker hoveredTradeMarker() {
        current();
        return frame == null ? null : tradeMarkerAt(mouseX, mouseY);
    }

    public boolean showVolume() {
        return showVolume;
    }

    public void setCaption(String value) {
        caption = value == null ? "" : value;
        placeTop();
        draw();
    }

    private void placeTop() {
        double line = readoutOutside ? 0 : 18;
        TOP = (caption.isEmpty() ? 6 : 24) + line;
    }

    /** The values of one candle as the chart names them: time and prices, and what may go first in a narrow place. */
    public record Readout(String candle, String extra) {
        static final Readout NONE = new Readout("", "");
    }

    /**
     * Hand the line with time, open, high, low, close, volume and change to a listener instead of
     * writing it above the plot: the plot then begins higher and the indicator values stand at its
     * top edge. The listener hears of the candle under the mouse, else of the latest one.
     */
    public void setOnReadout(java.util.function.Consumer<Readout> handler) {
        onReadout = handler;
        readoutOutside = handler != null;
        lastReadout = null;
        placeTop();
        draw();
    }

    public void setPlaceholder(String value) {
        placeholder = value == null ? "" : value;
        draw();
    }

    /** Whether somebody else names the lines on the price scale, e.g. beside a small chart with always the same ones. */
    public void setNamesOutside(boolean value) {
        namesOutside = value;
        draw();
    }

    boolean dark() {
        return dark;
    }

    /** Switch between the light and dark canvas palette. */
    public void setDark(boolean dark) {
        this.dark = dark;
        background = dark ? Color.web("#252930") : Color.WHITE;
        GRID = dark ? Color.web("#30353d") : Color.web("#eceef1");
        AXIS = dark ? Color.web("#6c7480") : Color.web("#a0a4ab");
        TEXT = dark ? Color.web("#e3e7ed") : Color.web("#1f2328");
        CROSSHAIR = dark ? Color.web("#989faa") : Color.web("#6c707e");
        UP = demo.ui.fx.theme.PriceMovement.get().rising(dark ? Color.web("#35b88a") : Color.web("#1f9d61"), dark);
        DOWN = dark ? Color.web("#e06464") : Color.web("#d7433d");
        LINE = dark ? Color.web("#528bdb") : Color.web("#3574f0");
        ENTRY = dark ? Color.web("#e0a84a") : Color.web("#b7791f");
        TOOLTIP = dark ? Color.web("#2f343c") : Color.web("#ffffff");
        patternLayer.setPalette(UP, DOWN, TEXT, TOOLTIP, AXIS);
        glowLayer.setDark(dark);
        drawingLayer.setDark(dark);
        draw();
    }

    /** Drawings of this chart: model access, tool selection and change notifications. */
    public DrawingLayer drawings() {
        return drawingLayer;
    }

    // ── A card beside the drawing in hand ──────────────────────

    /** Goes along with the drawing the user makes or has selected, e.g. to say what a trade means in money. */
    public interface Companion {
        /** A small card that lies over the chart; it is made visible and placed by the chart. */
        Region card();

        /**
         * Once per picture, on the JavaFX thread.
         *
         * @param drawing the drawing in hand as it stands now, null when there is none
         * @return whether the card belongs to it
         */
        boolean follow(com.aresstack.aitrader.analysis.drawing.Drawing drawing);

        /** Pixels the card may be high at most, before it is measured. */
        default void room(double height) {
        }

        /** What the card says of the drawing it followed last, in one line; empty when it says nothing. */
        default String words() {
            return "";
        }
    }

    private Companion companion;
    /** The drawing the card stands beside, where that lies, and on which side of it the card is. */
    private String cardFor;
    private com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.Box cardBox;
    private int cardSide;
    private boolean placingCard, cardWaits;
    /**
     * Something on the card has changed, a number or, with another theme, its fonts, and so perhaps its size: it finds its
     * place anew. The picture is not painted again for that.
     */
    private final javafx.beans.value.ChangeListener<Boolean> cardChanged = (observed, before, needed) -> {
        if (!needed || placingCard || cardWaits) return;
        cardWaits = true;
        javafx.application.Platform.runLater(() -> {
            cardWaits = false;
            placeCard();
        });
    };
    /** Pixels between the card and the drawing or the edge of the picture. */
    private static final double CARD_GAP = 8;

    /** @param value null for none */
    public void setCompanion(Companion value) {
        if (companion != null) {
            companion.card().needsLayoutProperty().removeListener(cardChanged);
            getChildren().remove(companion.card());
        }
        companion = value;
        if (value != null) {
            value.card().setVisible(false);
            value.card().setManaged(false);
            getChildren().add(value.card());
            value.card().needsLayoutProperty().addListener(cardChanged);
        }
        draw();
    }

    /** Brings the card up to date with the drawing in hand; it stands beside it, on the side with more room. */
    private void accompany() {
        if (companion == null) return;
        var drawing = frame == null || projection == null ? null : drawingLayer.inHand()
                .map(found -> com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.ID.equals(found.tool())
                        ? com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.whole(found, projection) : found).orElse(null);
        placingCard = true;
        try {
            boolean wanted = companion.follow(drawing) && drawing != null;
            var box = wanted ? com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.box(drawing, projection).orElse(null) : null;
            // Out of the picture with its drawing: only what the user sees has a card.
            cardBox = box != null && box.right() > LEFT && box.left() < frame.plotRight ? box : null;
            if (cardBox != null && !drawing.id().equals(cardFor)) {
                cardFor = drawing.id();
                cardSide = 0;
            }
        } finally {
            placingCard = false;
        }
        placeCard();
    }

    private void placeCard() {
        if (companion == null) return;
        Region card = companion.card();
        boolean shown = cardBox != null && frame != null;
        if (card.isVisible() != shown) card.setVisible(shown);
        if (!shown) return;
        placingCard = true;
        try {
            card.applyCss();
            double lowest = canvas.getHeight() - 2;
            companion.room(lowest - TOP);
            double width = card.prefWidth(-1), height = card.prefHeight(width);
            CardPlace place = cardPlace(cardBox, width, height, frame.priceBottom - 2);
            if (place.covered() > 0 || place.y() < TOP) {
                // Better over the volume and the time axis than over the drawing.
                CardPlace lower = cardPlace(cardBox, width, height, lowest);
                if (lower.covered() < place.covered() || place.y() < TOP) place = lower;
            }
            cardSide = place.side();
            card.resizeRelocate(Math.round(place.x()), Math.round(Math.max(TOP, place.y())), width, height);
        } finally {
            placingCard = false;
        }
    }

    /** @param covered pixels of the drawing that the card would lie on */
    private record CardPlace(int side, double x, double y, double covered) {
    }

    /** Right of the drawing, left of it, below or above it: the first place where the card covers nothing of it, else the one where it covers least. */
    private CardPlace cardPlace(com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.Box box, double width, double height, double lowest) {
        double[][] places = {{box.right() + CARD_GAP, box.entry() - height / 2}, {box.left() - CARD_GAP - width, box.entry() - height / 2},
                {box.middle() - width / 2, box.stop() + 2 * CARD_GAP}, {box.middle() - width / 2, box.target() - 2 * CARD_GAP - height}};
        CardPlace best = null;
        for (int i = 0; i < places.length; i++) {
            // The side it has keeps it as long as it is good, so that the card does not jump about while the mouse draws.
            int side = (cardSide + i) % places.length;
            double x = Math.max(LEFT + 2, Math.min(frame.plotRight - width - 2, places[side][0])), y = Math.min(lowest - height, Math.max(TOP, places[side][1]));
            double across = Math.min(x + width, box.right() + 2) - Math.max(x, box.left() - 2);
            double down = Math.min(y + height, box.stop() + CARD_GAP) - Math.max(y, box.target() - CARD_GAP);
            double covered = across <= 0 || down <= 0 ? 0 : across * down;
            if (best == null || covered < best.covered()) best = new CardPlace(side, x, y, covered);
        }
        return best;
    }

    /** What the card beside a drawing says while it is shown, for whoever cannot see it; empty for another drawing. */
    public String companionWords(com.aresstack.aitrader.analysis.drawing.Drawing drawing) {
        current();
        return companion == null || !companion.card().isVisible() || drawingLayer.selected().filter(drawing::equals).isEmpty() ? "" : companion.words();
    }

    /** Widens the visible prices just enough for these, e.g. for something new that lies partly outside; never narrows them. */
    private void reveal(java.util.stream.DoubleStream prices) {
        current();
        if (frame == null) return;
        double[] all = prices.toArray();
        double low = java.util.Arrays.stream(all).min().orElse(frame.minimum), high = java.util.Arrays.stream(all).max().orElse(frame.maximum);
        if (low >= frame.minimum && high <= frame.maximum) return;
        viewport.holdPrice(frame.minimum, frame.maximum);
        viewport.widen(low, high);
        draw();
    }

    /**
     * Puts entry, stop and target of a trade into the chart, as if the user had clicked there with the tool: entry at
     * the price, stop and target as the candles suggest. The new drawing is selected.
     *
     * @param candle index of the candle the box begins at
     */
    public void planFrom(int candle, double price) {
        current();
        if (projection == null || candles.isEmpty()) return;
        var tool = new com.aresstack.aitrader.analysis.drawing.ChanceRiskTool();
        var at = new com.aresstack.aitrader.analysis.drawing.ChartPoint(projection.time(candle), price);
        addInHand(tool.finish(com.aresstack.aitrader.analysis.drawing.Drawing.create(tool.id(), List.of(at), drawingLayer.defaultStyle()), projection));
    }

    /** Adds a drawing, selects it and brings its prices into view. */
    public void addInHand(com.aresstack.aitrader.analysis.drawing.Drawing drawing) {
        drawingLayer.add(drawing);
        drawingLayer.select(drawing.id());
        draw();
        reveal(drawing.anchors().stream().mapToDouble(com.aresstack.aitrader.analysis.drawing.ChartPoint::price));
    }

    /** Repaint after the drawing layer changed outside a mouse gesture, e.g. from a menu. */
    public void refresh() {
        draw();
    }

    /** The highlights of this chart: patterns of a kind that glow in one colour. */
    public GlowLayer glow() {
        return glowLayer;
    }

    /** Repaint after the highlights changed; a new one lights up over a few frames. */
    public void glowChanged() {
        draw();
        if (glowLayer.lightingUp()) glowLight.start();
    }

    /** Called with the glowing pattern under a right click and the screen position. */
    public void setOnGlowMenu(java.util.function.BiConsumer<GlowLayer.Found, javafx.geometry.Point2D> handler) {
        onGlowMenu = handler == null ? (found, at) -> { } : handler;
    }

    /** Called with screen coordinates when a drawing is right-clicked; the drawing is selected. */
    public void setOnPatternMenu(PatternMenu handler) {
        onPatternMenu = handler == null ? (matches, x, y) -> { } : handler;
    }

    public void setOnDrawingMenu(java.util.function.BiConsumer<Double, Double> handler) {
        onDrawingMenu = handler == null ? (x, y) -> { } : handler;
    }

    /** Shift the plot's left edge, so a pane below can put its row names in front of the same columns. */
    public void setLeftInset(double value) {
        LEFT = Math.max(PAD, value);
        draw();
    }

    /** Write these names wherever the chart shows a candle's date; {@code null} brings the dates back. */
    public void setTimeNames(TimeNames names) {
        timeNames = names;
        draw();
    }

    /**
     * Prices the automatic price axis makes room for besides the visible candles, e.g. a stop below
     * the last price. Another call replaces them; a range the user chose stays as it is.
     */
    public void includePrices(double... prices) {
        includedPrices = prices == null ? new double[0] : prices.clone();
        draw();
    }

    /**
     * Show {@code slots} places beginning at the candle {@code first}. The window may reach beyond
     * either end of the series, e.g. to leave room for candles still to come; new ones fill that room
     * before the window moves. The price axis follows the visible candles again.
     */
    public void showWindow(int first, int slots) {
        viewport.show(first, slots);
        draw();
    }

    public void setOnTimeView(java.util.function.Consumer<TimeView> listener) {
        onTimeView = listener == null ? view -> { } : listener;
        reported = null;
        reportTimeView();
    }

    /**
     * Allow marking a span of candles with Shift + drag in the price area. Pan, zoom and the
     * drawing mode keep their gestures. The listener gets absolute candle indices, or -1, -1
     * when the span is given up (double click, Escape).
     */
    public void setRangeSelection(boolean enabled, java.util.function.BiConsumer<Integer, Integer> listener) {
        rangeSelection = enabled;
        onRangeSelected = listener == null ? (from, to) -> { } : listener;
        if (!enabled) selectionFrom = selectionTo = -1;
        draw();
    }

    /** Show a marked span (absolute candle indices, both included); -1 removes it. */
    public void setSelectedRange(int from, int to) {
        selectionFrom = from < 0 || to < 0 ? -1 : Math.min(from, to);
        selectionTo = from < 0 || to < 0 ? -1 : Math.max(from, to);
        draw();
    }

    /** Draw the vertical crosshair at a candle another pane points at; -1 removes it. */
    public void setLinkedIndex(int index) {
        if (linkedIndex == index) return;
        linkedIndex = index;
        drawHover();
    }

    /** Zoom the time axis as the mouse wheel does, for a pane that shares the axis. */
    public void zoomTime(boolean in, double x) {
        zoomTimeAt(in, x);
        draw();
    }

    /** Move the visible window as Shift and the mouse wheel do: a positive movement shows earlier candles. */
    public void panByWheel(double delta) {
        if (delta == 0) return;
        int candles = (int) Math.round(delta / 40 * Math.max(1, viewport.slots() / 10.0));
        if (candles == 0) candles = delta > 0 ? 1 : -1;
        moveWindow(-candles);
        draw();
    }

    /** Whether the price axis follows the visible candles by itself. */
    public boolean priceAutomatic() {
        return !viewport.manualPrice();
    }

    /** Let the price axis follow the visible candles again, or keep the range it shows now. */
    public void setPriceAutomatic(boolean automatic) {
        current();
        if (automatic) viewport.autoPrice();
        else if (frame != null) viewport.panPrice(0, frame.minimum, frame.maximum);
        draw();
    }

    /**
     * Zoom the time axis so that the candle under {@code x} stays under it. The window may reach
     * beyond either end of the series for that, otherwise the candle would slide away near the ends.
     */
    private void zoomTimeAt(boolean in, double x) {
        current();
        if (frame == null) return;
        holdPrice();
        int fewest = (int) Math.ceil(frame.plotWidth() / MAX_STEP);
        int shown = (int) Math.ceil(frame.plotWidth() / frame.step - 1e-6);
        viewport.zoomTime(in ? 0.8 : 1.25, (Math.min(x, frame.plotRight) - LEFT) / frame.step, shown, fewest);
    }

    /** Zoom the price axis so that the price under {@code y} stays under it; below the price area around the middle. */
    private void zoomPriceAt(boolean in, double y, double factor) {
        double anchor = y >= TOP && y <= frame.priceBottom ? frame.price(y) : frame.center();
        viewport.zoomPrice(in ? factor : 1 / factor, anchor, frame.minimum, frame.maximum);
    }

    /** Move the visible window by whole candles. */
    public void panCandles(int offset) {
        moveWindow(offset);
        draw();
    }

    /** Every sideways movement goes through here: wheel, keys, dragging, the pane below. */
    private void moveWindow(int offset) {
        holdPrice();
        viewport.panCandles(offset);
    }

    /**
     * Zooming or moving the time axis never changes the price axis: the range the automatic scaling
     * shows is kept from the first movement on. It is fitted anew only on request (double click,
     * Home) and for another instrument, range or period.
     */
    private void holdPrice() {
        current();
        if (frame != null) viewport.holdPrice(frame.minimum, frame.maximum);
    }

    /** Index of the first visible candle. */
    public int firstVisible() {
        return viewport.first();
    }

    /** Projection of the last rendering pass, or {@code null} without candles; for tests and tools. */
    public com.aresstack.aitrader.analysis.drawing.ChartProjection projection() {
        current();
        return projection;
    }

    /**
     * A detached copy for printing: same candles, indicators, style and visible window, light
     * palette and no crosshair, whatever the screen theme is.
     */
    public CandleChart printCopy() {
        CandleChart copy = new CandleChart();
        copy.candles = candles;
        copy.style = style;
        copy.period = period;
        copy.showVolume = showVolume;
        copy.hasVolume = hasVolume;
        copy.lowerCollapsed = lowerCollapsed;
        copy.indicators = indicators;
        copy.setCaption(caption);
        copy.placeholder = placeholder;
        copy.viewport.copyFrom(viewport);
        copy.timeNames = timeNames;
        copy.includedPrices = includedPrices;
        copy.printing = true;
        // The printout shows what the screen shows: own trades and the user's drawings included.
        copy.tradeMarkers = tradeMarkers;
        copy.priceLines.setLines(priceLines.lines());
        copy.hoursLayer.setHours(hoursLayer.hours());
        copy.comparisonLayer.set(comparisonLayer.group());
        copy.patternLayer.setFilter(patternLayer.filter());
        copy.patternLayer.setRestLines(patternLayer.restLines());
        copy.patternLayer.setMatches(patternLayer.matches(), candles.size());
        copy.drawingLayer.setDrawings(drawingLayer.drawings());
        copy.setDark(false);
        return copy;
    }

    /** Fix the size and draw immediately, without waiting for a layout pass (printing, snapshots). */
    public void renderAt(double width, double height) {
        resize(width, height);
        size(width, height);
        paint();
    }

    /** The candles in the visible window, oldest first. */
    public List<Candle> visibleCandles() {
        if (candles.isEmpty() || viewport.count() == 0) return List.of();
        int first = Math.min(viewport.first(), candles.size());
        return candles.subList(first, Math.min(candles.size(), first + viewport.count()));
    }

    public AggregationPeriod period() {
        return period;
    }

    public void resetView() {
        viewport.showLatest();
        draw();
    }

    /** Fewest pixels a candle of a whole day takes: a small window shows the shape of the day, a large one its candles. */
    private static final double DAY_STEP = 0.5;

    /**
     * Show all candles, also after a double click from now on, until another series is loaded: a finished
     * day is looked at as a whole, not by its last hundred minutes, and stays whole when there is trading
     * after its close. No more than there are half pixels in the present width.
     */
    public void showWhole() {
        double plotWidth = getWidth() - LEFT - RIGHT;
        int fitting = plotWidth > 100 ? (int) (plotWidth / DAY_STEP) : candles.size();
        viewport.setUsual(Math.max(ChartViewport.DEFAULT_VISIBLE, fitting));
        viewport.showLatest();
        draw();
    }

    /** Number of candle slots the window shows. */
    public int visibleSlots() {
        return viewport.slots();
    }

    @Override protected void layoutChildren() {
        size(getWidth(), getHeight());
        paint();
        lowerFold.autosize();
        lowerFold.relocate(getWidth() - RIGHT + 8, getHeight() - BOTTOM + 4);
    }

    /** The arrow shows only while something lies under the price; it points to where a click moves the area. */
    private void showLowerFold() {
        boolean shown = frame != null && !printing && hasLowerContent();
        if (lowerFold.isVisible() != shown) lowerFold.setVisible(shown);
        if (!shown) return;
        String look = (lowerCollapsed ? "\u25B4" : "\u25BE") + web(AXIS);
        if (look.equals(lowerFoldLook)) return;
        lowerFoldLook = look;
        lowerFold.setText(lowerCollapsed ? "\u25B4" : "\u25BE");
        lowerFoldTip.setText(lowerCollapsed ? "Volumen und Indikatoren unter dem Kurs einblenden"
                : "Volumen und Indikatoren unter dem Kurs wegklappen");
        lowerFold.setStyle("-fx-font-size: 11px; -fx-padding: 0 4 0 4; -fx-cursor: hand; -fx-background-radius: 3;"
                + " -fx-border-radius: 3; -fx-border-color: " + web(AXIS) + "; -fx-text-fill: " + web(TEXT) + ";");
    }

    private static String web(Color color) {
        return String.format("#%02x%02x%02x", Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }

    private void size(double width, double height) {
        if (canvas.getWidth() == width && canvas.getHeight() == height) return;
        canvas.setWidth(width);
        canvas.setHeight(height);
        overlay.setWidth(width);
        overlay.setHeight(height);
        patternCanvas.setWidth(width);
        patternCanvas.setHeight(height);
        sceneDirty = true;
        hoverDirty = true;
        reportTimeView();
    }

    // ── Interaction ────────────────────────────────────────────

    private void track(MouseEvent event) {
        current();
        mouseX = event.getX();
        mouseY = event.getY();
        var mark = markAt(mouseX, mouseY).orElse(null);
        if (mark != null && mark != eventLayer.pointed()) mark.events().forEach(shown -> shown.source().looked(shown.event()));
        eventLayer.pointAt(mark);
        boolean drawingFollows = false;
        if (projection != null) {
            drawingFollows = drawingLayer.hover(mouseX, mouseY, projection);
            drawingLayer.point(mouseX, mouseY, inPriceArea(mouseX, mouseY) ? projection : null);
            canvas.setCursor(cursorAt(mouseX, mouseY));
        }
        // Only a drawing under construction belongs to the picture; everything else the mouse moves lies on top.
        // The formations whose span the mouse enters or leaves have a layer of their own.
        boolean patternFollows = patternLayer.point(inPriceArea(mouseX, mouseY) ? frame.first + hoveredIndex() : -1,
                mouseX, mouseY, candles.size() - 1);
        if (drawingFollows) draw();
        else if (patternFollows) drawPatterns();
        else drawHover();
    }

    /** Up and down on a line that can be moved, otherwise what the drawings say. */
    private javafx.scene.Cursor cursorAt(double x, double y) {
        boolean prices = inPriceArea(x, y) && !drawingLayer.drawingMode();
        if (!prices) priceLines.leave();
        if (!prices && eventLayer.pointed() != null) return javafx.scene.Cursor.HAND;
        if (prices && priceLines.hover(x, y)) return javafx.scene.Cursor.V_RESIZE;
        return inPriceArea(x, y) ? drawingLayer.cursor(x, y, projection) : javafx.scene.Cursor.DEFAULT;
    }

    /** What lies under a right click besides drawings and patterns, which have menus of their own. */
    private Spot spotAt(javafx.scene.input.ContextMenuEvent event) {
        ChartPlot plot = plot();
        boolean prices = plot.inPrices(event.getX(), event.getY());
        var line = prices ? priceLines.at(event.getX(), event.getY()).map(com.aresstack.aitrader.application.chart.PriceLines.Shown::line).orElse(null) : null;
        // On the edge of a drawn trade its exact price counts, not the one of the pixel.
        var edge = !prices || line != null || projection == null ? java.util.Optional.<Double>empty() : drawingLayer.priceAt(event.getX(), event.getY(), projection);
        BigDecimal price = !prices ? null : line != null ? line.price() : edge.isPresent() ? BigDecimal.valueOf(edge.get())
                : PriceLineLayer.round(plot.price(event.getY()), plot);
        return new Spot(price, plot.indexAt(event.getX()), line, event.getScreenX(), event.getScreenY());
    }

    /** The place of the last right click; its menu, whoever opens it, adds what fits the price there. */
    public Spot spot() {
        return spot;
    }

    private boolean inPriceArea(double x, double y) {
        return frame != null && x >= LEFT && x < frame.plotRight && y >= TOP && y <= frame.priceBottom;
    }

    /**
     * The wheel always does the same, whatever was clicked before: it zooms the time axis at the
     * mouse. Ctrl zooms both axes, Alt (or the wheel over the price axis) only the price axis, and
     * Shift moves the window sideways without zooming.
     */
    private void scroll(ScrollEvent event) {
        current();
        // With Shift held most systems report the wheel as a horizontal movement.
        double delta = event.getDeltaY() != 0 ? event.getDeltaY() : event.getDeltaX();
        if (frame == null || delta == 0) return;
        boolean in = delta > 0;
        if (event.isControlDown()) {
            zoomPriceAt(in, event.getY(), 0.8);
            zoomTimeAt(in, event.getX());
        } else if (event.isShiftDown()) {
            panByWheel(delta);
        } else if (event.isAltDown() || event.getX() > frame.plotRight) {
            zoomPriceAt(in, event.getY(), 0.85);
        } else {
            zoomTimeAt(in, event.getX());
        }
        draw();
        event.consume();
    }

    private void press(MouseEvent event) {
        requestFocus();
        current();
        if (frame == null) return;
        if (gestureButton != null) {
            // A second button during a gesture is left alone; a gesture whose release never arrived ends here.
            boolean held = gestureButton == MouseButton.PRIMARY ? event.isPrimaryButtonDown() : event.isSecondaryButtonDown();
            if (held && event.getButton() != gestureButton) return;
            gestureButton = null;
            dragMode = DragMode.NONE;
        }
        if (event.getButton() == MouseButton.SECONDARY) {
            // The right button moves the chart whatever tool is chosen; a drawing under construction stays as it is.
            gestureButton = MouseButton.SECONDARY;
            rightDragged = false;
            beginMove(event);
            return;
        }
        if (event.getButton() != MouseButton.PRIMARY) return;
        gestureButton = MouseButton.PRIMARY;
        if (inPriceArea(event.getX(), event.getY()) && !drawingLayer.drawingMode() && priceLines.press(event.getX(), event.getY())) {
            // The line leaves the picture and follows the mouse on the layer above it.
            dragMode = DragMode.PRICE_LINE;
            draw();
            return;
        }
        boolean inHand = drawingLayer.selected().isPresent();
        if (projection != null && inPriceArea(event.getX(), event.getY())
                && drawingLayer.press(event.getX(), event.getY(), projection)) {
            dragMode = DragMode.DRAWING;
            draw();
            return;
        }
        if (inHand && event.getX() < frame.plotRight) {
            // A press beside it puts a drawing down, below the prices as well; the price axis only changes how it is seen.
            drawingLayer.select(null);
            draw();
        }
        if (rangeSelection && event.isShiftDown() && inPriceArea(event.getX(), event.getY())) {
            selectionAnchor = frame.first + Math.max(0, Math.min(frame.count - 1, (int) Math.floor((event.getX() - frame.origin) / frame.step)));
            dragMode = DragMode.SELECT;
            onRangeSelected.accept(selectionAnchor, selectionAnchor);
            return;
        }
        beginMove(event);
    }

    /** The press a move of the chart (or a stretch of the price axis) starts from. */
    private void beginMove(MouseEvent event) {
        dragX = event.getX();
        dragY = event.getY();
        dragStart = viewport.start();
        dragMinimum = frame.minimum;
        dragMaximum = frame.maximum;
        dragVertical = false;
        dragMode = event.getX() > frame.plotRight ? DragMode.PRICE_SCALE : DragMode.PAN;
    }

    private void drag(MouseEvent event) {
        current();
        boolean right = gestureButton == MouseButton.SECONDARY;
        if (gestureButton == null || frame == null || candles.isEmpty()) return;
        if (!(right ? event.isSecondaryButtonDown() : event.isPrimaryButtonDown())) return;
        if (right && !rightDragged) {
            // A right click that slips by a pixel or two still opens its menu.
            if (Math.hypot(event.getX() - dragX, event.getY() - dragY) < RIGHT_DRAG_START) return;
            rightDragged = true;
            canvas.setCursor(javafx.scene.Cursor.CLOSED_HAND);
        }
        if (dragMode == DragMode.PRICE_LINE) {
            priceLines.drag(event.getY(), plot());
            mouseX = event.getX();
            mouseY = event.getY();
            drawHover();
            priceLines.held().ifPresent(line -> onPriceLineMoving.accept(line.shown(), line.price()));
            return;
        }
        if (dragMode == DragMode.DRAWING) {
            if (projection != null) drawingLayer.drag(event.getX(), event.getY(), projection);
            mouseX = event.getX();
            mouseY = event.getY();
            draw();
            return;
        }
        if (dragMode == DragMode.SELECT) {
            int at = frame.first + Math.max(0, Math.min(frame.count - 1, (int) Math.floor((event.getX() - frame.origin) / frame.step)));
            mouseX = event.getX();
            mouseY = event.getY();
            onRangeSelected.accept(Math.min(selectionAnchor, at), Math.max(selectionAnchor, at));
            return;
        }
        double dy = event.getY() - dragY;
        if (dragMode == DragMode.PRICE_SCALE) {
            // A click that slips by a pixel or two does not take the price axis out of automatic scaling.
            if (!viewport.manualPrice() && Math.abs(dy) < 4) return;
            double factor = Math.exp(dy / 150);
            viewport.zoomPrice(factor, (dragMinimum + dragMaximum) / 2, dragMinimum, dragMaximum);
        } else if (dragMode == DragMode.PAN) {
            int shift = (int) Math.round((event.getX() - dragX) / frame.step);
            if (shift != dragStart - viewport.start()) moveWindow(dragStart - shift - viewport.start());
            // Like a sheet of paper: the plot follows the mouse in every direction, both scales keep
            // their spans. A drag that stays level leaves the prices to the latest price, see holdPrice.
            if (Math.abs(dy) > 3) dragVertical = true;
            if (dragVertical) {
                double perPixel = (dragMaximum - dragMinimum) / Math.max(1, frame.priceBottom - TOP);
                viewport.panPrice(dy * perPixel, dragMinimum, dragMaximum);
            }
        }
        mouseX = event.getX();
        mouseY = event.getY();
        draw();
    }

    private void release(MouseEvent event) {
        if (gestureButton == null || event.getButton() != gestureButton) return;
        current();
        boolean right = gestureButton == MouseButton.SECONDARY;
        gestureButton = null;
        if (dragMode == DragMode.PRICE_LINE) {
            var moved = priceLines.release();
            draw();
            moved.ifPresent(line -> onPriceLineMoved.accept(line.shown(), line.price()));
        }
        if (dragMode == DragMode.DRAWING && projection != null) {
            int before = drawingLayer.drawings().size();
            drawingLayer.release(event.getX(), event.getY(), projection);
            draw();
            if (drawingLayer.drawings().size() > before) {
                drawingLayer.selected().flatMap(com.aresstack.aitrader.analysis.drawing.ChanceRiskTool::levels)
                        .ifPresent(levels -> reveal(java.util.stream.DoubleStream.of(levels.stop(), levels.target())));
            }
        }
        dragMode = DragMode.NONE;
        if (!right) return;
        rightReleasedAt = System.nanoTime();
        if (rightDragged) {
            rightDragged = false;
            canvas.setCursor(projection == null ? javafx.scene.Cursor.DEFAULT : cursorAt(event.getX(), event.getY()));
            return;
        }
        // A right click without movement: the menus open now, on every system at the release.
        ownMenuRequest = true;
        try {
            javafx.event.Event.fireEvent(canvas, new javafx.scene.input.ContextMenuEvent(
                    javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED, event.getX(), event.getY(),
                    event.getScreenX(), event.getScreenY(), false, event.getPickResult()));
        } finally {
            ownMenuRequest = false;
        }
    }

    /**
     * The system asks for the menu at the press of the right button on some systems and at its release
     * on others. The chart decides at the release, once it knows whether the button dragged, and asks
     * itself; the system's own request for the same click is dropped. Requests by keyboard pass.
     */
    private boolean menuBelongsToRightGesture(javafx.scene.input.ContextMenuEvent event) {
        if (ownMenuRequest || event.isKeyboardTrigger()) return false;
        if (gestureButton == MouseButton.SECONDARY) return true;
        return rightReleasedAt != Long.MIN_VALUE && System.nanoTime() - rightReleasedAt < MENU_AFTER_RELEASE_NANOS;
    }

    private boolean handleKey(KeyCode code) {
        switch (code) {
            case LEFT -> moveWindow(-Math.max(1, viewport.slots() / 10));
            case RIGHT -> moveWindow(Math.max(1, viewport.slots() / 10));
            case PLUS, ADD, UP -> zoomTimeAt(true, Double.MAX_VALUE);
            case MINUS, SUBTRACT, DOWN -> zoomTimeAt(false, Double.MAX_VALUE);
            case ESCAPE -> {
                var held = priceLines.held();
                if (priceLines.cancel()) {
                    // The button is still down; what it does from here on is nothing.
                    dragMode = DragMode.NONE;
                    held.ifPresent(line -> onPriceLineMoving.accept(line.shown(), line.shown().line().price()));
                    break;
                }
                if (drawingLayer.cancel()) break;
                if (selectionFrom >= 0) onRangeSelected.accept(-1, -1);
                else viewport.showLatest();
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

    /** The picture changed (series, window, scale, palette, drawings, markers): repaint it in the next frame. */
    private void draw() {
        sceneDirty = true;
        hoverDirty = true;
        reportTimeView();
        painter.request();
    }

    /** The mouse points at other patterns than before: the picture stays, only the pattern layer and the crosshair are repainted. */
    private void drawPatterns() {
        patternDirty = true;
        hoverDirty = true;
        reportTimeView();
        painter.request();
    }

    /** Only what follows the mouse changed: the picture stays, the layer on top is repainted in the next frame. */
    private void drawHover() {
        hoverDirty = true;
        reportTimeView();
        painter.request();
    }

    /** Geometry of the last pass, brought up to date first when the picture changed since. */
    private void current() {
        if (sceneDirty || patternDirty) paint();
    }

    /** One pass: whatever is due. Runs once per frame, and at once where a caller reads the geometry. */
    private void paint() {
        if (sceneDirty) {
            sceneDirty = false;
            hoverDirty = true;
            patternDirty = true;
            scenePasses++;
            paintScene();
            accompany();
        }
        if (patternDirty) {
            patternDirty = false;
            patternPasses++;
            paintPatterns();
        }
        if (hoverDirty) {
            hoverDirty = false;
            hoverPasses++;
            paintHover();
        }
    }

    /** True while a change is still waiting for its pass; for tests. */
    boolean paintWaiting() {
        return sceneDirty || patternDirty || hoverDirty;
    }

    /** How often the picture and the layer on top were painted; for tests. */
    long[] paintPasses() {
        return new long[] {scenePasses, hoverPasses, patternPasses};
    }

    /**
     * The time axis as the next pass will draw it. A pane that shares the axis hears of a change
     * at once, not a frame later, so both always describe the same window.
     */
    private void reportTimeView() {
        TimeView view = timeView();
        if (view.equals(reported)) return;
        reported = view;
        onTimeView.accept(view);
    }

    private TimeView timeView() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        if (width < 150 || height < 120 || candles.isEmpty() || viewport.count() == 0) return new TimeView(0, 0, LEFT, 0, -1);
        double plotRight = width - RIGHT;
        double step = Math.min(Math.max(1, plotRight - LEFT) / viewport.slots(), MAX_STEP);
        double origin = LEFT + viewport.lead() * step;
        boolean hovering = mouseX >= LEFT && mouseX < plotRight && mouseY >= TOP && mouseY <= height - BOTTOM - eventRow;
        int hovered = hovering ? viewport.first() + Math.max(0, Math.min(viewport.count() - 1, (int) Math.floor((mouseX - origin) / step))) : -1;
        return new TimeView(viewport.first(), viewport.count(), origin, step, hovered, LEFT);
    }

    private void paintScene() {
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, height);
        graphics.setFont(LABEL);
        frame = null;
        edgeTags.clear();
        scale.clear();
        ownTags.clear();
        projection = null;
        if (width < 150 || height < 120 || candles.isEmpty() || viewport.count() == 0) {
            if (width >= 150 && height >= 120) drawPlaceholder(graphics, width, height);
            showLowerFold();
            return;
        }
        boolean volumeArea = showVolume && hasVolume && !lowerCollapsed;
        double[] compared = comparisonLayer.prepare(candles, period, viewport.first(), viewport.count(), zone);
        double[] included = java.util.stream.DoubleStream.concat(java.util.Arrays.stream(includedPrices), java.util.Arrays.stream(compared)).toArray();
        boolean marked = eventLayer.prepare(candles, period, hoursLayer.hours(), zone, height);
        eventRow = marked ? EventLayer.ROW : 0;
        frame = Frame.of(candles, viewport, width, height, volumeArea, TOP, lowerCollapsed ? overlaysOnly() : indicators, LEFT, included, eventRow);
        hoursLayer.draw(graphics, plot());
        drawSelection(graphics);
        List<TimeTicks.Tick> times = timeTicks();
        drawTimeLines(graphics, times);
        List<PriceScale.Value> values = drawGrid(graphics);
        comparisonLayer.drawBase(graphics, plot());
        patternLayer.drawBehind(graphics, patternView(), candles);
        drawSeries(graphics);
        glowLayer.draw(graphics, patternView(), candles);
        drawOverlays(graphics);
        comparisonLayer.draw(graphics, plot());
        drawDrawings(graphics);
        drawPanes(graphics);
        if (volumeArea) drawVolume(graphics);
        drawTimeAxis(graphics, times);
        eventLayer.draw(graphics, plot(), marked);
        // Before every label: no line runs through a text.
        drawLastPriceLine(graphics);
        List<double[]> tags = drawTradeMarkers(graphics);
        ownTags.addAll(tags);
        drawSignalMarks(graphics);
        List<Double> onAxis = new ArrayList<>(List.of(frame.y(candles.getLast().close().doubleValue())));
        for (TradeMarker marker : tradeMarkers) if (marker.kind().isLine()) onAxis.add(frame.y(marker.price().doubleValue()));
        comparisonLayer.drawLabels(graphics, plot(), onAxis);
        priceLines.draw(graphics, plot(), tags, onAxis);
        scale.draw(graphics, values, frame.plotRight + 7, onAxis, TEXT);
        drawLastPriceLabel(graphics);
        // Whatever reached above the plot is covered; the header texts lie on the layer on top.
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, TOP - 2);
        showLowerFold();
    }

    /** Symbols and markers of the patterns and the lines of the ones pointed at; the mouse decides which those are. */
    private void paintPatterns() {
        GraphicsContext graphics = patternCanvas.getGraphicsContext2D();
        graphics.clearRect(0, 0, patternCanvas.getWidth(), patternCanvas.getHeight());
        patternLayer.setAtClose(style != ChartStyle.CANDLESTICK);
        if (frame == null) {
            // Without a picture there are no symbols to find either.
            patternLayer.draw(graphics, new PatternLayer.View(0, 0, 0, 1, 0, 0, value -> value), candles);
            return;
        }
        graphics.setFont(LABEL);
        graphics.setLineWidth(1);
        patternLayer.draw(graphics, patternView(), candles);
        // A symbol lies behind the tags of the price lines, which have to be read.
        for (double[] tag : priceLines.resting()) graphics.clearRect(tag[0], tag[1], tag[2] - tag[0], tag[3] - tag[1]);
    }

    /** Everything that depends on where the mouse is, or on the candle another pane points at. */
    private void paintHover() {
        GraphicsContext graphics = overlay.getGraphicsContext2D();
        graphics.clearRect(0, 0, overlay.getWidth(), overlay.getHeight());
        if (frame == null) {
            report(Readout.NONE);
            return;
        }
        graphics.setFont(LABEL);
        graphics.setLineWidth(1);
        drawLinked(graphics);
        drawOverlayLegend(graphics);
        drawPaneReadouts(graphics);
        // A line the mouse holds or points at stands out; with one in hand or a list of them open the crosshair would only be in the way.
        boolean busy = priceLines.dragging() || priceLines.listing();
        List<Double> onAxis = new ArrayList<>(projection == null ? List.of() : drawingLayer.namedPrices(projection).stream().map(frame::y).toList());
        priceLines.held().ifPresent(moved -> onAxis.add(frame.y(moved.price().doubleValue())));
        if (!busy && mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.priceBottom) onAxis.add(mouseY);
        if (!onAxis.isEmpty()) scale.cover(graphics, frame.plotRight + 5, RIGHT - 5, onAxis, background);
        priceLines.drawHover(graphics, plot());
        if (projection != null) drawingLayer.drawHover(graphics, plot(), projection);
        if (!busy) drawCrosshair(graphics, overlay.getHeight());
        if (!busy && mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.priceBottom) {
            patternLayer.drawHover(graphics, patternView(), frame.first + hoveredIndex(), candles.size() - 1, mouseX, mouseY, legendHeight);
        }
        drawHeader(graphics);
        drawTradeDetails(graphics);
        eventLayer.drawHover(graphics, plot(), mouseX, mouseY);
    }

    /** The marked span as a band behind the series. */
    private void drawSelection(GraphicsContext graphics) {
        if (selectionFrom >= 0) {
            int from = Math.max(selectionFrom, frame.first);
            int to = Math.min(selectionTo, frame.first + frame.count - 1);
            if (from <= to) {
                double x = frame.origin + (from - frame.first) * frame.step;
                double width = (to - from + 1) * frame.step;
                graphics.setFill(ENTRY.deriveColor(0, 1, 1, 0.16));
                graphics.fillRect(x, TOP, width, frame.volumeBottom - TOP);
                graphics.setStroke(ENTRY.deriveColor(0, 1, 1, 0.7));
                graphics.setLineWidth(1);
                graphics.strokeLine(snap(x), TOP, snap(x), frame.volumeBottom);
                graphics.strokeLine(snap(x + width), TOP, snap(x + width), frame.volumeBottom);
            }
        }
    }

    /** The candle another pane points at. */
    private void drawLinked(GraphicsContext graphics) {
        if (linkedIndex >= frame.first && linkedIndex < frame.first + frame.count) {
            double x = snap(frame.x(linkedIndex - frame.first));
            graphics.setStroke(CROSSHAIR);
            graphics.setLineWidth(1);
            graphics.setLineDashes(4, 4);
            graphics.strokeLine(x, TOP, x, frame.volumeBottom);
            graphics.setLineDashes((double[]) null);
        }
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

    /** The lines of the prices; their values follow when everything else at the axis has its place. */
    private List<PriceScale.Value> drawGrid(GraphicsContext graphics) {
        AxisTicks ticks = AxisTicks.between(frame.minimum, frame.maximum,
                Math.max(2, (int) ((frame.priceBottom - TOP) / 45)));
        frame.priceFormat = AxisTicks.priceFormat(Math.max(2, ticks.decimals()));
        graphics.setLineWidth(1);
        List<PriceScale.Value> values = new ArrayList<>();
        for (double value : ticks.values()) {
            double y = snap(frame.y(value));
            graphics.setStroke(GRID);
            graphics.strokeLine(LEFT, y, frame.plotRight, y);
            graphics.setStroke(AXIS);
            graphics.strokeLine(frame.plotRight, y, frame.plotRight + 4, y);
            values.add(new PriceScale.Value(y, frame.priceFormat.format(value)));
        }
        graphics.setStroke(AXIS);
        graphics.strokeLine(snap(frame.plotRight), TOP, snap(frame.plotRight), frame.volumeBottom);
        return values;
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
        double body = Math.max(1, Math.min(18, frame.step * 0.65));
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double x = frame.x(i);
            double openY = frame.y(candle.open().doubleValue());
            double closeY = frame.y(candle.close().doubleValue());
            Color color = rising(frame.first + i) ? UP : DOWN;
            graphics.setStroke(color);
            graphics.setFill(color);
            graphics.strokeLine(snap(x), frame.y(candle.high().doubleValue()), snap(x), frame.y(candle.low().doubleValue()));
            graphics.fillRect(x - body / 2, Math.min(openY, closeY), body, Math.max(1, Math.abs(openY - closeY)));
        }
    }

    private void drawBars(GraphicsContext graphics) {
        double tick = Math.max(1, Math.min(9, frame.step * 0.35));
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double x = snap(frame.x(i));
            graphics.setStroke(rising(frame.first + i) ? UP : DOWN);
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

    private List<IndicatorResult> overlaysOnly() {
        List<IndicatorResult> overlays = new ArrayList<>();
        for (IndicatorResult result : indicators) {
            if (result.placement() != IndicatorPlacement.PANE) overlays.add(result);
        }
        return overlays;
    }

    private void drawVolume(GraphicsContext graphics) {
        graphics.setStroke(AXIS);
        graphics.strokeLine(LEFT, snap(frame.volumeTop - 3), frame.plotRight, snap(frame.volumeTop - 3));
        if (frame.volumeMaximum <= 0) return;
        double body = Math.max(1, Math.min(18, frame.step * 0.65));
        double height = frame.volumeBottom - frame.volumeTop;
        for (int i = 0; i < frame.count; i++) {
            Candle candle = candles.get(frame.first + i);
            double volume = candle.volume().doubleValue();
            boolean beyond = volume > frame.volumeMaximum;
            double barHeight = beyond ? height : volume / frame.volumeMaximum * height;
            graphics.setFill((rising(frame.first + i) ? UP : DOWN).deriveColor(0, 1, 1, 0.55));
            graphics.fillRect(frame.x(i) - body / 2, frame.volumeBottom - barHeight, body, barHeight);
            if (beyond) {
                // Cut off: the scale leaves this figure out (see VolumeScale); two gaps mark the break.
                double wide = Math.max(body, 5);
                graphics.setFill(background);
                graphics.fillRect(frame.x(i) - wide / 2, frame.volumeTop + 4, wide, 2);
                graphics.fillRect(frame.x(i) - wide / 2, frame.volumeTop + 9, wide, 2);
            }
        }
        graphics.setFill(TEXT);
        graphics.setTextBaseline(VPos.TOP);
        graphics.fillText(AxisTicks.compactVolume(frame.volumeMaximum), frame.plotRight + 7, frame.volumeTop);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** Where the time axis has something to say: at a new day or an even time, or in even steps where the candles go by names. */
    private List<TimeTicks.Tick> timeTicks() {
        if (timeNames != null) return namedTicks();
        boolean daily = period == AggregationPeriod.ONE_DAY;
        boolean seconds = period == AggregationPeriod.ONE_SECOND;
        var hours = hoursLayer.hours();
        return TimeTicks.select(candles, frame.first, frame.count, frame.step, seconds ? 125 : 90, daily, zone, seconds,
                time -> hours == null ? time.atZone(zone).toLocalDate() : hours.dateOf(time));
    }

    /** Even steps from the origin of the names, also over the empty slots beside the series. */
    private List<TimeTicks.Tick> namedTicks() {
        int every = 1;
        for (int step : new int[] {5, 10, 20, 50, 100, 250, 500}) {
            if (every * frame.step >= 56) break;
            every = step;
        }
        List<TimeTicks.Tick> ticks = new ArrayList<>();
        int from = frame.first - frame.lead;
        int to = from + (int) Math.floor(frame.plotWidth() / frame.step);
        for (int index = from + Math.floorMod(timeNames.origin() - from, every); index < to; index += every) {
            String name = timeNames.name(index);
            if (name != null && !name.isEmpty()) ticks.add(new TimeTicks.Tick(index, name, false));
        }
        return ticks;
    }

    /** The upright lines of the grid. They run through the middle of a candle and therefore lie behind it. */
    private void drawTimeLines(GraphicsContext graphics, List<TimeTicks.Tick> ticks) {
        graphics.setLineWidth(1);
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
        }
    }

    private void drawTimeAxis(GraphicsContext graphics, List<TimeTicks.Tick> ticks) {
        graphics.setStroke(AXIS);
        graphics.strokeLine(LEFT, snap(frame.volumeBottom), frame.plotRight, snap(frame.volumeBottom));
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFill(TEXT);
        for (TimeTicks.Tick tick : ticks) {
            if (tick.label().isEmpty()) continue;
            double half = textWidth(tick.label()) / 2;
            graphics.fillText(tick.label(), Math.max(LEFT + half, Math.min(frame.plotRight - half, snap(frame.x(tick.index() - frame.first)))),
                    frame.axisTop + 5);
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** What the crosshair writes at the time axis for a candle. */
    public String nameOf(int index) {
        return timeText(index);
    }

    /** The date of a candle, or the name it goes by instead. */
    private String timeText(int index) {
        if (timeNames != null) return String.valueOf(timeNames.name(index));
        return TimeTicks.crosshairLabel(candles.get(index), period == AggregationPeriod.ONE_DAY, zone, period == AggregationPeriod.ONE_SECOND);
    }

    private void drawLastPriceLine(GraphicsContext graphics) {
        double y = frame.y(candles.getLast().close().doubleValue());
        if (y < TOP || y > frame.priceBottom) return;
        graphics.setStroke(rising(candles.getLast()) ? UP : DOWN);
        graphics.setLineDashes(2, 3);
        graphics.strokeLine(LEFT, snap(y), frame.plotRight, snap(y));
        graphics.setLineDashes((double[]) null);
    }

    private void drawLastPriceLabel(GraphicsContext graphics) {
        double value = candles.getLast().close().doubleValue();
        double y = frame.y(value);
        if (y < TOP || y > frame.priceBottom) return;
        axisLabel(graphics, frame.priceFormat.format(value), y, rising(candles.getLast()) ? UP : DOWN);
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
        String time = timeText(frame.first + index);
        double labelWidth = textWidth(time) + 10;
        double left = Math.max(LEFT, Math.min(frame.plotRight - labelWidth, x - labelWidth / 2));
        graphics.setFill(CROSSHAIR);
        graphics.fillRect(left, frame.axisTop + 2, labelWidth, 17);
        graphics.setFill(Color.WHITE);
        graphics.setTextBaseline(VPos.TOP);
        graphics.fillText(time, left + 5, frame.axisTop + 4);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void drawHeader(GraphicsContext graphics) {
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFill(TEXT);
        graphics.setFont(CAPTION);
        graphics.fillText(caption, PAD, 4);
        graphics.setFont(LABEL);
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        int linked = eventLayer.pointed() != null ? eventLayer.pointed().candle()
                : !hovering && linkedIndex >= 0 && linkedIndex < candles.size() ? linkedIndex : index;
        Readout readout = readout(linked);
        if (readoutOutside) report(readout);
        else graphics.fillText(readout.candle() + readout.extra(), PAD, caption.isEmpty() ? 5 : 22);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private void report(Readout readout) {
        if (onReadout == null || readout.equals(lastReadout)) return;
        lastReadout = readout;
        onReadout.accept(readout);
    }

    private Readout readout(int index) {
        Candle candle = candles.get(index);
        // The axis rounds to its tick step; the candle's own prices are shown with their precision (at least two decimals).
        // Provider values like 75.959999 are binary artefacts: four decimals are the most a price carries here.
        int decimals = Math.max(frame.priceFormat.getMaximumFractionDigits(), Math.max(2,
                Math.max(Math.max(priceScale(candle.open()), priceScale(candle.high())), Math.max(priceScale(candle.low()), priceScale(candle.close())))));
        DecimalFormat format = AxisTicks.priceFormat(decimals);
        String text = timeText(index)
                + "   O " + format.format(candle.open()) + "   H " + format.format(candle.high())
                + "   L " + format.format(candle.low()) + "   C " + format.format(candle.close());
        String extra = "   V " + AxisTicks.compactVolume(candle.volume().doubleValue());
        if (index > 0) {
            BigDecimal previous = candles.get(index - 1).close();
            if (previous.signum() != 0) {
                BigDecimal change = candle.close().subtract(previous).multiply(BigDecimal.valueOf(100))
                        .divide(previous, MathContext.DECIMAL64);
                extra += String.format(java.util.Locale.GERMANY, "   %+.2f %%", change.doubleValue());
            }
        }
        String phase = hoursLayer.label(candle.time(), period != AggregationPeriod.ONE_DAY);
        if (!phase.isEmpty()) extra += "   " + phase;
        return new Readout(text, extra);
    }

    // ── Drawings ───────────────────────────────────────────────

    private void drawDrawings(GraphicsContext graphics) {
        if (frame.priceBottom - TOP < 10 || frame.maximum <= frame.minimum) return;
        if (timeAxis == null) timeAxis = new com.aresstack.aitrader.analysis.drawing.TradingTimeAxis(
                increasingTimes(candles), com.aresstack.aitrader.analysis.drawing.TradingTimeAxis.duration(period));
        DecimalFormat format = frame.priceFormat;
        projection = new com.aresstack.aitrader.analysis.drawing.LinearChartProjection(timeAxis, candles, LEFT,
                frame.plotRight, TOP, frame.priceBottom, frame.first - frame.lead, frame.step, frame.minimum, frame.maximum, format::format,
                format.getMaximumFractionDigits());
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

    private List<IndicatorResult> overlayIndicators() {
        return indicators.stream().filter(result -> result.placement() == IndicatorPlacement.OVERLAY
                && !result.lines().isEmpty()).toList();
    }

    /** Price-scale indicators drawn over the series. */
    private void drawOverlays(GraphicsContext graphics) {
        List<IndicatorResult> overlays = overlayIndicators();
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
                    colourOf(result, "upper", instance).deriveColor(0, 1, 1, 0.10));
            for (IndicatorLine line : result.lines()) {
                strokeLine(graphics, line, frame::y, colourOf(result, line.key(), instance),
                        line.style() == IndicatorLine.Style.BAND ? 1.0 : 1.5);
            }
        }
        graphics.restore();
    }

    /** Legend of the price-scale indicators: name and value at the hovered or latest candle, each in its own colour. */
    private void drawOverlayLegend(GraphicsContext graphics) {
        List<IndicatorResult> overlays = overlayIndicators();
        legendHeight = 0;
        if (namesOutside || overlays.isEmpty() && comparisonLayer.empty()) return;
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        double x = LEFT + 4;
        double y = TOP + 4;
        // The compared securities come first, the indicators below them. At rest both name what the picture ends with.
        y += comparisonLayer.drawLegend(graphics, plot(), hovering ? index : frame.first + frame.count - 1, x, y);
        if (hovering && mouseY <= frame.priceBottom) comparisonLayer.drawHover(graphics, plot(), index);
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
            graphics.setFill(colourOf(result, primary.key(), instance));
            graphics.fillText(text, x, y);
            x += textWidth(text) + 14;
        }
        legendHeight = y - TOP + (overlays.isEmpty() ? 0 : ComparisonLayer.LINE_HEIGHT);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** One synchronised pane per oscillator: own scale, guides, lines or histogram. */
    private void drawPanes(GraphicsContext graphics) {
        for (Frame.Pane pane : frame.panes) {
            graphics.setStroke(AXIS);
            graphics.strokeLine(LEFT, snap(pane.top - 4), frame.plotRight, snap(pane.top - 4));
            graphics.setLineWidth(1);
            for (double guide : pane.result.spec().guides()) {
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
                Color colour = colourOf(pane.result, line.key(), instance);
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
            // Axis: range ends.
            graphics.setFill(TEXT);
            graphics.setTextBaseline(VPos.TOP);
            graphics.fillText(pane.format(pane.maximum), frame.plotRight + 7, pane.top);
            graphics.setTextBaseline(VPos.BOTTOM);
            graphics.fillText(pane.format(pane.minimum), frame.plotRight + 7, pane.bottom);
            graphics.setTextBaseline(VPos.BASELINE);
        }
    }

    /** Read-out of each pane: name and values at the hovered or latest candle. */
    private void drawPaneReadouts(GraphicsContext graphics) {
        boolean hovering = mouseX >= LEFT && mouseX < frame.plotRight && mouseY >= TOP && mouseY <= frame.volumeBottom;
        int index = hovering ? frame.first + hoveredIndex() : candles.size() - 1;
        for (Frame.Pane pane : frame.panes) {
            int instance = IndicatorColours.instance(indicators, pane.result);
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
                graphics.setFill(colourOf(pane.result, line.key(), instance));
                graphics.fillText(text, x, pane.top + 2);
                x += textWidth(text) + 10;
            }
            graphics.setTextBaseline(VPos.BASELINE);
        }
    }

    // ── Own orders, positions and executions ──────────────────

    private static final Font TAG = Font.font("System", 10);

    /** Thin lines with a compact tag at the right edge, fills as small circles; prices off-screen stay hidden. */
    private List<double[]> drawTradeMarkers(GraphicsContext graphics) {
        edgeTags.clear();
        List<double[]> tags = new ArrayList<>();
        if (tradeMarkers.isEmpty()) return tags;
        graphics.save();
        graphics.beginPath();
        graphics.rect(LEFT, TOP, frame.plotWidth(), frame.priceBottom - TOP);
        graphics.clip();
        graphics.setFont(TAG);
        int above = 0;
        int below = 0;
        for (TradeMarker marker : tradeMarkers) {
            if (!marker.kind().isLine()) continue;
            double y = frame.y(marker.price().doubleValue());
            if (y < TOP || y > frame.priceBottom) {
                // Off-screen lines leave only a small hint at the edge; the price scale stays with the candles.
                boolean up = y < TOP;
                double edge = up ? TOP + 8 + 15 * above++ : frame.priceBottom - 8 - 15 * below++;
                double[] bounds = tradeTag(graphics, (up ? "▲ " : "▼ ") + TradeMarkerText.tag(marker), edge,
                        tradeColour(marker).deriveColor(0, 1, 1, 0.7));
                edgeTags.add(java.util.Map.entry(marker, bounds));
                tags.add(bounds);
                continue;
            }
            Color colour = tradeColour(marker);
            graphics.setStroke(colour.deriveColor(0, 1, 1, 0.85));
            graphics.setLineWidth(marker.kind() == TradeMarker.Kind.POSITION_ENTRY ? 1.3 : 1);
            if (marker.kind() == TradeMarker.Kind.LIMIT_ORDER) graphics.setLineDashes(6, 4);
            else if (marker.kind() == TradeMarker.Kind.STOP_ORDER) graphics.setLineDashes(2, 3);
            graphics.strokeLine(LEFT, snap(y), frame.plotRight, snap(y));
            graphics.setLineDashes((double[]) null);
            graphics.setLineWidth(1);
            tags.add(tradeTag(graphics, TradeMarkerText.tag(marker), y, colour));
        }
        for (TradeMarker marker : tradeMarkers) {
            if (marker.kind().isLine()) continue;
            int offset = marker.candleIndex() - frame.first;
            if (offset < 0 || offset >= frame.count) continue;
            double x = executionX(marker, offset);
            double y = frame.y(marker.price().doubleValue());
            if (y < TOP || y > frame.priceBottom) continue;
            double radius = executionRadius();
            graphics.setFill(tradeColour(marker));
            graphics.fillOval(x - radius, y - radius, radius * 2, radius * 2);
            graphics.setStroke(background);
            graphics.setLineWidth(1);
            graphics.strokeOval(x - radius, y - radius, radius * 2, radius * 2);
            graphics.setLineWidth(1);
        }
        graphics.setTextBaseline(VPos.BASELINE);
        graphics.setFont(LABEL);
        graphics.restore();
        // The price of each line on the axis, like the last price, so the plot itself stays free.
        for (TradeMarker marker : tradeMarkers) {
            if (!marker.kind().isLine()) continue;
            double y = frame.y(marker.price().doubleValue());
            if (y < TOP || y > frame.priceBottom) continue;
            axisLabel(graphics, TradeMarkerText.price(marker.price()), y, tradeColour(marker));
            ownTags.add(new double[] {frame.plotRight + 1, y - 8, frame.plotRight + RIGHT - 1, y + 8});
        }
        return tags;
    }

    private double[] tradeTag(GraphicsContext graphics, String tag, double y, Color colour) {
        double width = textWidth(tag, TAG) + 8;
        double left = frame.plotRight - width - 2;
        graphics.setFill(colour);
        graphics.fillRoundRect(left, y - 7, width, 14, 4, 4);
        graphics.setFill(Color.WHITE);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(tag, left + 4, y);
        return new double[] {left, y - 7, left + width, y + 7};
    }

    /** A buy and a sell at the same price in one candle sit side by side instead of on top of each other. */
    private double executionX(TradeMarker marker, int offset) {
        double x = frame.x(offset);
        for (TradeMarker other : tradeMarkers) {
            if (other != marker && other.kind() == TradeMarker.Kind.EXECUTION && other.candleIndex() == marker.candleIndex()
                    && other.side() != marker.side() && other.price().compareTo(marker.price()) == 0) {
                double shift = executionRadius() * 0.75;
                return marker.side() == OrderDraft.Side.BUY ? x - shift : x + shift;
            }
        }
        return x;
    }

    /** Details on request: a small panel next to the hovered marker, kept inside the chart. */
    private void drawTradeDetails(GraphicsContext graphics) {
        TradeMarker marker = tradeMarkerAt(mouseX, mouseY);
        ownDetails = null;
        if (marker == null) return;
        List<String> rows = TradeMarkerText.details(marker, zone);
        double width = 0;
        for (String row : rows) width = Math.max(width, textWidth(row));
        width += 16;
        double height = rows.size() * 15 + 8;
        double left = mouseX + 14 + width > frame.plotRight ? mouseX - 14 - width : mouseX + 14;
        double top = Math.max(TOP, Math.min(frame.priceBottom - height, mouseY - height - 8));
        left = Math.max(LEFT, left);
        ownDetails = new double[] {left, top, left + width, top + height};
        graphics.setFill(TOOLTIP.deriveColor(0, 1, 1, 0.96));
        graphics.fillRoundRect(left, top, width, height, 6, 6);
        graphics.setStroke(tradeColour(marker));
        graphics.strokeRoundRect(left + 0.5, top + 0.5, width - 1, height - 1, 6, 6);
        graphics.setTextBaseline(VPos.TOP);
        graphics.setFont(LABEL);
        for (int i = 0; i < rows.size(); i++) {
            graphics.setFill(i == 0 ? tradeColour(marker) : TEXT);
            graphics.fillText(rows.get(i), left + 8, top + 4 + i * 15);
        }
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** Executions win over lines; a line is hit within a few pixels of its price. */
    private TradeMarker tradeMarkerAt(double x, double y) {
        if (tradeMarkers.isEmpty() || x < LEFT || x >= frame.plotRight || y < TOP || y > frame.priceBottom) return null;
        for (java.util.Map.Entry<TradeMarker, double[]> tag : edgeTags) {
            double[] box = tag.getValue();
            if (x >= box[0] && x <= box[2] && y >= box[1] && y <= box[3]) return tag.getKey();
        }
        double radius = executionRadius() + 2;
        TradeMarker nearestLine = null;
        double lineDistance = 4.5;
        for (TradeMarker marker : tradeMarkers) {
            double markerY = frame.y(marker.price().doubleValue());
            if (marker.kind().isLine()) {
                double distance = Math.abs(markerY - y);
                if (distance <= lineDistance) {
                    lineDistance = distance;
                    nearestLine = marker;
                }
                continue;
            }
            int offset = marker.candleIndex() - frame.first;
            if (offset < 0 || offset >= frame.count) continue;
            if (Math.hypot(executionX(marker, offset) - x, markerY - y) <= radius) return marker;
        }
        return nearestLine;
    }

    /**
     * Where the picture says in words and numbers what the user holds, has ordered or waits for, in the chart's own
     * coordinates; the pictures of a problem report are covered there.
     */
    List<javafx.geometry.Bounds> ownTags() {
        current();
        if (frame == null) return List.of();
        List<double[]> boxes = new ArrayList<>(ownTags);
        boxes.addAll(priceLines.tags());
        boxes.addAll(drawingLayer.tags());
        if (ownDetails != null) boxes.add(ownDetails);
        double[] told = eventLayer.ownBox();
        if (told != null) boxes.add(told);
        return bounds(boxes);
    }

    /** Where the names of the securities compared with this one stand in the picture. */
    List<javafx.geometry.Bounds> namesPainted() {
        current();
        return frame == null ? List.of() : bounds(comparisonLayer.names());
    }

    private static List<javafx.geometry.Bounds> bounds(List<double[]> boxes) {
        return boxes.stream().map(box -> (javafx.geometry.Bounds) new javafx.geometry.BoundingBox(box[0], box[1], box[2] - box[0], box[3] - box[1])).toList();
    }

    /** Screen position of a marker in the current view, {@code null} when it is not visible; for tests. */
    double[] tradeMarkerPoint(TradeMarker marker) {
        current();
        if (frame == null) return null;
        double y = frame.y(marker.price().doubleValue());
        if (y < TOP || y > frame.priceBottom) return null;
        if (marker.kind().isLine()) return new double[] {frame.plotRight - 40, y};
        int offset = marker.candleIndex() - frame.first;
        return offset < 0 || offset >= frame.count ? null : new double[] {executionX(marker, offset), y};
    }

    /** Centre of the edge hint of an off-screen line, {@code null} when it has none; for tests. */
    double[] edgeTagPoint(TradeMarker marker) {
        current();
        for (java.util.Map.Entry<TradeMarker, double[]> tag : edgeTags) {
            double[] box = tag.getValue();
            if (tag.getKey() == marker) return new double[] {(box[0] + box[2]) / 2, (box[1] + box[3]) / 2};
        }
        return null;
    }

    /** Candle index and price under a screen point in the current view; for tests. */
    int candleIndexAt(double x) {
        current();
        return frame == null ? -1 : frame.first + Math.max(0, Math.min(frame.count - 1, (int) Math.floor((x - frame.origin) / frame.step)));
    }

    double priceAt(double y) {
        current();
        return frame == null ? Double.NaN : frame.price(y);
    }

    private double executionRadius() {
        return Math.max(4.5, Math.min(7, frame.step * 0.45));
    }

    /** Outdated order data is drawn greyed out, so it cannot be mistaken for the current state. */
    private Color tradeColour(TradeMarker marker) {
        if (marker.kind() == TradeMarker.Kind.POSITION_ENTRY) return ENTRY;
        Color colour = marker.side() == OrderDraft.Side.BUY ? UP : DOWN;
        return marker.stale() ? colour.interpolate(Color.GRAY, 0.65) : colour;
    }

    private void strokeLine(GraphicsContext graphics, IndicatorLine line, java.util.function.DoubleUnaryOperator scale,
                            Color colour, double width) {
        if (line.style() == IndicatorLine.Style.DOTS) {
            // One marker per bar, e.g. the Parabolic SAR; sized with the candle spacing.
            double radius = Math.max(1.2, Math.min(2.5, frame.step * 0.18));
            graphics.setFill(colour);
            for (int i = 0; i < frame.count; i++) {
                double value = line.at(frame.first + i);
                if (Double.isNaN(value)) continue;
                graphics.fillOval(frame.x(i) - radius, scale.applyAsDouble(value) - radius, 2 * radius, 2 * radius);
            }
            return;
        }
        if (line.style() == IndicatorLine.Style.STEP) {
            strokeSteps(graphics, line, scale, colour, width);
            return;
        }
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

    /**
     * A level that holds across each bar and jumps where it changes, e.g. the pivot levels of a
     * day. On the price scale each stretch carries its short name at its right end.
     */
    private void strokeSteps(GraphicsContext graphics, IndicatorLine line, java.util.function.DoubleUnaryOperator scale,
                             Color colour, double width) {
        graphics.setStroke(colour);
        graphics.setFill(colour);
        graphics.setLineWidth(width);
        graphics.setFont(LABEL);
        graphics.setTextBaseline(VPos.BOTTOM);
        boolean named = line.label().length() <= 2;
        int start = -1;
        for (int i = 0; i <= frame.count; i++) {
            double value = i < frame.count ? line.at(frame.first + i) : Double.NaN;
            double open = start < 0 ? Double.NaN : line.at(frame.first + start);
            if (start >= 0 && value == open) continue;
            if (start >= 0) {
                double y = snap(scale.applyAsDouble(open));
                double from = frame.x(start) - frame.step / 2;
                double to = frame.x(i - 1) + frame.step / 2;
                graphics.strokeLine(from, y, to, y);
                if (named && to - from > 30) graphics.fillText(line.label(), Math.min(to, frame.plotRight) - textWidth(line.label()) - 3, y - 1);
                // The jump itself is drawn only where the level moves on, not across a gap.
                if (!Double.isNaN(value)) graphics.strokeLine(to, y, to, snap(scale.applyAsDouble(value)));
            }
            start = Double.isNaN(value) ? -1 : i;
        }
        graphics.setTextBaseline(VPos.BASELINE);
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
        return textWidth(text, LABEL);
    }

    private static double textWidth(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    private int hoveredIndex() {
        return Math.max(0, Math.min(frame.count - 1, (int) Math.floor((mouseX - frame.origin) / frame.step)));
    }

    /** Decimals a price really has: rounded to four first, so 75.959999 counts as 75.96. */
    static int priceScale(BigDecimal value) {
        return Math.max(0, value.setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().scale());
    }

    private static boolean rising(Candle candle) {
        return candle.close().compareTo(candle.open()) >= 0;
    }

    /**
     * The colour of the candle at this index. A candle whose open equals its close (an index
     * with one value per second, a quiet minute) has no direction of its own and takes it from
     * the close before, so a falling run of flat candles is red and not green throughout.
     */
    private boolean rising(int index) {
        Candle candle = candles.get(index);
        int own = candle.close().compareTo(candle.open());
        if (own != 0 || index == 0) return own >= 0;
        for (int i = index - 1; i >= 0 && i >= index - 600; i--) {
            int before = candle.close().compareTo(candles.get(i).close());
            if (before != 0) return before > 0;
        }
        return true;
    }

    private static double snap(double value) {
        return Math.floor(value) + 0.5;
    }

    /** Geometry and value ranges of one rendering pass. */
    private static final class Frame {
        int first;
        int count;
        double step;
        /** Empty slots left of the first candle, and where that candle begins. */
        int lead;
        double origin;
        double plotRight;
        double priceBottom;
        double volumeTop;
        double volumeBottom;
        /** Where the row of the time labels begins; below the picture and the marks at its lower edge. */
        double axisTop;
        double minimum;
        double maximum;
        double volumeMaximum;
        DecimalFormat priceFormat = AxisTicks.priceFormat(2);
        List<Pane> panes = new ArrayList<>();

        double top;
        double left;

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
                        boolean showVolume, double top, List<IndicatorResult> indicators, double left, double[] included,
                        double marks) {
            Frame frame = new Frame();
            frame.top = top;
            frame.left = left;
            frame.first = viewport.first();
            frame.count = viewport.count();
            frame.plotRight = width - RIGHT;
            // A handful of candles never stretches across the whole plot: the slot has a maximum width.
            frame.step = Math.min(frame.plotWidth() / viewport.slots(), MAX_STEP);
            frame.lead = viewport.lead();
            frame.origin = left + frame.lead * frame.step;
            frame.axisTop = height - BOTTOM;
            frame.volumeBottom = frame.axisTop - marks;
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
            frame.scale(candles, viewport, included);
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
                for (double guide : pane.result.spec().guides()) {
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

        private void scale(List<Candle> candles, ChartViewport viewport, double[] included) {
            double low = Double.POSITIVE_INFINITY;
            double high = Double.NEGATIVE_INFINITY;
            double[] volumes = new double[count];
            for (int i = first; i < first + count; i++) {
                Candle candle = candles.get(i);
                low = Math.min(low, candle.low().doubleValue());
                high = Math.max(high, candle.high().doubleValue());
                volumes[i - first] = candle.volume().doubleValue();
            }
            volumeMaximum = VolumeScale.maximum(volumes);
            if (viewport.manualPrice()) {
                low = viewport.priceMinimum();
                high = viewport.priceMaximum();
            } else {
                for (double price : included) {
                    if (!(price > 0) || Double.isInfinite(price)) continue;
                    low = Math.min(low, price);
                    high = Math.max(high, price);
                }
                double padding = (high - low) * 0.06;
                if (padding == 0) padding = Math.max(Math.abs(high) * 0.005, 0.01);
                low -= padding;
                high += padding;
            }
            minimum = low;
            maximum = high;
        }

        double plotWidth() {
            return Math.max(1, plotRight - left);
        }

        double x(int offset) {
            return origin + (offset + 0.5) * step;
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
