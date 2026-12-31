package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PanelTab;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.window.DockWidget;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.shell.Hand.middle;
import static demo.ui.fx.shell.Hand.point;
import static org.junit.jupiter.api.Assertions.*;

/** Tabs taken by the hand in the running program, with the real mouse: along their row, out of their window and back into it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TabDragTest {
    @TempDir Path home;
    private DemoDesk desk;
    private Hand hand;

    @BeforeEach void open() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        hand = new Hand(desk);
    }

    @AfterEach void shut() throws Exception {
        if (hand != null) hand.rest();
        desk.close();
    }

    // ── What is on screen ───────────────────────────────────────

    /** What hangs at the pointer; empty while nothing does. */
    private static String inHand() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing())
                .flatMap(window -> window.getScene().getRoot().lookupAll(".tab-in-hand").stream()).map(node -> ((Labeled) node).getText()).findFirst().orElse(""));
    }

    private Bounds preview() throws Exception {
        return onFx(() -> {
            Node place = desk.stage().getScene().getRoot().lookup(".drop-place");
            return place.isVisible() ? place.getBoundsInParent() : null;
        });
    }

    // ── "Unternehmen" ───────────────────────────────────────────

    @Test void aTabIsPulledOutToWhereItsPlaceIsShownAndLaidBackIntoTheRow() throws Exception {
        String company = hand.company("DEMO-ARVX"), chart = hand.state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).findFirst().orElseThrow().panelId();
        Node tab = hand.in(company, "#tab-analysts");
        hand.press(middle(tab));
        assertEquals("", inHand(), "a press is no pull");
        hand.move(point(onFx(() -> desk.frame(chart)), 0.5, 0.9));
        assertEquals("Analysten", inHand());
        assertTrue(onFx(() -> tab.getOpacity() < 0.5), "its place in the row waits for it");
        Bounds place = preview();
        assertNotNull(place, "where the window will stand");
        desk.shot("tab-in-hand.png");
        hand.release();
        assertEquals("", inHand());
        assertNull(preview());
        String analysts = hand.newest();
        assertEquals("[ANALYSTS]", hand.tabs(analysts));
        assertEquals("[PROFILE] BALANCE FORECAST DIVIDENDS FIGURES", hand.tabs(company), "the tab was moved, not clicked");
        await("the window stands where it was shown", () -> onFx(() -> desk.frame(analysts) != null && near(place, desk.frame(analysts))));

        // Back by its title bar: a window with a single view has no row.
        hand.press(hand.bar(analysts));
        hand.move(point(hand.in(company, "#tab-balance"), 0.1, 0.5));
        assertTrue(onFx(() -> desk.frame(company).bar().getStyleClass().contains("drop-target")));
        assertTrue(onFx(() -> desk.frame(company).lookup(".tab-row .drop-marker") != null));
        assertTrue(onFx(() -> desk.frame(analysts).getOpacity() < 1));
        desk.shot("tab-back.png");
        hand.release();
        await("it is a tab again", () -> "PROFILE [ANALYSTS] BALANCE FORECAST DIVIDENDS FIGURES".equals(hand.tabs(company)));
        assertEquals("zu", hand.tabs(analysts));
        assertFalse(onFx(() -> desk.frame(company).bar().getStyleClass().stream().anyMatch(List.of("drop-target", "takes-tab")::contains)));
        assertNull(onFx(() -> desk.frame(company).lookup(".tab-row .drop-marker")));
    }

    @Test void aTabChangesItsPlaceInTheRowAndEscapeLeavesEverythingAsItWas() throws Exception {
        String company = hand.company("DEMO-ARVX");
        Point2D dividends = middle(hand.in(company, "#tab-dividends"));
        hand.press(dividends);
        hand.move(point(hand.in(company, "#tab-balance"), 0.2, 0.9));
        assertEquals("Dividende", inHand());
        assertTrue(onFx(() -> desk.frame(company).lookup(".tab-row").getStyleClass().contains("drop-target")));
        assertNull(preview());
        hand.release();
        await("it stands where the line was", () -> "[PROFILE] DIVIDENDS BALANCE FORECAST ANALYSTS FIGURES".equals(hand.tabs(company)));

        // Put down where it was: nothing has happened.
        hand.press(middle(hand.in(company, "#tab-balance")));
        hand.move(point(hand.in(company, "#tab-dividends"), 0.7, 0.5));
        hand.move(point(hand.in(company, "#tab-forecast"), 0.2, 0.5));
        hand.release();
        assertEquals("[PROFILE] DIVIDENDS BALANCE FORECAST ANALYSTS FIGURES", hand.tabs(company));

        int windows = hand.state().panels().size();
        hand.press(middle(hand.in(company, "#tab-figures")));
        hand.move(point(onFx(() -> desk.frame(company)), 0.95, 0.6));
        assertNotNull(preview());
        hand.keys(desk.stage(), KeyCode.ESCAPE);
        await("the tab is not in the hand any more", () -> inHand().isEmpty());
        assertNull(preview());
        hand.move(point(onFx(() -> desk.frame(company)), 0.5, 0.6));
        assertEquals("", inHand(), "not before the button is pressed again");
        hand.move(middle(hand.in(company, "#tab-figures")));
        hand.release();
        assertEquals(windows, hand.state().panels().size());
        assertEquals("[PROFILE] DIVIDENDS BALANCE FORECAST ANALYSTS FIGURES", hand.tabs(company), "that was no click either");
        hand.click(middle(hand.in(company, "#tab-figures")));
        await("a click is a click again", () -> "PROFILE DIVIDENDS BALANCE FORECAST ANALYSTS [FIGURES]".equals(hand.tabs(company)));
    }

    @Test void aTabGoesToTheSideAndBesideTheProgram() throws Exception {
        String company = hand.company("DEMO-ARVX");
        hand.press(middle(hand.in(company, "#tab-forecast")));
        Node rail = onFx(() -> desk.stage().getScene().getRoot().lookup(".tool-rail.right .rail-section"));
        hand.move(middle(rail));
        assertTrue(onFx(() -> rail.getStyleClass().contains("drop-target")));
        hand.release();
        String forecast = hand.newest();
        await("it stands at the side", () -> hand.state().tools().isOpen(forecast) && "[FORECAST]".equals(hand.tabs(forecast)));
        assertEquals("RIGHT_TOP", hand.state().placement(forecast));

        // Beside the program: a window of the system, with its title bar under the pointer.
        hand.press(middle(hand.in(company, "#tab-analysts")));
        hand.move(new Point2D(1480, 300));
        assertEquals("Analysten", inHand());
        hand.release();
        String analysts = hand.newest();
        await("it has a window of its own", () -> !hand.outside().isEmpty());
        Stage outside = hand.outside().getFirst();
        assertTrue(hand.state().panel(analysts).orElseThrow().undocked());
        assertTrue(onFx(() -> outside.getX() < 1480 && outside.getX() + outside.getWidth() > 1480 && outside.getY() < 300 && outside.getY() + 40 > 300));

        // And by its title bar back into the window it came from.
        Thread.sleep(500);
        hand.turnTo(outside);
        hand.press(hand.bar(analysts));
        hand.move(hand.bar(company));
        assertTrue(onFx(() -> desk.frame(company).bar().getStyleClass().contains("drop-target")));
        assertTrue(onFx(() -> outside.getOpacity() < 1));
        hand.release();
        await("the window beside the program is gone", () -> hand.outside().isEmpty());
        assertEquals("PROFILE BALANCE DIVIDENDS [ANALYSTS] FIGURES", hand.tabs(company), "in its usual place");
    }

    @Test void aTabOfTheSideIsPulledDownAndStandsInTheMiddle() throws Exception {
        String company = hand.company("DEMO-ARVX");
        desk.run(new WorkspaceCommand.MoveTool(company, "RIGHT_TOP", 0));
        desk.run(new WorkspaceCommand.ResizeTools("RIGHT", 460.0, null));
        await("its tabs stand beside each other at the side", () -> onFx(() -> desk.frame(company)) == null && hand.in(company, "#tab-balance") != null
                && onFx(() -> desk.stage().getScene().getRoot().lookup("#company-" + company).getLayoutBounds().getWidth()) > 440);
        Thread.sleep(500);
        Node content = onFx(() -> desk.stage().getScene().getRoot().lookup("#company-" + company));
        hand.press(middle(hand.in(company, "#tab-balance")));
        hand.move(point(content, 0.5, 0.4));
        Bounds place = preview();
        desk.shot("tab-of-the-side.png");
        assertNotNull(place, "where there is room in the middle");
        hand.release();
        String balance = hand.newest();
        assertEquals("[BALANCE]", hand.tabs(balance));
        await("it stands where it was shown", () -> onFx(() -> desk.frame(balance) != null && near(place, desk.frame(balance))));
        assertEquals("RIGHT_TOP", hand.state().placement(company));
    }

    @Test void whatThePullHasMadeCanBeTakenBackAndIsThereAfterARestart() throws Exception {
        String company = hand.company("DEMO-ARVX");
        hand.press(middle(hand.in(company, "#tab-figures")));
        hand.move(point(onFx(() -> desk.frame(company)), 0.5, 0.95));
        hand.release();
        String figures = hand.newest();
        assertEquals("[FIGURES]", hand.tabs(figures));
        desk.run(new WorkspaceCommand.Undo());
        assertEquals(Hand.ALL, hand.tabs(company));
        assertEquals("zu", hand.tabs(figures));

        hand.press(middle(hand.in(company, "#tab-forecast")));
        hand.move(point(hand.in(company, "#tab-profile"), 0.1, 0.5));
        hand.release();
        hand.press(middle(hand.in(company, "#tab-analysts")));
        hand.move(point(onFx(() -> desk.frame(company)), 0.5, 0.95));
        hand.release();
        String analysts = hand.newest(), before = hand.tabs(company) + " | " + hand.tabs(analysts);
        assertEquals("FORECAST [PROFILE] BALANCE DIVIDENDS FIGURES | [ANALYSTS]", before);
        Object places = List.of(hand.state().panel(company).orElseThrow().bounds(), hand.state().panel(analysts).orElseThrow().bounds());
        desk.close();
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        hand = new Hand(desk);
        List<PanelState> windows = hand.state().panels().stream().filter(panel -> panel.kind() == PanelKind.COMPANY && hand(panel)).toList();
        assertEquals(before, windows.stream().map(PanelState::panelId).map(this::tabs).collect(Collectors.joining(" | ")));
        assertEquals(places, windows.stream().map(PanelState::bounds).toList());
    }

    private boolean hand(PanelState panel) {
        return !panel.tabNames().equals(List.of()) && desk.workspace().state().inCenter(panel.panelId());
    }

    private String tabs(String panel) {
        try {
            return hand.tabs(panel);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    @Test void aTabOfAWindowBesideTheProgramIsLetGoInItsMiddleOrBesideItsWindow() throws Exception {
        String company = hand.company("DEMO-ARVX"), chart = hand.state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).findFirst().orElseThrow().panelId();
        desk.run(new WorkspaceCommand.UndockPanel(company, true));
        await("it stands beside the program", () -> hand.outside().size() == 1);
        Stage outside = hand.outside().getFirst();
        onFx(() -> {
            outside.setX(1410);
            outside.setY(200);
            return null;
        });
        Thread.sleep(700);
        hand.turnTo(outside);
        hand.press(middle(hand.in(company, "#tab-balance")));
        hand.move(point(onFx(() -> desk.frame(chart)), 0.96, 0.5));
        assertEquals("Bilanz", inHand());
        assertNotNull(preview());
        hand.release();
        String balance = hand.newest();
        assertEquals("[BALANCE]", hand.tabs(balance));
        assertFalse(hand.state().panel(balance).orElseThrow().undocked());
        assertTrue(hand.state().panel(company).orElseThrow().undocked());

        // Straight back into the row outside.
        hand.press(hand.bar(balance));
        hand.move(point(hand.in(company, "#tab-figures"), 0.9, 0.5));
        assertTrue(onFx(() -> desk.frame(company).bar().getStyleClass().contains("drop-target")));
        hand.release();
        await("it is the last one there", () -> "PROFILE FORECAST DIVIDENDS ANALYSTS FIGURES [BALANCE]".equals(hand.tabs(company)));
        assertEquals(1, hand.outside().size());

        // Pulled down and let go over the window it comes from: beside that, but not from its own title bar.
        hand.press(middle(hand.in(company, "#tab-figures")));
        hand.move(hand.bar(company));
        hand.release();
        assertEquals("PROFILE FORECAST DIVIDENDS ANALYSTS FIGURES [BALANCE]", hand.tabs(company));
        Point2D content = middle(hand.in(company, "#company-" + company));
        hand.press(middle(hand.in(company, "#tab-figures")));
        hand.move(content);
        hand.release();
        String figures = hand.newest();
        assertEquals("[FIGURES]", hand.tabs(figures));
        assertTrue(hand.state().panel(figures).orElseThrow().undocked());
        await("two windows beside the program", () -> hand.outside().size() == 2);
    }

    // ── "Optionsscheine" ────────────────────────────────────────

    @Test void aSearchIsPulledIntoAWindowOfItsOwnAndItsOnlyTabBackAgain() throws Exception {
        hand.size(1900, 1000);
        String first = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.WARRANTS, desk.instrument("DEMO-ARVX"), null));
        desk.run(new WorkspaceCommand.MaximizePanel(first, true));
        desk.run(new WorkspaceCommand.OpenTab(first));
        desk.run(WorkspaceCommand.AssignInstrument.of(first, desk.instrument("DEMO-QNDL"), null));
        List<String> ids = hand.state().panel(first).orElseThrow().tabNames();
        await("two tabs", () -> hand.in(first, "#tab-" + ids.get(1)) != null && onFx(() -> desk.frame(first).getWidth() > 300));
        Thread.sleep(500);
        Node tab = hand.in(first, "#tab-" + ids.get(0));
        hand.press(point(tab, 0.5, 0.5));
        hand.move(point(onFx(() -> desk.frame(first)), 0.97, 0.5));
        assertEquals(desk.instrument("DEMO-ARVX").name(), inHand());
        Bounds place = preview();
        desk.shot("search-in-hand.png");
        hand.release();
        String second = hand.newest();
        await("half of the window, where it was shown", () -> onFx(() -> desk.frame(second) != null && near(place, desk.frame(second))
                && desk.frame(first).getLayoutX() + desk.frame(first).getWidth() < place.getMinX() + 2));
        assertEquals("[" + ids.get(0) + "]", hand.tabs(second));
        assertEquals("[" + ids.get(1) + "]", hand.tabs(first));
        await("it shows its share", () -> onFx(() -> desk.workspace().instrumentOf(second, ids.get(0)).map(share -> share.id()).orElse("")).equals(desk.instrument("DEMO-ARVX").id()));
        await("both stand there", () -> hand.in(second, "#tab-" + ids.get(0)) != null && onFx(() -> desk.frame(second).getWidth() > 200));
        Thread.sleep(400);

        // Its only tab stands in a row, so that can be taken as well.
        hand.press(point(hand.in(second, "#tab-" + ids.get(0)), 0.5, 0.5));
        hand.move(point(onFx(() -> desk.frame(first)), 0.5, 0.7));
        assertNull(preview(), "it has a window of its own already");
        hand.move(point(hand.in(first, "#tab-" + ids.get(1)), 0.1, 0.5));
        desk.shot("search-back.png");
        hand.release();
        await("back in the row", () -> "zu".equals(hand.tabs(second)));
        assertEquals("[" + ids.get(0) + "] " + ids.get(1), hand.tabs(first));
        assertEquals(List.of(ids.get(0), ids.get(1)), hand.state().panel(first).orElseThrow().tabs().stream().map(PanelTab::id).toList());
    }

    private static boolean near(Bounds place, DockWidget window) {
        return Math.abs(place.getMinX() - window.getLayoutX()) < 2 && Math.abs(place.getMinY() - window.getLayoutY()) < 2
                && Math.abs(place.getWidth() - window.getWidth()) < 2 && Math.abs(place.getHeight() - window.getHeight()) < 2;
    }
}
