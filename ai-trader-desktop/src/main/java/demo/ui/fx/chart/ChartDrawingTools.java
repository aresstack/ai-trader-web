package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.DrawingTools;
import com.aresstack.aitrader.analysis.drawing.advanced.AdvancedDrawingTools;

/** The one place where the desktop chooses its drawing tools; further tool sets register here. */
public final class ChartDrawingTools {
    private ChartDrawingTools() {
    }

    public static DrawingTools create() {
        return AdvancedDrawingTools.registerInto(DrawingTools.standard());
    }
}
