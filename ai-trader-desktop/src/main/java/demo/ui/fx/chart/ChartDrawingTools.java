package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.DrawingTools;

/** The one place where the desktop chooses its drawing tools; further tool sets register here. */
public final class ChartDrawingTools {
    private ChartDrawingTools() {
    }

    public static DrawingTools create() {
        return DrawingTools.standard();
    }
}
