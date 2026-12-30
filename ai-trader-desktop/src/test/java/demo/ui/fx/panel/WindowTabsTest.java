package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The tabs of "Optionsscheine" in the running program, with the real mouse: a chain before each name, which a click
 * crosses out, and the title of the window that goes along with the tab in front.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowTabsTest {
    private static final String BANK = "Demo Bank AG", INDUSTRY = "Demo Industrie AG", CHEMISTRY = "Demo Chemie AG";
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;
    private Robot robot;
    private String window;
    private WindowTabs tabs;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        desk = DemoDesk.open(home);
        pick(BANK);
        window = Stagehand.get().open(PanelKind.WARRANTS.id(), "");
        await("the window shows what the others show", () -> BANK.equals(onFx(() -> shown())));
        onFx(() -> {
            tabs = new WindowTabs(window, desk.workspace(), desk.context());
            VBox root = new VBox(tabs.row());
            root.getStyleClass().add("center-area");
            Scene scene = new Scene(root, 720, 60);
            ThemeManager.get().style(scene);
            stage = new Stage();
            stage.setScene(scene);
            stage.setX(100);
            stage.setY(300);
            stage.setAlwaysOnTop(true);
            stage.show();
            robot = new Robot();
            return null;
        });
    }

    @AfterEach void shut() throws Exception {
        onFx(() -> {
            tabs.close();
            stage.close();
            return null;
        });
        desk.close();
    }

    @Test void aClickOnTheChainKeepsATabAndThePlusOpensOneThatFollows() throws Exception {
        assertEquals("[~" + BANK + "]", row(), "the window opens with one tab, linked like the window");
        click("#tab-link-1");
        await("the chain is crossed out, in the title too", () -> ("[x" + BANK + "]").equals(row()) && titleChain().startsWith("Unverknüpft"));
        click("#tab-new");
        await("the next tab is linked and in front", () -> ("x" + BANK + " [~" + BANK + "]").equals(row()) && titleChain().startsWith("Verknüpft"));
        pick(INDUSTRY);
        await("it goes by the list, the other one stays", () -> ("x" + BANK + " [~" + INDUSTRY + "]").equals(row()));
        await("the title says the same", () -> code(INDUSTRY).equals(titleCode()));

        click("#tab-1");
        await("the first one is in front with its own", () -> ("[x" + BANK + "] ~" + INDUSTRY).equals(row()));
        await("and so in the title", () -> code(BANK).equals(titleCode()) && titleChain().startsWith("Unverknüpft"));
        click("#tab-link-1");
        await("a second click links it again", () -> ("[~" + BANK + "] ~" + INDUSTRY).equals(row()));
        pick(CHEMISTRY);
        await("what is chosen somewhere else reaches both", () -> ("[~" + CHEMISTRY + "] ~" + CHEMISTRY).equals(row()));
        await("and the title", () -> code(CHEMISTRY).equals(titleCode()));

        // Closed by mistake: the program puts it back where it was, to the front if it was there.
        String second = onFx(() -> desk.workspace().state().panel(window).orElseThrow().tabs().get(1).id());
        click("#tab-" + second);
        click("#tab-close-" + second);
        await("one is left", () -> ("[~" + CHEMISTRY + "]").equals(row()));
        desk.run(new WorkspaceCommand.Undo());
        await("and back it is", () -> ("~" + CHEMISTRY + " [~" + CHEMISTRY + "]").equals(row()));
    }

    @Test void theColoursAreInTheMenuOfTheTab() throws Exception {
        click("#tab-new");
        await("two tabs", () -> ("~" + BANK + " [~" + BANK + "]").equals(row()));
        click("#tab-link-1", MouseButton.SECONDARY);
        List<String> ways = onFx(() -> menu().getItems().stream().map(MenuItem::getText).filter(text -> text != null && !text.isEmpty()).toList());
        assertEquals("Verknüpft mit dem aktiven Fenster", ways.getFirst());
        assertEquals("Gruppe Gelb", ways.get(1));
        assertEquals(List.of("Unverknüpft – " + BANK, "Reiter schließen", "Andere schließen"), ways.subList(ColourGroup.values().length + 1, ways.size()));
        click(onFx(() -> menu().getItems().stream().filter(item -> "Gruppe Gelb".equals(item.getText())).findFirst().orElseThrow().getStyleableNode()), MouseButton.PRIMARY);
        await("the tab behind is yellow and still behind", () -> ("Gelb " + BANK + " [~" + BANK + "]").equals(row()));
        // A yellow chart leads the yellow tab, wherever that stands.
        String chart = Stagehand.get().open("chart", INDUSTRY);
        desk.run(new WorkspaceCommand.LinkPanel(chart, ColourGroup.YELLOW.id()));
        await("the chart joins what the tab shows", () -> BANK.equals(onFx(() -> shown(chart))));
        desk.run(WorkspaceCommand.AssignInstrument.of(chart, instrument(CHEMISTRY), null));
        await("and brings the tab along", () -> row().startsWith("Gelb " + CHEMISTRY));
        for (Theme theme : List.of(Theme.METAL, Theme.DARK)) onFx(() -> {
            ThemeManager.get().preview(theme);
            ThemeManager.get().style(stage.getScene());
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            UiPreview.write(stage.getScene().getRoot(), "window-tabs-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
            return null;
        });
    }

    /** The list in the window holds other warrants on the same share, so the tab is called like the share. */
    @Test void aTabAboutAWarrantIsCalledLikeItsShare() throws Exception {
        Instrument warrant = desk.instrument("DEMO-DC1");
        desk.run(WorkspaceCommand.AssignInstrument.of(window, warrant, null));
        await("the share behind it", () -> ("[x" + INDUSTRY + "]").equals(row()));
        assertEquals(warrant.id(), onFx(() -> desk.workspace().instrumentOf(window, "1").orElseThrow().id()));
        assertTrue(onFx(() -> desk.workspace().state().panel(window).orElseThrow().tabs().equals(List.of(new PanelTab("1", null)))));
    }

    // ── What is on screen ──────────────────────────────────────

    /** The tabs from left to right, the one in front in brackets, before each name the chain: "~" plain, "x" crossed out. */
    private String row() throws Exception {
        return onFx(() -> tabs.row().tabs().stream().map(tab -> {
            Chain chain = (Chain) tab.lead();
            String look = chain.colour().map(colour -> colour.label() + " ").orElse(chain.linked() ? "~" : "x");
            return tab.id().equals(tabs.row().front()) ? "[" + look + tab.name() + "]" : look + tab.name();
        }).collect(Collectors.joining(" ")));
    }

    private String shown() {
        return shown(window);
    }

    private String shown(String panelId) {
        return desk.workspace().state().selectionOf(panelId).map(selection -> selection.instrument().name()).orElse("");
    }

    private String titleChain() throws Exception {
        return onFx(() -> title("#window-link-" + window).getAccessibleHelp());
    }

    private String titleCode() throws Exception {
        return onFx(() -> ((Labeled) title("#instrument-code-" + window)).getText());
    }

    private Node title(String selector) {
        return desk.stage().getScene().getRoot().lookup(selector);
    }

    private String code(String name) {
        return com.aresstack.aitrader.domain.InstrumentCode.of(desk.context().overview().asKnown(instrument(name)));
    }

    private Instrument instrument(String name) {
        return desk.context().overview().findInstruments(name).instruments().getFirst();
    }

    private void pick(String name) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument(name)));
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(each -> each instanceof ContextMenu && each.isShowing()).map(ContextMenu.class::cast).findFirst().orElseThrow();
    }

    private void click(String selector) throws Exception {
        click(selector, MouseButton.PRIMARY);
    }

    private void click(String selector, MouseButton button) throws Exception {
        click(onFx(() -> tabs.row().lookup(selector)), button);
    }

    private void click(Node node, MouseButton button) throws Exception {
        assertNotNull(node);
        onFx(() -> {
            Bounds bounds = node.localToScreen(node.getBoundsInLocal());
            robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            robot.mousePress(button);
            robot.mouseRelease(button);
            return null;
        });
        Thread.sleep(300);
    }
}
