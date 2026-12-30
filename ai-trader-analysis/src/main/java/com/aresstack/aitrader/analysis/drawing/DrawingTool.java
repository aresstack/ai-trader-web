package com.aresstack.aitrader.analysis.drawing;

import java.util.List;
import java.util.Optional;

/**
 * A drawing tool: its name and icon, how many anchors it takes and the shapes it draws.
 *
 * <p>Tools are registered in {@link DrawingTools}. Rendering, selection, handles, moving, styling
 * and persistence work on every registered tool without further code.
 */
public interface DrawingTool {
    /** Stable id, stored with every drawing. */
    String id();

    /** German name for tooltips and menus. */
    String label();

    /** Section of the tool menu, e.g. "Linien"; tools of one group are listed together. */
    default String group() {
        return "Linien";
    }

    /** SVG path on a 24×24 grid, drawn as an outline icon. */
    String icon();

    /**
     * Anchors placed by clicks; 0 means any number, placed while dragging (freehand).
     */
    int anchorCount();

    /** Screen shapes of a drawing for one rendering pass. */
    List<DrawingShape> shapes(Drawing drawing, ChartProjection projection);

    /** Handles shown for a selected drawing, one per anchor and in anchor order. */
    default List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        return drawing.anchors().stream()
                .map(anchor -> new DrawingShape.Point(projection.x(anchor), projection.y(anchor))).toList();
    }

    /**
     * Move one anchor to a pixel position. Tools override this when other anchors must follow,
     * e.g. a channel keeps its width while its base line is turned.
     */
    default Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        return drawing.withAnchor(anchor, projection.point(x, y));
    }

    /** Move the whole drawing by a pixel delta; every anchor keeps its position relative to the others. */
    default Drawing move(Drawing drawing, double dx, double dy, ChartProjection projection) {
        return drawing.withAnchors(drawing.anchors().stream()
                .map(anchor -> projection.point(projection.x(anchor) + dx, projection.y(anchor) + dy)).toList());
    }

    /**
     * An edge of a drawing that moves on its own.
     *
     * @param anchor   the anchor that goes with it
     * @param sideways whether it moves in time only, otherwise in price only
     */
    record Edge(int anchor, boolean sideways) {
    }

    /** The edge under a pixel; null where there is none. It can be taken without selecting the drawing first. */
    default Edge edge(Drawing drawing, double x, double y, ChartProjection projection) {
        return null;
    }

    /**
     * Whether one press makes the whole drawing, dragged on or not: up to two anchors come from the mouse, what is
     * missing the tool adds in {@link #finish}. Afterwards the mouse is free again.
     */
    default boolean oneGesture() {
        return false;
    }

    /** Whether colour, width and dash are up to the user; not for a drawing whose colours have a meaning. */
    default boolean styled() {
        return true;
    }

    /** Value asked from the user when the drawing is created, e.g. an annotation text. */
    default Optional<AttributePrompt> prompt() {
        return Optional.empty();
    }

    /**
     * Last step when a drawing is created, before it is stored; e.g. a freehand curve thins out
     * the points recorded while dragging.
     */
    default Drawing finish(Drawing drawing, ChartProjection projection) {
        return drawing;
    }

    /** Further on/off variants offered in the drawing's menu, e.g. Fibonacci extensions. */
    default List<AttributeOption> options() {
        return List.of();
    }

    /** What its points mean, for whoever names them instead of drawing; empty when that needs no word. */
    default String points() {
        return "";
    }

    /** Whether the drawing can be extended to the right edge (attribute {@code extend}). */
    default boolean extendable() {
        return false;
    }
}
