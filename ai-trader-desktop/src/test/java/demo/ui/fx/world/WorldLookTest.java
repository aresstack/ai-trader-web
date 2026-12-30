package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.TabPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** Scratch: pictures of the window. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WorldLookTest {
    static {
        if (!"flat".equals(System.getenv("WORLD_LOOK"))) {
            System.setProperty("prism.order", "es2,sw");
            System.setProperty("prism.forceGPU", "true");
        }
    }

    @TempDir Path home;

    private interface Act {
        void run() throws Exception;
    }

    private static void size(DemoDesk desk, double width, double height) throws Exception {
        fx(() -> {
            desk.stage().setWidth(width);
            desk.stage().setHeight(height);
        });
        Thread.sleep(900);
    }

    private static void fx(Act act) throws Exception {
        onFx(() -> {
            act.run();
            return null;
        });
    }

    private static WorldPanel panel(DemoDesk desk) throws Exception {
        return onFx(() -> (WorldPanel) desk.stage().getScene().lookup(".world-panel").getUserData());
    }

    @Test void look() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            size(desk, 1920, 1080);
            desk.run(new WorkspaceCommand.ActivatePerspective("world"));
            await("window", () -> onFx(() -> desk.stage().getScene().lookup(".world-panel") != null));
            WorldPanel panel = panel(desk);
            await("events", () -> onFx(() -> panel.view().entries().size() > 3));
            await("prices", () -> onFx(() -> panel.caseView().state() != null && !panel.caseView().state().loading()));
            Thread.sleep(1500);
            desk.shot("world-1920.png");
            size(desk, 1366, 768);
            desk.shot("world-1366.png");
            size(desk, 1920, 1080);

            fx(() -> ((TabPane) desk.stage().getScene().lookup("#world-tabs")).getSelectionModel().select(1));
            Thread.sleep(400);
            desk.shot("world-reports.png");
            fx(() -> ((TabPane) desk.stage().getScene().lookup("#world-tabs")).getSelectionModel().select(0));

            fx(() -> panel.globe().time().showDay(-5));
            Thread.sleep(2500);
            desk.shot("world-past.png");
            fx(() -> panel.globe().time().showDay(0));

            WorldDesk world = desk.services().find(WorldDesk.class).orElseThrow();
            Company share = world.impact().company("Apple").orElseGet(() -> world.impact().companies().all().iterator().next());
            fx(() -> world.ask(share));
            Thread.sleep(2500);
            desk.shot("world-share.png");
            fx(() -> ThemeManager.get().preview(Theme.DARK));
            Thread.sleep(600);
            desk.shot("world-share-dark.png");
            fx(() -> {
                panel.filters().reset();
                panel.filters().place("CN");
                panel.filters().search().setText("");
            });
            fx(() -> panel.list().select("other"));
            Thread.sleep(600);
            fx(() -> ThemeManager.get().preview(Theme.METAL));
        }
    }
}
