package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Editing operations on drawings in pixel deltas, translated back into time and price. */
public final class DrawingEditing {
    private final DrawingTools tools;

    public DrawingEditing(DrawingTools tools) {
        this.tools = tools;
    }

    /** Move the whole drawing by a pixel delta; every anchor keeps its position relative to the others. */
    public Drawing move(Drawing drawing, double dx, double dy, ChartProjection projection) {
        List<ChartPoint> moved = drawing.anchors().stream()
                .map(anchor -> projection.point(projection.x(anchor) + dx, projection.y(anchor) + dy)).toList();
        return drawing.withAnchors(moved);
    }

    /** Drag one handle to a pixel position; the tool decides how the other anchors follow. */
    public Drawing moveHandle(Drawing drawing, int handle, double x, double y, ChartProjection projection) {
        DrawingTool tool = tools.find(drawing.tool())
                .orElseThrow(() -> new IllegalArgumentException("Unknown drawing tool: " + drawing.tool()));
        return tool.moveAnchor(drawing, handle, x, y, projection);
    }

    /** Change the width of a trend channel to a vertical pixel distance between its lines. */
    public Drawing setChannelWidth(Drawing drawing, double offset, ChartProjection projection) {
        if (!TrendChannelTool.ID.equals(drawing.tool())) throw new IllegalArgumentException("Not a trend channel.");
        return TrendChannelTool.withOffset(drawing, offset, projection);
    }
}
