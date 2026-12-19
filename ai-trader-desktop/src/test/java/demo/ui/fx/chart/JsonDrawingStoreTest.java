package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.aresstack.aitrader.analysis.drawing.TrendChannelTool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JsonDrawingStoreTest {
    private static final DrawingScope XETRA = new DrawingScope("DE0007164600", "ETR");
    private static final DrawingScope TRADEGATE = new DrawingScope("DE0007164600", "TGT");

    private static Drawing channel() {
        return Drawing.create(TrendChannelTool.ID, List.of(
                        new ChartPoint(Instant.parse("2026-03-02T08:15:00Z"), 101.25),
                        new ChartPoint(Instant.parse("2026-03-03T08:30:00Z"), 109.5),
                        new ChartPoint(Instant.parse("2026-03-02T20:00:00Z"), 112)),
                new DrawingStyle("#8e5bd6", 2, LineDash.DASHED)).withAttribute("extend", "right");
    }

    @Test void restoresDrawingsAfterARestart(@TempDir Path directory) {
        Path file = directory.resolve("drawings.json");
        Drawing channel = channel();
        JsonDrawingStore store = new JsonDrawingStore(file);
        store.save(XETRA, List.of(channel));
        assertEquals(List.of(channel), store.load(XETRA), "visible before the file is written");
        store.flush();
        JsonDrawingStore restarted = new JsonDrawingStore(file);
        assertEquals(List.of(channel), restarted.load(XETRA));
        assertTrue(restarted.load(TRADEGATE).isEmpty(), "drawings belong to one venue");
    }

    @Test void keepsOtherChartsWhenOneChanges(@TempDir Path directory) {
        Path file = directory.resolve("drawings.json");
        JsonDrawingStore store = new JsonDrawingStore(file);
        Drawing channel = channel();
        store.save(XETRA, List.of(channel));
        store.save(TRADEGATE, List.of(channel.withAttribute("extend", "")));
        store.save(TRADEGATE, List.of());
        store.flush();
        JsonDrawingStore restarted = new JsonDrawingStore(file);
        assertEquals(List.of(channel), restarted.load(XETRA));
        assertTrue(restarted.load(TRADEGATE).isEmpty());
    }

    @Test void skipsBrokenOrIncompleteDrawingsAndKeepsUnknownTools(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("drawings.json");
        Files.writeString(file, """
                {"schemaVersion":1,"charts":{"X@Y":[
                  {"id":"a","tool":"fibonacci-retracement","anchors":[{"time":"2026-03-02T08:00:00Z","price":1.5}],
                   "style":{"colour":"","width":1.5,"dash":"SOLID"}},
                  {"id":"b","tool":"trend-line","anchors":[{"time":"kaputt","price":1}],"style":{}},
                  {"id":"c","tool":"rectangle","anchors":[{"time":"2026-03-02T08:00:00Z","price":1.5}],"style":{}}
                ]}}
                """);
        List<Drawing> loaded = new JsonDrawingStore(file).load(new DrawingScope("X", "Y"));
        assertEquals(1, loaded.size());
        assertEquals("fibonacci-retracement", loaded.get(0).tool());
    }
}
