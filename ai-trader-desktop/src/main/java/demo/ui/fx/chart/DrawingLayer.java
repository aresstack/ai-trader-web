package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.AttributePrompt;
import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingEditing;
import com.aresstack.aitrader.analysis.drawing.DrawingHitTest;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.DrawingTools;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Drawings of one chart: rendering, selection, creation and editing with the mouse.
 *
 * <p>The model, geometry and edit operations live in {@code analysis.drawing}; this class only
 * translates mouse gestures and paints the shapes the tools produce. Outside drawing mode a press
 * that hits no drawing returns {@code false}, so the chart keeps its normal pan and zoom.
 */
public final class DrawingLayer {
    private static final Font LABEL = Font.font("System", 11);
    private static final double HANDLE = 7;
    private static final double DRAG_THRESHOLD = 4;

    private final DrawingTools tools;
    private final DrawingHitTest hitTest;
    private final DrawingEditing editing;
    private final List<Drawing> drawings = new ArrayList<>();
    private final List<Consumer<DrawingTool>> toolListeners = new ArrayList<>();
    private Consumer<List<Drawing>> onChange = values -> { };
    private Function<AttributePrompt, Optional<String>> prompter = prompt -> Optional.empty();
    private DrawingStyle defaultStyle = DrawingStyle.DEFAULT;
    private DrawingTool activeTool;
    private String selectedId;

    // Creation: the drawing under construction, how many anchors are fixed, where the gesture began.
    private Drawing pending;
    private int placed;
    private double pressX;
    private double pressY;

    // Editing: the drawing as it was when the drag began and the handle being dragged (-1 = body).
    private Drawing original;
    private int handle;
    private DrawingTool.Edge edge;
    private boolean changed;
    /** The drawing with prices of its own under the mouse; their labels show as long as it stays there. */
    private String pointedId;
    /** Where the last pass wrote these labels: left, top, right, bottom. */
    private final List<double[]> tags = new ArrayList<>();
    private boolean dark;

    public DrawingLayer(DrawingTools tools) {
        this.tools = tools;
        this.hitTest = new DrawingHitTest(tools);
        this.editing = new DrawingEditing(tools);
    }

    public DrawingTools tools() {
        return tools;
    }

    // ── State ──────────────────────────────────────────────────

    /** Replace all drawings, e.g. after switching the instrument; fires no change. */
    public void setDrawings(List<Drawing> values) {
        drawings.clear();
        drawings.addAll(values == null ? List.of() : values);
        pending = null;
        original = null;
        selectedId = null;
    }

    public List<Drawing> drawings() {
        return List.copyOf(drawings);
    }

    /** Called with all drawings after every completed change, for persistence. */
    public void setOnChange(Consumer<List<Drawing>> handler) {
        onChange = handler == null ? values -> { } : handler;
    }

    /** Asks the user for a tool's attribute, e.g. a text; empty cancels the drawing. */
    public void setPrompter(Function<AttributePrompt, Optional<String>> handler) {
        prompter = handler == null ? prompt -> Optional.empty() : handler;
    }

    public void addToolListener(Consumer<DrawingTool> listener) {
        toolListeners.add(listener);
    }

    /** Stroke for new drawings. */
    public DrawingStyle defaultStyle() {
        return defaultStyle;
    }

    public void setDefaultStyle(DrawingStyle style) {
        defaultStyle = style == null ? DrawingStyle.DEFAULT : style;
    }

    /** Enter drawing mode with a tool, or leave it with {@code null}. */
    public void setActiveTool(DrawingTool tool) {
        pending = null;
        activeTool = tool;
        toolListeners.forEach(listener -> listener.accept(tool));
    }

    public DrawingTool activeTool() {
        return activeTool;
    }

    public boolean drawingMode() {
        return activeTool != null;
    }

    public Optional<Drawing> selected() {
        return drawings.stream().filter(drawing -> drawing.id().equals(selectedId)).findFirst();
    }

