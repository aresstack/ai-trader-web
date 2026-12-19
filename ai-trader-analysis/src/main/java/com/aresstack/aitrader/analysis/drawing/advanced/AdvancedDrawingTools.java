package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.DrawingTools;

import java.util.List;

/** The advanced tools in toolbar order. */
public final class AdvancedDrawingTools {
    /** Menu section of Fibonacci, Gann and regression. */
    public static final String ANALYSIS = "Fibonacci, Gann & Regression";
    /** Menu section of text, arrows and geometric shapes. */
    public static final String SHAPES = "Formen & Text";

    private AdvancedDrawingTools() {
    }

    /** New instances of every advanced tool: analysis tools first, then shapes and text. */
    public static List<DrawingTool> all() {
        return List.of(
                new FibonacciRetracementTool(), new FibonacciFanTool(), new FibonacciArcTool(),
                new FibonacciTimeZoneTool(), new GannFanTool(), new RegressionChannelTool(),
                new TextTool(), new ArrowTool(), new CircleTool(), new EllipseTool(),
                new TriangleTool(), new FreehandTool());
    }

    /** Register every advanced tool in a registry, e.g. {@link DrawingTools#standard()}. */
    public static DrawingTools registerInto(DrawingTools tools) {
        for (DrawingTool tool : all()) tools.register(tool);
        return tools;
    }

    /** The basic tools of the chart plus every advanced tool. */
    public static DrawingTools complete() {
        return registerInto(DrawingTools.standard());
    }
}
