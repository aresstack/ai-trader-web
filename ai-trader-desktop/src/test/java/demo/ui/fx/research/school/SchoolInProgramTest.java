package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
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

    @Test void theGlossarySaysHowOftenAPatternWasRight() throws Exception {
        onFx(() -> {
            school().showTerm("Doppelboden");
            return null;
        });
        await("the demo's shares are measured", () -> figures().size() == 3 && figures().stream().allMatch(line -> line.getText().startsWith("Nach")
                || line.getText().startsWith("Erst")));
        desk.shot("school-program-measured.png");
        onFx(() -> {
            figures().get(1).fire();
            return null;
        });
        await("the card with all figures", () -> Window.getWindows().stream().anyMatch(window -> window.getScene().getRoot().lookup("#evidence-title") instanceof Labeled title
                && title.getText().equals("Doppelboden bestätigt")));
        onFx(() -> {
            Window.getWindows().stream().filter(window -> window.getScene().getRoot().lookup("#evidence-title") != null).toList().forEach(Window::hide);
            return null;
        });
    }

    /** What the page of the term says below "Gemessen", line by line. */
    private static java.util.List<Hyperlink> figures() {
        return desk.stage().getScene().getRoot().lookupAll(".measured .hyperlink").stream().map(Hyperlink.class::cast).toList();
    }

    @Test void everyWindowHasHelpInItsMenu() throws Exception {
        Stagehand.get().open("warrants", null);
        help("Optionsscheine");
        assertEquals("fenster:warrants", onFx(() -> school().entry().get()));
        // A window in the side column as well.
        help("Watchlist");
        assertEquals("fenster:watchlist", onFx(() -> school().entry().get()));
    }

    /** Opens the menu in this window's title bar and chooses the help. */
    private static void help(String title) throws Exception {
        onFx(() -> {
            Node header = desk.stage().getScene().getRoot().lookupAll(".panel-header").stream().filter(node -> node.lookupAll(".title").stream()
                    .anyMatch(label -> ((Labeled) label).getText().startsWith(title))).findFirst().orElseThrow();
            ButtonBase options = header.lookupAll(".button").stream().map(ButtonBase.class::cast)
                    .filter(button -> button.getTooltip() != null && "Optionen".equals(button.getTooltip().getText())).findFirst().orElseThrow();
            options.fire();
            ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
            menu.getItems().stream().filter(item -> "Hilfe".equals(item.getText())).findFirst().orElseThrow().fire();
            menu.hide();
            return null;
        });
        onFx(() -> null);
    }
}
