package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.analytics.GannFan;
import com.aresstack.aitrader.analysis.drawing.analytics.Ray;

import java.util.ArrayList;
import java.util.List;

/**
 * Gann fan: the nine Gann angles from an origin. The second anchor lies on the 1x1 line and so
 * fixes how much price one candle is worth.
 */
public final class GannFanTool implements DrawingTool {
    public static final String ID = "gann-fan";

    @Override public String id() { return ID; }

    @Override public String label() { return "Gann-Fächer"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M3 20 L21 3 M3 20 L21 8 M3 20 L21 13 M3 20 L21 17 M3 20 L8 3 M3 20 L14 3"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        List<DrawingShape> shapes = new ArrayList<>();
        for (Ray ray : rays(drawing, projection)) {
            Line line = Pixels.ray(ray, projection);
            shapes.add(line);
            Pixels.captionAtEnd(line, ray.ratio().label(), projection).ifPresent(shapes::add);
        }
        return shapes;
    }

    /** The rays in candle index and price. */
    public static List<Ray> rays(Drawing drawing, ChartProjection projection) {
        return GannFan.rays(projection.index(drawing.anchor(0).time()), drawing.anchor(0).price(),
                projection.index(drawing.anchor(1).time()), drawing.anchor(1).price());
    }
}