    /** What the user is busy with: the drawing under construction, else the selected one. */
    public Optional<Drawing> inHand() {
        return pending != null ? Optional.of(pending) : selected();
    }

    void setDark(boolean value) {
        dark = value;
    }

    public void select(String id) {
        selectedId = id;
    }

    /** Change the selected drawing, e.g. its style; fires a change. */
    public boolean updateSelected(UnaryOperator<Drawing> change) {
        Optional<Drawing> selected = selected();
        if (selected.isEmpty()) return false;
        replace(change.apply(selected.get()));
        fireChange();
        return true;
    }

    public boolean deleteSelected() {
        if (selectedId == null || !drawings.removeIf(drawing -> drawing.id().equals(selectedId))) return false;
        selectedId = null;
        fireChange();
        return true;
    }

    /** Who made a drawing is kept in this attribute; without it the user did. */
    public static final String AUTHOR = "by";
    /** The value of {@link #AUTHOR} for what an advisor drew. */
    public static final String ADVISOR = "advisor";

    /** Set to {@code true} on what is drawn for a moment only, e.g. in a lesson: it is shown and never saved. */
    public static final String PASSING = "passing";

    public static boolean passing(Drawing drawing) {
        return "true".equals(drawing.attribute(PASSING));
    }

    /** Whether an advisor made the drawing. A drawing the user changes afterwards stays the advisor's. */
    public static boolean byAdvisor(Drawing drawing) {
        return ADVISOR.equals(drawing.attribute(AUTHOR));
    }

    /** Add a finished drawing that was not made with the mouse, e.g. by an advisor; fires a change. */
    public void add(Drawing drawing) {
        drawings.removeIf(other -> other.id().equals(drawing.id()));
        drawings.add(drawing);
        fireChange();
    }

    /** Remove drawings by id; fires a change when any was there. */
    public boolean remove(java.util.Collection<String> ids) {
        if (!drawings.removeIf(drawing -> ids.contains(drawing.id()))) return false;
        if (selectedId != null && ids.contains(selectedId)) selectedId = null;
        fireChange();
        return true;
    }

    public boolean clear() {
        if (drawings.isEmpty()) return false;
        drawings.clear();
        selectedId = null;
        fireChange();
        return true;
    }

    /**
     * Escape: abort a drawing under construction, else leave drawing mode, else drop the selection.
     *
     * @return whether anything changed
     */
    public boolean cancel() {
        if (pending != null) {
            pending = null;
            return true;
        }
        if (activeTool != null) {
            setActiveTool(null);
            return true;
        }
        if (selectedId != null) {
            selectedId = null;
            return true;
        }
        return false;
    }

    // ── Mouse ──────────────────────────────────────────────────

    /** Primary press inside the price area; {@code true} when the layer takes the gesture. */
    public boolean press(double x, double y, ChartProjection projection) {
        pressX = x;
        pressY = y;
        if (pending != null) {
            fixFloatingAnchor(projection.point(x, y), projection);
            return true;
        }
        Optional<DrawingHitTest.Hit> hit = hitTest.at(drawings, selectedId, projection, x, y);
        boolean editSelected = hit.isPresent() && hit.get().onHandle() && hit.get().drawing().id().equals(selectedId);
        if (activeTool != null && !editSelected) {
            start(projection.point(x, y), projection);
            return true;
        }
        if (hit.isEmpty()) {
            selectedId = null;
            return false;
        }
        selectedId = hit.get().drawing().id();
        original = hit.get().drawing();
        handle = hit.get().handle();
        edge = hit.get().edge();
        changed = false;
        return true;
    }

