package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.DrawingTools;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.aresstack.aitrader.analysis.drawing.advanced.AdvancedDrawingTools;
import com.aresstack.aitrader.analysis.drawing.advanced.FibonacciRetracementTool;
import com.aresstack.aitrader.analysis.drawing.advanced.RegressionChannelTool;
import com.aresstack.aitrader.analysis.drawing.advanced.TextTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Every advanced tool survives a restart through the desktop's JSON file. */
class AdvancedDrawingStoreTest {
    private static final DrawingScope SCOPE = new DrawingScope("DE0007164600", "ETR");
    private static final Instant START = Instant.parse("2026-03-02T08:00:00Z");

    @Test void desktopRegistryOffersTheAdvancedTools() {
        DrawingTools tools = ChartDrawingTools.create();
        for (DrawingTool tool : AdvancedDrawingTools.all()) {
            assertTrue(tools.find(tool.id()).isPresent(), tool.id());
        }
        assertTrue(tools.find("trend-channel").isPresent(), "basic tools stay");
    }

    @Test void everyAdvancedDrawingIsRestoredAfterARestart(@TempDir Path directory) {
        List<Drawing> drawings = new ArrayList<>();
        int n = 0;
        for (DrawingTool tool : AdvancedDrawingTools.all()) {
            int anchors = tool.anchorCount() == 0 ? 7 : tool.anchorCount();
            List<ChartPoint> points = new ArrayList<>();
            for (int i = 0; i < anchors; i++) points.add(new ChartPoint(START.plusSeconds(300L * (n + i)), 100.25 + i * 1.5));
            Drawing drawing = Drawing.create(tool.id(), points, new DrawingStyle("#d9822b", 2.5, LineDash.DOTTED));
            drawings.add(drawing);
            n++;
        }
        drawings.set(0, FibonacciRetracementTool.EXTENSIONS.apply(drawings.get(0), true).withAttribute("extend", "right"));
        drawings.set(5, RegressionChannelTool.TWO_SIGMA.apply(drawings.get(5), true));
        drawings.set(6, drawings.get(6).withAttribute(TextTool.TEXT, "Widerstand \"alt\" – Ölpreis"));

        Path file = directory.resolve("drawings.json");
        JsonDrawingStore store = new JsonDrawingStore(file);
        store.save(SCOPE, drawings);
        store.flush();
        List<Drawing> restored = new JsonDrawingStore(file).load(SCOPE);
        assertEquals(drawings, restored);

        List<Drawing> remaining = new ArrayList<>(restored);
        remaining.remove(2);
        JsonDrawingStore again = new JsonDrawingStore(file);
        again.save(SCOPE, remaining);
        again.flush();
        assertEquals(remaining, new JsonDrawingStore(file).load(SCOPE), "deleted drawing stays deleted");
    }
}
