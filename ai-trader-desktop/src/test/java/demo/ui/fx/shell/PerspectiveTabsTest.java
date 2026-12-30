package demo.ui.fx.shell;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tabs of the perspectives where there is room for all of them, and where there is not. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PerspectiveTabsTest {
    @TempDir Path home;

    @Test void whereNamesDoNotFitOnlyTheChosenTabKeepsItsClosingGlyph() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        ExecutorService worker = Executors.newSingleThreadExecutor();
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        try (Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")))) {
            perspectives.load();
            WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), null, null, worker);
            onFx(() -> {
                PerspectiveTabs tabs = new PerspectiveTabs(new FxPerspectives(perspectives, bus));
                HBox bar = new HBox(tabs);
                Stage stage = new Stage();
                stage.setScene(new Scene(bar, 1900, 60));
                demo.ui.fx.theme.ThemeManager.get().style(stage.getScene());
                stage.show();
                lay(tabs, 1600);
                List<Node> all = List.copyOf(tabs.lookupAll(".perspective-tab"));
                assertEquals(PerspectiveTemplates.all().size(), all.size());
                assertTrue(all.stream().allMatch(tab -> tab.lookup(".tab-close").isVisible()), "with room every tab can be closed");
                lay(tabs, Region.USE_COMPUTED_SIZE);
                double full = tabs.prefWidth(-1);

                // So narrow that not every tab keeps its name and its glyph, but the names alone still fit.
                lay(tabs, full - 60);
                for (Node tab : all) {
                    Label name = (Label) tab.lookup(".label");
                    assertTrue(name.getWidth() >= Math.floor(name.prefWidth(-1)), name.getText() + " is cut");
                }
                assertTrue(all.stream().anyMatch(tab -> !tab.lookup(".tab-close").isVisible()), "the glyphs make room for the names");

                lay(tabs, tabs.leastWidth());
                Node chosen = tabs.lookup(".perspective-tab.active");
                Label name = (Label) chosen.lookup(".label");
                assertEquals("Heute", name.getText());
                assertTrue(name.getWidth() >= Math.floor(name.prefWidth(-1)), "the chosen one is never cut");
                assertTrue(chosen.lookup(".tab-close").isVisible());
                assertFalse(all.stream().filter(tab -> tab != chosen).anyMatch(tab -> tab.lookup(".tab-close").isVisible()));
                stage.close();
                return null;
            });
        } finally {
            worker.shutdownNow();
        }
    }

    private static void lay(Region tabs, double width) {
        tabs.setMinWidth(width);
        tabs.setPrefWidth(width);
        tabs.setMaxWidth(width);
        tabs.getScene().getRoot().applyCss();
        tabs.getScene().getRoot().layout();
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