    public void drag(double x, double y, ChartProjection projection) {
        if (pending != null) {
            DrawingTool tool = toolOf(pending);
            if (tool != null && tool.anchorCount() == 0) {
                ChartPoint last = pending.anchors().get(pending.anchors().size() - 1);
                if (Math.hypot(projection.x(last) - x, projection.y(last) - y) >= 3) {
                    List<ChartPoint> anchors = new ArrayList<>(pending.anchors());
                    anchors.add(projection.point(x, y));
                    pending = pending.withAnchors(anchors);
                }
            } else {
                moveFloatingAnchor(x, y, projection);
            }
            return;
        }
        if (original == null) return;
        Drawing moved = edge != null ? editing.moveEdge(original, edge, x - pressX, y - pressY, projection)
                : handle >= 0 ? editing.moveHandle(original, handle, x, y, projection)
                : editing.move(original, x - pressX, y - pressY, projection);
        changed = changed || Math.hypot(x - pressX, y - pressY) >= 1;
        replace(moved);
    }

    public void release(double x, double y, ChartProjection projection) {
        if (pending != null) {
            DrawingTool tool = toolOf(pending);
            if (tool != null && tool.anchorCount() == 0) {
                if (pending.anchors().size() > 1) commit(projection);
                else pending = null;
            } else if (tool != null && tool.oneGesture()) {
                moveFloatingAnchor(x, y, projection);
                commit(projection);
            } else if (Math.hypot(x - pressX, y - pressY) >= DRAG_THRESHOLD) {
                // Press-drag-release places the anchor; a plain click leaves it floating until the next click.
                fixFloatingAnchor(projection.point(x, y), projection);
            }
            return;
        }
        if (original != null && changed) fireChange();
        original = null;
    }

    /** Pointer moved without a button: the floating anchor of a drawing under construction follows. */
    public boolean hover(double x, double y, ChartProjection projection) {
        if (pending == null) return false;
        moveFloatingAnchor(x, y, projection);
        return true;
    }

    /** Select the drawing under a pixel, e.g. for its context menu. */
    public Optional<Drawing> selectAt(double x, double y, ChartProjection projection) {
        Optional<DrawingHitTest.Hit> hit = hitTest.at(drawings, selectedId, projection, x, y);
        selectedId = hit.map(value -> value.drawing().id()).orElse(null);
        return hit.map(DrawingHitTest.Hit::drawing);
    }

    public Cursor cursor(double x, double y, ChartProjection projection) {
        if (activeTool != null || pending != null) return Cursor.CROSSHAIR;
        Optional<DrawingHitTest.Hit> hit = hitTest.at(drawings, selectedId, projection, x, y);
        if (hit.isEmpty()) return Cursor.DEFAULT;
        DrawingTool.Edge under = hit.get().edge();
        return under != null ? under.sideways() ? Cursor.H_RESIZE : Cursor.V_RESIZE : hit.get().onHandle() ? Cursor.MOVE : Cursor.HAND;
    }

    /** The mouse is here now, or outside the prices: the drawing under it whose prices are to be named, if it has any. */
    void point(double x, double y, ChartProjection projection) {
        pointedId = projection == null || activeTool != null || pending != null ? null
                : hitTest.at(drawings, selectedId, projection, x, y).map(DrawingHitTest.Hit::drawing)
                .filter(drawing -> ChanceRiskTool.levels(drawing).isPresent()).map(Drawing::id).orElse(null);
    }

    /** The rectangle a drawing fills in the picture: left, top, right, bottom; null when there is no such drawing or nothing of it to see. */
    double[] area(String id, ChartProjection projection) {
        Drawing drawing = drawings.stream().filter(found -> found.id().equals(id)).findFirst().orElse(null);
        DrawingTool tool = drawing == null ? null : toolOf(drawing);
        return tool == null ? null : DrawingShape.around(tool.shapes(drawing, projection)).orElse(null);
    }

    /** The exact price of the edge under a pixel, e.g. of a stop, for a menu that offers something at that price; empty without one. */
    Optional<Double> priceAt(double x, double y, ChartProjection projection) {
        return hitTest.at(drawings, selectedId, projection, x, y)
                .filter(hit -> hit.edge() != null ? !hit.edge().sideways() : hit.onHandle() && ChanceRiskTool.ID.equals(hit.drawing().tool()))
                .map(hit -> hit.drawing().anchor(hit.handle()).price());
    }

