package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PerspectiveSet;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonWorkspaceStoreTest {
    @Test void roundTripsWindowGeometryPerPerspective(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        PanelConfiguration placed = new PanelConfiguration(PanelKind.CHART, "A",
                new PanelSettings.ChartSettings(ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, ChartStyle.LINE, false,
                        List.of(), List.of()), 0, 0, new PanelBounds(12.5, 20, 640, 400), true);
        PanelConfiguration cascaded = new PanelConfiguration(PanelKind.NEWS, null, null, 1, 0);
        WorkspaceConfiguration market = new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(placed, cascaded), Map.of());
        WorkspaceConfiguration trading = new WorkspaceConfiguration("p2", "Trading", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.CHART, "A", null, 0, 0, new PanelBounds(0, 0, 300, 200), false)),
                Map.of());
        store.save(new PerspectiveSet(List.of(market, trading), "p2"));
        assertTrue(Files.readString(file).contains("\"bounds\""));

        PerspectiveSet loaded = store.load();
        assertEquals("p2", loaded.activeId());
        assertEquals(2, loaded.perspectives().size());
        PanelConfiguration chart = loaded.perspectives().get(0).panels().get(0);
        assertEquals(new PanelBounds(12.5, 20, 640, 400), chart.bounds());
        assertTrue(chart.maximized());
        assertEquals(ChartStyle.LINE, ((PanelSettings.ChartSettings) chart.settings()).style());
        PanelConfiguration news = loaded.perspectives().get(0).panels().get(1);
        assertNull(news.bounds(), "unplaced panels keep cascading");
        assertFalse(news.maximized());
        assertEquals(new PanelBounds(0, 0, 300, 200), loaded.perspectives().get(1).panels().get(0).bounds());
    }
}
