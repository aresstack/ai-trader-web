package com.aresstack.aitrader.analysis.drawing;

/** Editing operations on drawings in pixel deltas, translated back into time and price. */
public final class DrawingEditing {
    private final DrawingTools tools;

    public DrawingEditing(DrawingTools tools) {
        this.tools = tools;
    }

    /** Move the whole drawing by a pixel delta; every anchor keeps its position relative to the others. */
    public Drawing move(Drawing drawing, double dx, double dy, ChartProjection projection) {
        return tool(drawing).move(drawing, dx, dy, projection);
    }

    /** Drag one handle to a pixel position; the tool decides how the other anchors follow. */
    public Drawing moveHandle(Drawing drawing, int handle, double x, double y, ChartProjection projection) {
        return tool(drawing).moveAnchor(drawing, handle, x, y, projection);
    }

    /** Move one edge by a pixel delta, which counts in the direction of the edge only. */
    public Drawing moveEdge(Drawing drawing, DrawingTool.Edge edge, double dx, double dy, ChartProjection projection) {
        ChartPoint point = drawing.anchor(edge.anchor());
        double x = projection.x(point), y = projection.y(point);
        return edge.sideways() ? tool(drawing).moveAnchor(drawing, edge.anchor(), x + dx, y, projection)
                : tool(drawing).moveAnchor(drawing, edge.anchor(), x, y + dy, projection);
    }

    private DrawingTool tool(Drawing drawing) {
        return tools.find(drawing.tool()).orElseThrow(() -> new IllegalArgumentException("Unknown drawing tool: " + drawing.tool()));
    }

    /** Change the width of a trend channel to a vertical pixel distance between its lines. */
    public Drawing setChannelWidth(Drawing drawing, double offset, ChartProjection projection) {
        if (!TrendChannelTool.ID.equals(drawing.tool())) throw new IllegalArgumentException("Not a trend channel.");
        return TrendChannelTool.withOffset(drawing, offset, projection);
    }
}