    private void start(ChartPoint point, ChartProjection projection) {
        int anchors = activeTool.anchorCount();
        pending = Drawing.create(activeTool.id(), List.of(point), defaultStyle);
        placed = 1;
        if (anchors == 1) {
            commit(projection);
        } else if (anchors > 1) {
            pending = pending.withAnchors(List.of(point, point));
        }
    }

    private void fixFloatingAnchor(ChartPoint point, ChartProjection projection) {
        DrawingTool tool = toolOf(pending);
        if (tool == null || tool.anchorCount() == 0) return;
        pending = pending.withAnchor(pending.anchors().size() - 1, point);
        placed = pending.anchors().size();
        if (placed >= tool.anchorCount()) {
            commit(projection);
        } else {
            List<ChartPoint> anchors = new ArrayList<>(pending.anchors());
            anchors.add(point);
            pending = pending.withAnchors(anchors);
        }
    }

    private void moveFloatingAnchor(double x, double y, ChartProjection projection) {
        if (pending.anchors().size() <= placed) return;
        pending = pending.withAnchor(pending.anchors().size() - 1, projection.point(x, y));
    }

    private void commit(ChartProjection projection) {
        Drawing drawing = pending;
        pending = null;
        DrawingTool tool = toolOf(drawing);
        if (tool == null) return;
        // Whoever draws a plan goes on with this one, not with a second.
        if (tool.oneGesture()) setActiveTool(null);
        else if (tool.anchorCount() > 1) {
            // Let the tool normalise its last anchor, e.g. a channel centres its width handle.
            int last = drawing.anchors().size() - 1;
            ChartPoint point = drawing.anchor(last);
            drawing = tool.moveAnchor(drawing, last, projection.x(point), projection.y(point), projection);
        }
        drawing = tool.finish(drawing, projection);
        Optional<AttributePrompt> prompt = tool.prompt();
        if (prompt.isPresent()) {
            Optional<String> value = prompter.apply(prompt.get());
            if (value.isEmpty() || value.get().isBlank()) return;
            drawing = drawing.withAttribute(prompt.get().key(), value.get());
        }
        drawings.add(drawing);
        selectedId = drawing.id();
        fireChange();
    }

    private void replace(Drawing drawing) {
        for (int i = 0; i < drawings.size(); i++) {
            if (drawings.get(i).id().equals(drawing.id())) {
                drawings.set(i, drawing);
                return;
            }
        }
    }

    private DrawingTool toolOf(Drawing drawing) {
        return tools.find(drawing.tool()).orElse(null);
    }

    private void fireChange() {
        onChange.accept(List.copyOf(drawings));
    }

    // ── Rendering ──────────────────────────────────────────────

    /** Paint all drawings, the one under construction and the handles of the selection. */
    public void render(GraphicsContext graphics, ChartProjection projection, Color themeColour, Color background) {
        graphics.save();
        graphics.beginPath();
        graphics.rect(projection.left(), projection.top(), projection.right() - projection.left(),
                projection.bottom() - projection.top());
        graphics.clip();
        for (Drawing drawing : drawings) paint(graphics, drawing, projection, themeColour);
        if (pending != null) paint(graphics, pending, projection, themeColour);
        Drawing selection = pending != null ? pending : selected().orElse(null);
        if (selection != null) paintHandles(graphics, selection, projection, themeColour, background);
        graphics.restore();
    }

