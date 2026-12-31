package demo.ui.fx.window;

import com.aresstack.aitrader.adapter.windows.NativeWindowSupport;
import demo.ui.fx.shell.ProgramFrame;
import javafx.application.Platform;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Windows moves the windows of the program itself. Meanwhile the program goes on and shows where a window can be let go. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SystemMoveTest {
    /** Plays Windows: the call lasts until the user lets go, and what else is to be done goes on in it. */
    private static final class Windows implements NativeWindowSupport {
        private Runnable begins = () -> { };
        private boolean holds, askedByTheMouse;

        @Override public boolean available() { return true; }
        @Override public String unavailableReason() { return ""; }
        @Override public long findWindow(String title) { return 4711; }
        @Override public boolean makeStandardWindow(long hwnd) { return true; }
        @Override public long style(long hwnd) { return 0; }
        @Override public int[] windowRect(long hwnd) { return new int[0]; }
        @Override public int[] clientRect(long hwnd) { return new int[0]; }

        @Override public boolean beginMove(long hwnd) {
            askedByTheMouse = StackWalker.getInstance().walk(calls -> calls.anyMatch(call -> call.getMethodName().equals("notifyMouse")));
            begins.run();
            holds = true;
            Platform.enterNestedEventLoop(this);
            return true;
        }

        void letGo() {
            holds = false;
            Platform.exitNestedEventLoop(this, null);
        }
    }

    private final Windows system = new Windows();
    private final List<Stage> opened = new ArrayList<>();
    private Robot robot;

    @BeforeEach void start() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        robot = fx(Robot::new);
        NativeWindows.use(system);
    }

    @AfterEach void end() throws Exception {
        fx(() -> {
            robot.mouseRelease(MouseButton.PRIMARY);
            if (system.holds) system.letGo();
            opened.forEach(Stage::close);
            NativeWindows.use(null);
            return null;
        });
    }

    // ── A window beside the program ─────────────────────────────

    private final List<String> told = new ArrayList<>();
    private Stage beside;

    private void undock() throws Exception {
        beside = fx(() -> {
            DockPane pane = new DockPane();
            DockWidget widget = new DockWidget("Weltlage", new StackPane(new Label("content")));
            pane.addWidget(widget);
            widget.setGeometry(new DockWidget.Geometry(100, 80, 500, 300));
            widget.setDragDock(new DockWidget.DragDock() {
                @Override public boolean hover(double x, double y) {
                    told.add("über " + Math.round(x) + "," + Math.round(y));
                    return x > 900;
                }

                @Override public boolean drop(double x, double y) {
                    told.add("abgelegt " + Math.round(x) + "," + Math.round(y));
                    return true;
                }

                @Override public void cancel() {
                    told.add("vorbei");
                }
            });
            Stage program = new Stage();
            program.setScene(new Scene(pane, 1000, 700));
            program.setX(0);
            program.setY(0);
            program.show();
            widget.undockNow();
            opened.addAll(List.of(program, (Stage) widget.window()));
            return (Stage) widget.window();
        });
        Thread.sleep(400);
        press(fx(() -> new Point2D(beside.getX() + 260, beside.getY() + 14)));
        await("the system moves it", () -> system.holds);
        assertTrue(fx(() -> system.askedByTheMouse), "not by a task: nothing else would get its turn on Windows until it is over");
    }

    @Test void aWindowShowsWhereItCanBeLetGoWhileTheSystemMovesIt() throws Exception {
        undock();
        point(1010, 333);
        await("the program looks what is there", () -> told.contains("über 1010,333"));
        assertTrue(fx(beside::getOpacity) < 1, "the user sees what lies under it");
        point(700, 340);
        await("and there", () -> told.contains("über 700,340"));
        assertEquals(1, fx(beside::getOpacity));
        point(1020, 350);
        await("and back", () -> told.contains("über 1020,350"));
        fx(() -> {
            beside.setX(beside.getX() + 300);
            system.letGo();
            return null;
        });
        await("it is let go there", () -> told.contains("abgelegt 1020,350"));
        assertEquals(List.of("vorbei", "abgelegt 1020,350"), fx(() -> told.subList(told.size() - 2, told.size())));
        assertEquals(1, fx(beside::getOpacity));
    }

    @Test void afterEscapeItIsWhereItWasAndGoesNowhere() throws Exception {
        undock();
        point(1010, 333);
        await("the program looks what is there", () -> told.contains("über 1010,333"));
        fx(() -> {
            system.letGo();
            return null;
        });
        await("that is over", () -> told.getLast().equals("vorbei"));
        Thread.sleep(200);
        assertTrue(fx(() -> told.stream().noneMatch(each -> each.startsWith("abgelegt"))));
        assertEquals(1, fx(beside::getOpacity));
    }

    // ── The program itself ──────────────────────────────────────

    /** Over the whole screen; before that it was 1000 wide. */
    private Stage maximized() throws Exception {
        ProgramFrame frame = fx(() -> {
            Stage program = new Stage();
            opened.add(program);
            ProgramFrame opening = ProgramFrame.open(program, null);
            Pane bar = new Pane();
            bar.setPrefHeight(45);
            BorderPane root = new BorderPane(new StackPane());
            root.setTop(bar);
            opening.fill(root);
            opening.moveBy(bar, node -> true);
            program.setX(60);
            program.setY(240);
            program.setWidth(1000);
            program.setHeight(600);
            return opening;
        });
        await("it stands there", () -> frame.scene().getWidth() == 1000);
        fx(() -> {
            frame.toggleMaximize();
            return null;
        });
        await("it fills the screen", () -> frame.scene().getWidth() > 1500);
        return frame.stage();
    }

    private void hangsAt(Point2D pointer, Stage program) throws Exception {
        assertEquals(1000, fx(program::getWidth));
        assertEquals(pointer.getX() - 600, fx(program::getX), 10, "held where it was gripped, at three fifths of its bar");
        assertEquals(pointer.getY() - 12, fx(program::getY), 10);
    }

    @Test void theProgramPulledDownFromTheWholeScreenHangsAtThePointer() throws Exception {
        NativeWindows.use(NativeWindowSupport.NONE);
        Stage program = maximized();
        double middle = fx(program::getWidth) * 0.6;
        press(new Point2D(middle, 12));
        hangsAt(new Point2D(middle, 12), program);
        for (int step = 1; step <= 5; step++) point(middle - 20 * step, 12 + 40 * step);
        Thread.sleep(300);
        hangsAt(new Point2D(middle - 100, 212), program);
    }

    @Test void theSystemGetsTheProgramOnceItHasItsFormerSize() throws Exception {
        Stage program = maximized();
        double middle = fx(program::getWidth) * 0.6;
        double[] size = new double[1];
        system.begins = () -> size[0] = program.getScene().getWidth();
        press(new Point2D(middle, 12));
        await("the system moves it", () -> system.holds);
        assertEquals(1000, size[0], "the system moves the window it knows");
        assertTrue(fx(() -> system.askedByTheMouse));
        hangsAt(new Point2D(middle, 12), program);
    }

    // ── The mouse ───────────────────────────────────────────────

    private void point(double x, double y) throws Exception {
        fx(() -> {
            robot.mouseMove(x, y);
            return null;
        });
    }

    /** Presses there and pulls a little. */
    private void press(Point2D at) throws Exception {
        point(at.getX(), at.getY());
        Thread.sleep(150);
        fx(() -> {
            robot.mousePress(MouseButton.PRIMARY);
            return null;
        });
        Thread.sleep(100);
        for (int step = 1; step <= 4; step++) {
            point(at.getX() + step, at.getY() + 2 * step);
            Thread.sleep(40);
        }
    }

    private static void await(String what, Callable<Boolean> there) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (!fx(there)) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("waited in vain: " + what);
            Thread.sleep(40);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
