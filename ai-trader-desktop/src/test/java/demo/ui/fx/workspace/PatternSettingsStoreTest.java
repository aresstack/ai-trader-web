package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PerspectiveSet;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The pattern selection of a chart survives saving and loading; a chart without a choice stays without one. */
class PatternSettingsStoreTest {
    @Test void theChosenPatternsAreStoredPerChart(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        PanelSettings.ChartSettings defaults = PanelSettings.ChartSettings.defaults();
        WorkspaceConfiguration workspace = new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(), List.of(
                new PanelConfiguration(PanelKind.CHART, "A", defaults.withPatterns(List.of("hammer", "double-top")), 0, 0),
                new PanelConfiguration(PanelKind.CHART, "B", defaults.withPatterns(List.of()).withPatternFilter("confirmed").withPatternLines(25), 1, 0),
                new PanelConfiguration(PanelKind.CHART, "C", defaults, 2, 0)), Map.of());
        store.save(new PerspectiveSet(List.of(workspace), "p1"));
        List<PanelConfiguration> panels = store.load().perspectives().get(0).panels();
        assertEquals(List.of("hammer", "double-top"), ((PanelSettings.ChartSettings) panels.get(0).settings()).patterns());
        assertEquals(List.of(), ((PanelSettings.ChartSettings) panels.get(1).settings()).patterns());
        assertNull(((PanelSettings.ChartSettings) panels.get(2).settings()).patterns());
        assertEquals("confirmed", ((PanelSettings.ChartSettings) panels.get(1).settings()).patternFilter());
        assertNull(((PanelSettings.ChartSettings) panels.get(2).settings()).patternFilter());
        assertEquals(25, ((PanelSettings.ChartSettings) panels.get(1).settings()).patternLines());
        assertEquals(0, ((PanelSettings.ChartSettings) panels.get(2).settings()).patternLines());
        assertEquals("open", defaults.withPatternFilter("open").withPatterns(List.of()).withAnalysis(true).patternFilter());
        // The other copies keep the selection.
        assertEquals(List.of("hammer"), defaults.withPatterns(List.of("hammer")).withAnalysis(true).withContributions(true).patterns());
        assertFalse(Files.readString(file).isEmpty());
    }
}
