package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.window.DockWidget;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.robot.Robot;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The real mouse and the real keys in the running program, and what of its windows they take hold of. */
final class Hand {
    /** The tabs of a new window "Unternehmen". */
    static final String ALL = "[PROFILE] BALANCE FORECAST DIVIDENDS ANALYSTS FIGURES";

    private final DemoDesk desk;
    private final Robot robot;
    private boolean pressed;

    /** The program stands at the upper left corner of the screen, with room for a window beside it. */
    Hand(DemoDesk desk) throws Exception {
        this.desk = desk;
        robot = onFx(Robot::new);
        onFx(() -> {
            desk.stage().setX(0);
            desk.stage().setY(0);
            return null;
        });
        size(1400, 860);
    }

    /** Until the workspace has heard of it: it finds places for new windows in the area that it knows. */
    void size(double width, double height) throws Exception {
        onFx(() -> {
            desk.stage().setWidth(width);
            desk.stage().setHeight(height);
            return null;
        });
        String chart = state().panelOfKind(PanelKind.CHART).orElseThrow().panelId();
        calm("the middle has its size", 12, () -> desk.frame(chart) == null || desk.frame(chart).getParent() == null ? null : desk.frame(chart).getParent().getLayoutBounds());
    }

    /** Something that has stayed the same for so many looks, a twentieth of a second apart and with a program that answers. */
    private static Bounds calm(String what, int looks, Callable<Bounds> place) throws Exception {
        Bounds[] last = new Bounds[1];
        int[] same = new int[1];
        await(what, () -> {
            Bounds now = onFx(place);
            same[0] = now != null && now.equals(last[0]) ? same[0] + 1 : 0;
            last[0] = now;
            return same[0] == looks;
        });
        return last[0];
    }

    // ── What is there ───────────────────────────────────────────

    WorkspaceState state() throws Exception {
        return onFx(() -> desk.workspace().state());
    }

    /** The tabs of a window from left to right, the one in front in brackets; "zu" for a window that is gone. */
    String tabs(String panel) throws Exception {
        PanelState window = state().panel(panel).orElse(null);
        return window == null ? "zu" : window.tabNames().stream().map(tab -> tab.equals(window.frontTab()) ? "[" + tab + "]" : tab).collect(Collectors.joining(" "));
    }

    /** The window opened last. */
    String newest() throws Exception {
        return state().panels().getLast().panelId();
    }

    /** Something in a window, wherever that stands. */
    Node in(String panel, String selector) throws Exception {
        return onFx(() -> {
            DockWidget frame = desk.frame(panel);
            Node root = frame == null ? desk.stage().getScene().getRoot().lookup("#company-" + panel) : frame.isUndocked() ? frame.window().getScene().getRoot() : frame;
            return root == null ? null : root.lookup(selector);
        });
    }

