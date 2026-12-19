package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.AttributeOption;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.analytics.FibonacciAnalysis;
import com.aresstack.aitrader.analysis.drawing.analytics.Level;
import com.aresstack.aitrader.analysis.drawing.analytics.Ratio;

import java.util.ArrayList;
import java.util.List;

/**
 * Fibonacci retracement: horizontal levels between a swing's start (0 %) and end (100 %).
 * The attribute {@code levels=extended} adds the extensions 161,8 %, 261,8 % and 423,6 %;
 * {@code extend=right} lets the levels run to the right edge of the chart.
 */
public final class FibonacciRetracementTool implements DrawingTool {
    public static final String ID = "fibonacci-retracement";

    @Override public String id() { return ID; }

    @Override public String label() { return "Fibonacci-Retracement"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M3 4 H21 M3 9 H21 M3 13 H21 M3 20 H21 M5 20 L19 4"; }

    @Override public int anchorCount() { return 2; }

    @Override public boolean extendable() { return true; }

    /** Switches the extensions 161,8 % to 423,6 % on. */
    public static final AttributeOption EXTENSIONS = new AttributeOption("levels", "extended", "Fibonacci-Erweiterungen anzeigen");

    @Override public List<AttributeOption> options() { return List.of(EXTENSIONS); }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        double x1 = Math.min(a.x(), b.x());
        double x2 = drawing.attribute("extend").isEmpty() ? Math.max(a.x(), b.x()) : projection.right();
        List<DrawingShape> shapes = new ArrayList<>();
        shapes.add(new Line(a.x(), a.y(), b.x(), b.y(), true));
        for (Level level : levels(drawing)) {
            double y = projection.y(level.position());
            shapes.add(new Line(x1, y, x2, y));
            shapes.add(new DrawingShape.Text(x1 + Pixels.LABEL_GAP, y - Pixels.LABEL_GAP,
                    level.ratio().label() + "  " + projection.formatPrice(level.position())));
        }
        return shapes;
    }

    /** The price levels of a drawing. */
    public static List<Level> levels(Drawing drawing) {
        List<Ratio> ratios = EXTENSIONS.isOn(drawing)
                ? FibonacciAnalysis.EXTENDED : FibonacciAnalysis.RETRACEMENT;
        return FibonacciAnalysis.retracement(drawing.anchor(0).price(), drawing.anchor(1).price(), ratios);
    }
}