    private void paint(GraphicsContext graphics, Drawing drawing, ChartProjection projection, Color themeColour) {
        DrawingTool tool = toolOf(drawing);
        if (tool == null) return;
        Color colour = colour(drawing.style(), themeColour);
        double width = drawing.style().width();
        double[] dashes = dashes(drawing.style(), width);
        graphics.setLineDashes(dashes);
        for (DrawingShape shape : tool.shapes(drawing, projection)) {
            graphics.setStroke(colour);
            graphics.setLineWidth(width);
            graphics.setLineDashes(dashes);
            switch (shape) {
                case DrawingShape.Line line -> {
                    if (line.guide()) {
                        graphics.setLineWidth(Math.max(0.75, width * 0.6));
                        graphics.setLineDashes(4, 4);
                    }
                    graphics.strokeLine(line.x1(), line.y1(), line.x2(), line.y2());
                }
                case DrawingShape.Polyline polyline -> {
                    double[] xs = polyline.points().stream().mapToDouble(DrawingShape.Point::x).toArray();
                    double[] ys = polyline.points().stream().mapToDouble(DrawingShape.Point::y).toArray();
                    if (polyline.closed()) {
                        if (polyline.filled()) {
                            graphics.setFill(colour.deriveColor(0, 1, 1, 0.12));
                            graphics.fillPolygon(xs, ys, xs.length);
                        }
                        graphics.strokePolygon(xs, ys, xs.length);
                    } else {
                        graphics.strokePolyline(xs, ys, xs.length);
                    }
                }
                case DrawingShape.Rectangle rect -> {
                    if (rect.filled()) {
                        graphics.setFill(colour.deriveColor(0, 1, 1, 0.12));
                        graphics.fillRect(rect.x(), rect.y(), rect.width(), rect.height());
                    }
                    graphics.strokeRect(rect.x(), rect.y(), rect.width(), rect.height());
                }
                case DrawingShape.Ellipse ellipse -> {
                    double x = ellipse.centerX() - ellipse.radiusX();
                    double y = ellipse.centerY() - ellipse.radiusY();
                    if (ellipse.filled()) {
                        graphics.setFill(colour.deriveColor(0, 1, 1, 0.12));
                        graphics.fillOval(x, y, ellipse.radiusX() * 2, ellipse.radiusY() * 2);
                    }
                    graphics.strokeOval(x, y, ellipse.radiusX() * 2, ellipse.radiusY() * 2);
                }
                case DrawingShape.Area area -> {
                    double[] xs = area.points().stream().mapToDouble(DrawingShape.Point::x).toArray();
                    double[] ys = area.points().stream().mapToDouble(DrawingShape.Point::y).toArray();
                    graphics.setFill(colour.deriveColor(0, 1, 1, 0.08));
                    graphics.fillPolygon(xs, ys, xs.length);
                }
                case DrawingShape.Zone zone -> {
                    graphics.setFill(colour(zone.role()).deriveColor(0, 1, 1, busy(drawing) ? 0.17 : 0.11));
                    graphics.fillRect(zone.x(), zone.y(), zone.width(), zone.height());
                }
                case DrawingShape.Level level -> {
                    graphics.setStroke(colour(level.role()));
                    graphics.setLineWidth(busy(drawing) ? 1.5 : 1);
                    graphics.setLineDashes((double[]) null);
                    graphics.strokeLine(level.x1(), ChartPlot.snap(level.y()), level.x2(), ChartPlot.snap(level.y()));
                }
                case DrawingShape.Text text -> {
                    graphics.setFill(colour);
                    graphics.setFont(LABEL);
                    graphics.setTextAlign(TextAlignment.LEFT);
                    graphics.setTextBaseline(VPos.BASELINE);
                    graphics.fillText(text.text(), text.x(), text.y());
                }
            }
        }
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1);
    }

    private void paintHandles(GraphicsContext graphics, Drawing drawing, ChartProjection projection,
                              Color themeColour, Color background) {
        DrawingTool tool = toolOf(drawing);
        if (tool == null) return;
        Color colour = tool.styled() ? colour(drawing.style(), themeColour) : colour(DrawingShape.Role.ENTRY);
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1.5);
        List<DrawingShape.Point> handles = tool.handles(drawing, projection);
        for (DrawingShape.Point point : handles) {
            graphics.setFill(background);
            graphics.fillRect(point.x() - HANDLE / 2, point.y() - HANDLE / 2, HANDLE, HANDLE);
            graphics.setStroke(colour);
            graphics.strokeRect(point.x() - HANDLE / 2, point.y() - HANDLE / 2, HANDLE, HANDLE);
        }
        graphics.setLineWidth(1);
    }

    /** Taken in hand: made, changed or selected right now. */
    private boolean busy(Drawing drawing) {
        return pending != null ? pending.id().equals(drawing.id()) : drawing.id().equals(selectedId);
    }

    /** The colours the price lines of a trade have everywhere. */
    private Color colour(DrawingShape.Role role) {
        return PriceLineLayer.colour(kind(role), dark);
    }

    private static Kind kind(DrawingShape.Role role) {
        return switch (role) {
            case ENTRY -> Kind.ENTRY;
            case STOP -> Kind.STOP;
            case TARGET -> Kind.TARGET;
        };
    }

    /** The trade whose prices are named: the one in hand, else the one under the mouse; as far as it is in the picture. */
    private Optional<Drawing> named(ChartProjection projection) {
        return (pending != null ? Optional.of(pending) : selected().filter(drawing -> ChanceRiskTool.ID.equals(drawing.tool()))
                .or(() -> drawings.stream().filter(drawing -> drawing.id().equals(pointedId)).findFirst()))
                .filter(drawing -> ChanceRiskTool.ID.equals(drawing.tool())).map(drawing -> ChanceRiskTool.whole(drawing, projection))
                .filter(drawing -> ChanceRiskTool.box(drawing, projection).filter(box -> box.right() >= projection.left() && box.left() <= projection.right()).isPresent());
    }

    /** The prices {@link #drawHover} writes at the axis. */
    List<Double> namedPrices(ChartProjection projection) {
        return named(projection).flatMap(ChanceRiskTool::levels).map(levels -> List.of(levels.entry(), levels.stop(), levels.target())).orElse(List.of());
    }

    /** What lies over the picture: the prices of the trade in hand or under the mouse, at its edges and on the axis. */
    void drawHover(GraphicsContext graphics, ChartPlot plot, ChartProjection projection) {
        tags.clear();
        Drawing whole = named(projection).orElse(null);
        if (whole == null) return;
        ChanceRiskTool.Box box = ChanceRiskTool.box(whole, projection).orElseThrow();
        ChanceRiskTool.Levels levels = ChanceRiskTool.levels(whole).orElseThrow();
        double middle = Math.max(plot.left(), box.left()) / 2 + Math.min(plot.right(), box.right()) / 2;
        tags.addAll(PriceLineLayer.name(graphics, plot, Kind.ENTRY, PriceLineLayer.name(Kind.ENTRY), levels.entry(), middle));
        for (Kind kind : List.of(Kind.TARGET, Kind.STOP)) {
            double price = kind == Kind.STOP ? levels.stop() : levels.target();
            double percent = (price / levels.entry() - 1) * 100;
            tags.addAll(PriceLineLayer.name(graphics, plot, kind, PriceLineLayer.name(kind)
                    + String.format(java.util.Locale.GERMANY, " %s%.1f %%", percent < 0 ? "−" : "+", Math.abs(percent)), price, middle));
        }
    }

    /** Where the picture names the prices of a trade right now: what the user means to buy is nobody else's business. */
    List<double[]> tags() {
        return List.copyOf(tags);
    }

    static Color colour(DrawingStyle style, Color themeColour) {
        return style.colour().isEmpty() ? themeColour : Color.web(style.colour());
    }

    private static double[] dashes(DrawingStyle style, double width) {
        return switch (style.dash()) {
            case SOLID -> null;
            case DASHED -> new double[] {6 + width * 2, 4 + width};
            case DOTTED -> new double[] {Math.max(1, width), 2 + width * 1.5};
        };
    }
}
