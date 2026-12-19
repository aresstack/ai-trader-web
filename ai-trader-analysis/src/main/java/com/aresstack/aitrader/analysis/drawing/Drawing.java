package com.aresstack.aitrader.analysis.drawing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One drawing on a price chart, independent of any UI toolkit.
 *
 * <p>The geometry comes from the {@link DrawingTool} named by {@code tool}; the drawing only keeps
 * its anchors in time and price, its stroke and tool-specific attributes such as a text.
 *
 * @param id         stable identity, used for selection and persistence
 * @param tool       id of the tool in {@link DrawingTools}
 * @param anchors    anchors in business coordinates, as many as the tool needs
 * @param style      stroke
 * @param attributes tool-specific values, e.g. {@code extend=right} or a text
 */
public record Drawing(String id, String tool, List<ChartPoint> anchors, DrawingStyle style,
                      Map<String, String> attributes) {
    public Drawing {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Drawing id must not be blank.");
        if (tool == null || tool.isBlank()) throw new IllegalArgumentException("Drawing tool must not be blank.");
        anchors = List.copyOf(Objects.requireNonNull(anchors, "anchors"));
        if (anchors.isEmpty()) throw new IllegalArgumentException("A drawing needs at least one anchor.");
        style = Objects.requireNonNullElse(style, DrawingStyle.DEFAULT);
        attributes = Map.copyOf(attributes == null ? Map.of() : attributes);
    }

    /** A new drawing with a random id. */
    public static Drawing create(String tool, List<ChartPoint> anchors, DrawingStyle style) {
        return new Drawing(UUID.randomUUID().toString(), tool, anchors, style, Map.of());
    }

    public ChartPoint anchor(int index) {
        return anchors.get(index);
    }

    public String attribute(String key) {
        return attributes.getOrDefault(key, "");
    }

    public Drawing withAnchors(List<ChartPoint> values) {
        return new Drawing(id, tool, values, style, attributes);
    }

    public Drawing withAnchor(int index, ChartPoint value) {
        List<ChartPoint> copy = new ArrayList<>(anchors);
        copy.set(index, value);
        return withAnchors(copy);
    }

    public Drawing withStyle(DrawingStyle value) {
        return new Drawing(id, tool, anchors, value, attributes);
    }

    /** Set or, with an empty value, remove one attribute. */
    public Drawing withAttribute(String key, String value) {
        Map<String, String> copy = new LinkedHashMap<>(attributes);
        if (value == null || value.isEmpty()) copy.remove(key);
        else copy.put(key, value);
        return new Drawing(id, tool, anchors, style, copy);
    }
}
