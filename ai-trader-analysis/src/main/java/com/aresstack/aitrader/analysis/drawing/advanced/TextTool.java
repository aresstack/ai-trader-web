package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.AttributePrompt;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.List;
import java.util.Optional;

/** Text annotation anchored at a time and price; the text is asked for when it is placed. */
public final class TextTool implements DrawingTool {
    public static final String ID = "text";
    public static final String TEXT = "text";

    @Override public String id() { return ID; }

    @Override public String label() { return "Textanmerkung"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M5 5 H19 M12 5 V19 M9 19 H15"; }

    @Override public int anchorCount() { return 1; }

    @Override public Optional<AttributePrompt> prompt() {
        return Optional.of(new AttributePrompt(TEXT, "Text der Anmerkung"));
    }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point anchor = Pixels.anchor(drawing, 0, projection);
        String text = drawing.attribute(TEXT);
        return List.of(new DrawingShape.Text(anchor.x(), anchor.y(), text.isBlank() ? "Text" : text));
    }
}
