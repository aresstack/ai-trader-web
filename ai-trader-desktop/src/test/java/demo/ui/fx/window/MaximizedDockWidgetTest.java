package demo.ui.fx.window;

import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A maximized window in the central area: its edges are no handles, a pull at the title bar takes it off. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MaximizedDockWidgetTest {
    private DockPane pane;
    private DockWidget widget;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            pane = new DockPane();
            widget = new DockWidget("Weltlage", new StackPane(new Label("content")));
            pane.addWidget(widget);
            widget.setGeometry(new DockWidget.Geometry(100, 80, 500, 300));
            stage = new Stage();
            stage.setScene(new Scene(pane, 1000, 700));
            stage.show();
            return null;
        });
        settle();
        fx(() -> {
            widget.setMaximized(true);
            return null;
        });
        settle();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            stage.close();
            return null;
        });
    }

    @Test void aDragCannotTakeTheWindowOutOfThePane() throws Exception {
        fx(() -> {
            widget.setMaximized(false);
            Node bar = widget.getChildrenUnmodifiable().get(0);
            Point2D grip = bar.localToScene(200, 10);
            bar.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, grip, true));
            for (int step = 1; step <= 10; step++) bar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, grip.add(-300 * step, -200 * step), true));
            bar.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, grip.add(-3000, -2000), false));
            return null;
        });
        settle();
        DockWidget.Geometry left = fx(widget::geometry);
        assertTrue(left.y() >= 0, "the title bar stays below the pane's top edge: " + left);
        assertTrue(left.x() + left.width() >= 100, "a grip of the title bar stays inside: " + left);
    }

    @Test void aWindowMaximizedBeforeItHadAPlaceRestoresToAUsableSize() throws Exception {
        DockWidget fresh = fx(() -> {
            DockWidget created = new DockWidget("Neu", new StackPane(new Label("content")));
            created.setPrefSize(0, 0);
            pane.getChildren().add(created);
            created.setMaximized(true);
            created.setMaximized(false);
            return created;
        });
        settle();
        DockWidget.Geometry restored = fx(fresh::geometry);
        assertTrue(restored.width() >= 180 && restored.height() >= 120, "not a window without a size: " + restored);
    }

    @Test void theEdgesOfAMaximizedWindowDoNotResizeIt() throws Exception {
        assertEquals(new DockWidget.Geometry(100, 80, 500, 300), fx(widget::geometry), "the earlier frame is kept for the restore");
        fx(() -> {
            Point2D leftEdge = widget.localToScene(2, 300);
            widget.fireEvent(mouse(MouseEvent.MOUSE_MOVED, leftEdge, false));
            assertEquals(Cursor.DEFAULT, widget.getCursor(), "no resize cursor at the edge");
            widget.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, leftEdge, true));
            widget.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, leftEdge.add(200, 0), true));
            widget.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, leftEdge.add(200, 0), false));
            return null;
        });
        settle();
        assertTrue(fx(widget::isMaximized));
        assertEquals(0, fx(widget::getLayoutX), 0.5);
        assertEquals(1000, fx(widget::getWidth), 0.5, "still as wide as the area");
        assertEquals(700, fx(widget::getHeight), 0.5);
    }

    @Test void aShakyClickOnTheTitleBarLeavesItMaximized() throws Exception {
        fx(() -> {
            Node bar = widget.lookup(".panel-header");
            Point2D grip = bar.localToScene(600, 10);
            bar.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, grip, true));
            bar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, grip.add(3, 2), true));
            bar.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, grip.add(3, 2), false));
            return null;
        });
        assertTrue(fx(widget::isMaximized));
        assertEquals(1000, fx(widget::getWidth), 0.5);
    }

    @Test void aPullAtTheTitleBarRestoresTheWindowAndMovesIt() throws Exception {
        fx(() -> {
            Node bar = widget.lookup(".panel-header");
            // Gripped at 60 % of the bar's width.
            Point2D grip = bar.localToScene(600, 10);
            bar.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, grip, true));
            bar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, grip.add(0, 40), true));
            assertFalse(widget.isMaximized(), "the pull takes the window off");
            assertEquals(500, widget.getWidth(), 0.5, "back at its earlier size");
            assertEquals(300, widget.getHeight(), 0.5);
            assertEquals(600 - 0.6 * 500, widget.getLayoutX(), 1, "the pointer keeps its relative place on the bar");
            assertEquals(40, widget.getLayoutY(), 1);
            bar.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, grip.add(50, 100), true));
            bar.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, grip.add(50, 100), false));
            return null;
        });
        assertEquals(350, fx(widget::getLayoutX), 1, "and then follows the pointer");
        assertEquals(100, fx(widget::getLayoutY), 1);
        assertFalse(fx(widget::isMaximized));
    }

    /** Two windows that touch, the upper one in front: its shadow falls on the title bar of the lower one. */
    @Test void theShadowOfAWindowTakesNoClicksOfItsNeighbour() throws Exception {
        List<String> pressed = new ArrayList<>();
        fx(() -> {
            ThemeManager.get().style(stage.getScene());
            widget.setMaximized(false);
            widget.setGeometry(new DockWidget.Geometry(100, 50, 500, 200));
            DockWidget below = new DockWidget("Kurse", new StackPane(new Label("content")));
            pane.addWidget(below);
            below.setGeometry(new DockWidget.Geometry(100, 250, 500, 200));
            widget.toFront();
            widget.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> pressed.add("above"));
            below.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> pressed.add("below"));
            return null;
        });
        settle();
        for (int y : List.of(245, 253, 258)) {
            fx(() -> {
                Point2D at = pane.localToScreen(300, y);
                Robot robot = new Robot();
                robot.mouseMove(at);
                robot.mousePress(MouseButton.PRIMARY);
                robot.mouseRelease(MouseButton.PRIMARY);
                return null;
            });
            settle();
        }
        assertEquals(List.of("above", "below", "below"), fx(() -> List.copyOf(pressed)));
    }

    private static MouseEvent mouse(EventType<MouseEvent> type, Point2D scene, boolean primaryDown) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
                type == MouseEvent.MOUSE_MOVED ? MouseButton.NONE : MouseButton.PRIMARY, 1,
                false, false, false, false, primaryDown, false, false, true, false, false, null);
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 2; pass++) {
            Thread.sleep(120);
            fx(() -> null);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
