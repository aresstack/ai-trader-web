package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Straight line between two freely chosen time/price points, optionally extended to the right. */
public final class TrendLineTool implements DrawingTool {
    public static final String ID = "trend-line";

    @Override public String id() { return ID; }

    @Override public String label() { return "Trendlinie"; }

    @Override public String icon() { return "M4 19 L20 5 M4 19 H4.01 M20 5 H20.01"; }

    @Override public int anchorCount() { return 2; }

    @Override public boolean extendable() { return true; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        List<DrawingShape.Point> points = handles(drawing, projection);
        return List.of(LineGeometry.segment(points.get(0), points.get(1), drawing.attribute("extend"), projection, false));
    }
}
