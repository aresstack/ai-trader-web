package demo.ui.fx.world;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.ListView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** Scratch: pictures of the window. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldLookTest {
    @TempDir Path home;

    private static void size(DemoDesk desk, double width, double height) throws Exception {
        onFx(() -> {
            desk.stage().setWidth(width);
            desk.stage().setHeight(height);
            return null;
        });
        Thread.sleep(1200);
    }

    @Test void look() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            size(desk, 1920, 1080);
            desk.run(new WorkspaceCommand.ActivatePerspective("world"));
            await("events", () -> onFx(() -> desk.stage().getScene().lookup("#world-cases") instanceof ListView<?> list && list.getItems().size() > 3));
            Thread.sleep(3500);
            desk.shot("world-1920.png");
            size(desk, 1366, 768);
            Thread.sleep(800);
            desk.shot("world-1366.png");
            onFx(() -> {
                ThemeManager.get().preview(Theme.DARK);
                return null;
            });
            size(desk, 1920, 1080);
            desk.shot("world-1920-dark.png");
            onFx(() -> {
                ThemeManager.get().preview(Theme.METAL);
                return null;
            });
        }
    }
}
