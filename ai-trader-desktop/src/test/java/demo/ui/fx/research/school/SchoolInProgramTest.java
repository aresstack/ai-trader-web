package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The school in the whole program in demo mode: help from every window, terms explained where they stand. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SchoolInProgramTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static School school() {
        return (School) SchoolHelp.desk().orElseThrow();
    }

    @Test void f1ExplainsTheWindowOneWorksIn() throws Exception {
        String chart = Stagehand.get().open("chart", null);
        onFx(() -> {
            demo.ui.fx.assistant.AdvisorComposer.get().worksIn(chart, PanelKind.CHART);
            Node root = desk.stage().getScene().getRoot();
            root.requestFocus();
            desk.stage().getScene().getAccelerators().entrySet().stream().filter(entry -> entry.getKey().match(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F1, false, false, false, false))).findFirst().orElseThrow().getValue().run();
            return null;
        });
        await("the school opens", () -> Stagehand.get().window("school").isPresent());
        assertEquals("fenster:chart", onFx(() -> school().entry().get()));
        assertEquals(School.Area.LOOK_UP, onFx(() -> school().area().get()));
        desk.shot("school-program-help.png");
    }

    @Test void everyWindowHasHelpInItsMenu() throws Exception {
        String warrants = Stagehand.get().open("warrants", null);
        assertTrue(Stagehand.get().read(warrants, 1, 1, "").contains("Hilfe"));
    }
}
