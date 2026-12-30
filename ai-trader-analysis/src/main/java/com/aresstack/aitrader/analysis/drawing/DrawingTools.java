package com.aresstack.aitrader.analysis.drawing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Registry of drawing tools in toolbar order; {@link #standard()} holds the basic tools.
 * Further tools, e.g. Fibonacci, register themselves here instead of extending a switch.
 */
public final class DrawingTools {
    private final Map<String, DrawingTool> tools = new LinkedHashMap<>();

    /** The basic tools: chance and risk of a trade, trend line, trend channel, horizontal and vertical line, rectangle. */
    public static DrawingTools standard() {
        return new DrawingTools()
                .register(new ChanceRiskTool())
                .register(new TrendLineTool())
                .register(new TrendChannelTool())
                .register(new HorizontalLineTool())
                .register(new VerticalLineTool())
                .register(new RectangleTool());
    }

    public synchronized DrawingTools register(DrawingTool tool) {
        if (tools.containsKey(tool.id())) throw new IllegalArgumentException("Tool already registered: " + tool.id());
        tools.put(tool.id(), tool);
        return this;
    }

    public synchronized Optional<DrawingTool> find(String id) {
        return Optional.ofNullable(tools.get(id));
    }

    public synchronized List<DrawingTool> all() {
        return new ArrayList<>(tools.values());
    }
}