    /** A window "Unternehmen" in the middle, with all its tabs. */
    String company(String instrument) throws Exception {
        String company = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.COMPANY, desk.instrument(instrument), null));
        await("the window is there", () -> in(company, "#tab-analysts") != null && onFx(() -> desk.frame(company).getWidth() > 300));
        Thread.sleep(500);
        assertEquals(ALL, tabs(company));
        return company;
    }

    /** The windows beside the program. */
    List<Stage> outside() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(window -> window instanceof Stage && window != desk.stage() && window.isShowing()).map(Stage.class::cast).toList());
    }

    /** Where the title bar of a window can be gripped: in the widest gap between its buttons. */
    Point2D bar(String panel) throws Exception {
        return onFx(() -> {
            PanelHeader bar = desk.frame(panel).bar();
            Bounds all = bar.localToScreen(bar.getLayoutBounds());
            double y = all.getCenterY(), from = all.getMinX(), best = 0, middle = 0;
            for (double x = from; x < all.getMaxX(); x++) {
                Point2D at = new Point2D(x, y);
                if (bar.lookupAll("*").stream().anyMatch(node -> PanelHeader.onControl(node) && node.isVisible() && node.contains(node.screenToLocal(at)))) from = x + 1;
                if (x - from <= best) continue;
                best = x - from;
                middle = (from + x) / 2;
            }
            return new Point2D(middle, y);
        });
    }

    static Point2D middle(Node node) throws Exception {
        return point(node, 0.5, 0.5);
    }

    /** A point of something on the screen, once that has come to rest there. */
    static Point2D point(Node node, double x, double y) throws Exception {
        assertNotNull(node);
        Bounds place = calm("it has come to rest", 8, () -> node.localToScreen(node.getLayoutBounds()));
        return new Point2D(place.getMinX() + x * place.getWidth(), place.getMinY() + y * place.getHeight());
    }

    // ── What it does ────────────────────────────────────────────

    void press(Point2D at) throws Exception {
        move(at);
        // A tooltip that goes away with the press takes the hold of the mouse along, on Linux.
        await("no tooltip is in the way", () -> onFx(() -> Window.getWindows().stream().noneMatch(window -> window instanceof PopupWindow && window.isShowing())));
        pressed = true;
        heard(event -> event.getEventType() == MouseEvent.MOUSE_PRESSED, () -> robot.mousePress(MouseButton.PRIMARY));
        Thread.sleep(80);
    }

    void move(Point2D to) throws Exception {
        Point2D from = onFx(robot::getMousePosition);
        if (from.distance(to) < 2) return;
        for (int step = 1; step <= 5; step++) {
            Point2D at = from.interpolate(to, step / 6.0);
            onFx(() -> {
                robot.mouseMove(at);
                return null;
            });
            Thread.sleep(25);
        }
        heard(event -> event instanceof MouseEvent mouse && to.distance(mouse.getScreenX(), mouse.getScreenY()) < 2, () -> robot.mouseMove(to));
        Thread.sleep(120);
    }

    void release() throws Exception {
        pressed = false;
        heard(event -> event.getEventType() == MouseEvent.MOUSE_RELEASED, () -> robot.mouseRelease(MouseButton.PRIMARY));
        Thread.sleep(300);
    }

    /** At the end of a test, also of one that broke off with something in the hand: the next one has the same mouse. */
    void rest() throws Exception {
        if (pressed) release();
    }

    void click(Point2D at) throws Exception {
        press(at);
        release();
    }

    void rightClick(Point2D at) throws Exception {
        move(at);
        heard(event -> event.getEventType() == MouseEvent.MOUSE_RELEASED, () -> {
            robot.mousePress(MouseButton.SECONDARY);
            robot.mouseRelease(MouseButton.SECONDARY);
        });
        Thread.sleep(300);
    }

    /** The user turns to a window of the system. Elsewhere a click does that; here nobody manages the windows. */
    void turnTo(Stage window) throws Exception {
        onFx(() -> {
            window.requestFocus();
            return null;
        });
        await("it has the keyboard", () -> onFx(window::isFocused));
        Thread.sleep(150);
    }

    /** Pressed one after another in this window and let go again. */
    void keys(Stage window, KeyCode... keys) throws Exception {
        turnTo(window);
        heard(event -> event instanceof KeyEvent key && key.getEventType() == KeyEvent.KEY_RELEASED && key.getCode() == keys[0], () -> {
            for (KeyCode key : keys) robot.keyPress(key);
            for (int at = keys.length - 1; at >= 0; at--) robot.keyRelease(keys[at]);
        });
        Thread.sleep(300);
    }

    /** Does something and waits until the program has heard of it. A busy machine takes its time for that; where nothing of the program is, nothing hears. */
    private void heard(Predicate<InputEvent> what, Runnable done) throws Exception {
        CountDownLatch heard = new CountDownLatch(1);
        EventHandler<InputEvent> ear = event -> {
            if (what.test(event)) heard.countDown();
        };
        List<Window> windows = onFx(() -> {
            List<Window> all = List.copyOf(Window.getWindows());
            all.forEach(window -> window.addEventFilter(InputEvent.ANY, ear));
            done.run();
            return all;
        });
        heard.await(3, TimeUnit.SECONDS);
        onFx(() -> {
            windows.forEach(window -> window.removeEventFilter(InputEvent.ANY, ear));
            return null;
        });
    }
}
