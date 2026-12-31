package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.shell.UndoHint;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.event.Event;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Closing a window, taking it back, putting windows in order and opening new ones, in the assembled application. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowMenuTest {
    @TempDir Path home;
    private DemoDesk desk;
    private FxPerspectives perspectives;

    @BeforeEach void start() throws Exception {
        desk = DemoDesk.open(home);
        perspectives = desk.application().workspaces();
        run(new WorkspaceCommand.ActivatePerspective("trading"));
        await("the trading perspective is on screen", () -> onFx(() -> widgets().size() == 3));
    }

    @AfterEach void stop() throws Exception {
        desk.close();
    }

    @Test void whatWasClosedComesBackWithTheKeyOrAClick() throws Exception {
        Map<String, Object> before = places();
        close(PanelKind.DEPTH);
        await("the bar says what was closed", () -> onFx(() -> hint().isVisible()
                && ((javafx.scene.control.Label) hint().lookup(".label")).getText().startsWith("Markttiefe „")));
        assertTrue(places().size() == 2);
        key(desk.stage().getScene().getRoot(), KeyCode.Z);
        await("Ctrl+Z brings the window back to its place", () -> places().equals(before));
        await("and the bar leaves", () -> onFx(() -> !hint().isVisible()));

        close(PanelKind.DEPTH);
        await("the bar is there again", () -> onFx(() -> hint().isVisible()));
        onFx(() -> {
            hint().getChildren().stream().filter(node -> node instanceof Button button && button.getText().equals("Rückgängig"))
                    .map(Button.class::cast).findFirst().orElseThrow().fire();
            return null;
        });
        await("a click does the same", () -> places().equals(before));
    }

    @Test void aFieldTakesTheKeyForItsOwnTextOnlyWhenThereIsSome() throws Exception {
        TextField search = onFx(() -> desk.stage().getScene().getRoot().lookupAll(".text-field").stream()
                .filter(node -> node instanceof TextField field && field.isEditable() && !field.isDisabled() && shown(field))
                .map(TextField.class::cast).findFirst().orElseThrow());
        close(PanelKind.DEPTH);
        await("the bar is there", () -> onFx(() -> hint().isVisible()));
        onFx(() -> {
            search.requestFocus();
            search.appendText("Bank");
            return null;
        });
        key(search, KeyCode.Z);
        await("the field took its text back", () -> onFx(() -> search.getText().isEmpty()));
        assertEquals(2, places().size(), "the window stays closed as long as there is something to take back in the field");
        key(search, KeyCode.Z);
        await("now the closing is meant", () -> places().size() == 3);
    }

    @Test void theKeysPutTheWindowsInOrderAndCanBeTakenBack() throws Exception {
        Map<String, Object> before = places();
        key(desk.stage().getScene().getRoot(), KeyCode.DIGIT2, true);
        await("the chart stands beside the others", () -> !places().equals(before));
        await("over the whole height", () -> onFx(() -> widgets().stream().anyMatch(widget -> widget.getLayoutY() < 1
                && Math.abs(widget.getHeight() - area().getHeight()) < 2 && widget.getWidth() < area().getWidth() - 100)));
        key(desk.stage().getScene().getRoot(), KeyCode.Z);
        await("as before", () -> places().equals(before));
    }

    @Test void aRightClickOnTheFreeAreaOffersTheWindowsOfTheMainMenu() throws Exception {
        assertEquals(List.of(), onFx(() -> rightClick(widgets().getFirst())), "a window has its own menu, or none");
        for (PanelKind kind : List.of(PanelKind.DEPTH, PanelKind.EXCHANGES, PanelKind.CHART)) close(kind);
        await("the desk is empty", () -> places().isEmpty());
        List<MenuItem> entries = onFx(() -> rightClick(area()));
        List<String> groups = entries.stream().map(MenuItem::getText).filter(text -> text != null).toList();
        assertEquals(Arrays.stream(PanelGroup.values()).map(PanelGroup::label).toList(), groups.subList(0, PanelGroup.values().length));

        Menu main = onFx(() -> {
            ((Button) desk.stage().getScene().getRoot().lookupAll(".button").stream()
                    .filter(node -> node instanceof Button button && button.getTooltip() != null && "Menü".equals(button.getTooltip().getText()))
                    .findFirst().orElseThrow()).fire();
            return (Menu) menus().getLast().getItems().stream().filter(item -> "Fenster öffnen".equals(item.getText())).findFirst().orElseThrow();
        });
        assertEquals(texts(main.getItems()), texts(entries.subList(0, PanelGroup.values().length)), "one list, two ways to it");

        Menu arrange = (Menu) entries.stream().filter(item -> "Fenster anordnen".equals(item.getText())).findFirst().orElseThrow();
        assertTrue(arrange.getItems().getFirst().isDisable());
        assertEquals("In der Mitte steht gerade kein Fenster.", MenuTips.of(arrange.getItems().getFirst()));

        MenuItem chart = ((Menu) entries.getFirst()).getItems().getFirst();
        assertEquals("Chart", chart.getText());
        assertFalse(MenuTips.of(chart).isBlank());
        onFx(() -> {
            chart.fire();
            return null;
        });
        await("the chart fills the whole area", () -> onFx(() -> widgets().size() == 1
                && Math.abs(widgets().getFirst().getWidth() - area().getWidth()) < 3));
    }

    @Test void theMenuBringsTheOpenWindowForwardAndOffersAnother() throws Exception {
        for (PanelKind kind : List.of(PanelKind.DEPTH, PanelKind.EXCHANGES, PanelKind.CHART)) close(kind);
        await("the desk is empty", () -> places().isEmpty());
        fire("Markttiefe");
        await("it opens", () -> places().size() == 1);
        fire("Markttiefe");
        fire("Markttiefe, weiteres Fenster");
        await("only the second entry opens another one", () -> places().size() == 2);
        assertEquals(2, onFx(() -> perspectives.active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.DEPTH).count()).intValue());
    }

    private void fire(String window) throws Exception {
        MenuItem entry = onFx(() -> rightClick(area()).stream().filter(Menu.class::isInstance).flatMap(group -> ((Menu) group).getItems().stream())
                .filter(item -> window.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError("no entry " + window)));
        onFx(() -> {
            entry.fire();
            return null;
        });
    }

    /** Every window has a sentence, and none of them is a mere repetition of its name. */
    @Test void everyWindowSaysWhatItIsFor() throws Exception {
        for (MenuItem group : onFx(() -> new demo.ui.fx.menu.WindowMenu(perspectives, new demo.ui.fx.shortcut.FxShortcuts(
                demo.ui.fx.shortcut.FxShortcuts.transientDefaults()), kind -> true).windows())) {
            for (MenuItem window : ((Menu) group).getItems()) {
                String sentence = MenuTips.of(window);
                assertTrue(sentence != null && sentence.endsWith(".") && sentence.length() > 25 && sentence.length() < 140, window.getText() + ": " + sentence);
            }
        }
    }

    private void run(WorkspaceCommand command) throws Exception {
        assertTrue(perspectives.execute(command).get(60, TimeUnit.SECONDS).ok());
    }

    private void close(PanelKind kind) throws Exception {
        PanelState panel = onFx(() -> perspectives.active().state().panelOfKind(kind).orElseThrow());
        run(new WorkspaceCommand.ClosePanel(panel.panelId()));
    }

    private Map<String, Object> places() throws Exception {
        return onFx(() -> perspectives.active().state().panels().stream()
                .filter(panel -> perspectives.active().state().inCenter(panel.panelId()))
                .collect(Collectors.toMap(PanelState::panelId, panel -> (Object) panel.bounds())));
    }

    private PanelHost area() {
        return areas().findFirst().orElseThrow();
    }

    private Stream<PanelHost> areas() {
        return desk.stage().getScene().getRoot().lookupAll(".workspace-area").stream()
                .filter(node -> node instanceof PanelHost && shown(node)).map(PanelHost.class::cast);
    }

    private List<DockWidget> widgets() {
        return areas().flatMap(area -> area.getChildrenUnmodifiable().stream()).filter(DockWidget.class::isInstance).map(DockWidget.class::cast)
                .filter(Node::isVisible).toList();
    }

    private UndoHint hint() {
        return (UndoHint) desk.stage().getScene().getRoot().lookup("#undo-hint");
    }

    private static boolean shown(Node node) {
        for (Node step = node; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return true;
    }

    private void key(Node owner, KeyCode code) throws Exception {
        key(owner, code, false);
    }

    private void key(Node owner, KeyCode code, boolean shift) throws Exception {
        onFx(() -> {
            Event.fireEvent(owner, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, true, false, false));
            return null;
        });
    }

    /** What a right click in the middle of a node opens; empty when nothing answers. */
    private static List<MenuItem> rightClick(Node target) {
        menus().forEach(ContextMenu::hide);
        double x = target.getLayoutBounds().getCenterX(), y = 8;
        Point2D screen = target.localToScreen(x, y);
        Event.fireEvent(target, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, x, y, screen.getX(), screen.getY(), false, null));
        return menus().stream().findFirst().map(menu -> List.copyOf(menu.getItems())).orElse(List.of());
    }

    private static List<ContextMenu> menus() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast).toList();
    }

    private static List<String> texts(List<MenuItem> items) {
        return items.stream().filter(item -> !(item instanceof SeparatorMenuItem)).flatMap(item -> item instanceof Menu menu
                ? Stream.concat(Stream.of(menu.getText()), texts(menu.getItems()).stream())
                : Stream.of(item.getText())).toList();
    }
}
