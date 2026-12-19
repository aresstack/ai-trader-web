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

    /** Whether the drawing can be extended to the right edge (attribute {@code extend}). */
    default boolean extendable() {
        return false;
    }
}
