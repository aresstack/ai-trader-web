package demo.ui.fx.window;

import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The buttons of a window: closing at the end, minimizing beside it, and a window that never gets too narrow for them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowButtonsTest {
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
            widget = new DockWidget("Kurse", new StackPane(new Label("content")));
            widget.setOnMinimize(() -> { });
            pane.addWidget(widget);
            widget.setGeometry(new DockWidget.Geometry(300, 80, 500, 300));
            stage = new Stage();
            stage.setScene(new Scene(pane, 1000, 700));
            ThemeManager.get().style(stage.getScene());
            stage.show();
            return null;
        });
        settle();
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            if (widget.isUndocked()) widget.redockNow();
            stage.close();
            return null;
        });
    }

    @Test void closingStandsAtTheEndAndMinimizingBesideIt() throws Exception {
        assertEquals(List.of("Aktualisieren", "Abdocken", "Maximieren", "Minimieren", "Schließen"), names(widget));
        fx(() -> {
            widget.setTitle("Unternehmenskennzahlen");
            widget.setGeometry(new DockWidget.Geometry(300, 80, widget.leastWidth(), 300));
            return null;
        });
        settle();
        assertEquals(List.of("Optionen", "Minimieren", "Schließen"), names(widget), "the others are in the menu now");
    }

    @Test void aWindowOfItsOwnHasThemInTheSameOrder() throws Exception {
        fx(() -> {
            widget.undockNow();
            return null;
        });
        settle();
        Window own = fx(() -> Window.getWindows().stream().filter(window -> window != stage && window.isShowing()).findFirst().orElseThrow());
        assertEquals(List.of("Aktualisieren", "Eindocken", "Maximieren", "Minimieren", "Zurück ins Hauptfenster"), names(own.getScene().getRoot()));
        double least = fx(widget::leastWidth);
        assertTrue(fx(() -> ((Stage) own).getMinWidth()) > least, "its own buttons need room, too");
    }

    @Test void theUserCannotMakeAWindowNarrowerThanItsBarNeeds() throws Exception {
        double least = fx(widget::leastWidth);
        pull(new Point2D(497, 150), -900);
        assertEquals(new DockWidget.Geometry(300, 80, least, 300), fx(widget::geometry), "pulled at the right edge");

        fx(() -> {
            widget.setGeometry(new DockWidget.Geometry(300, 80, 500, 300));
            return null;
        });
        settle();
        pull(new Point2D(2, 150), 900);
        assertEquals(new DockWidget.Geometry(800 - least, 80, least, 300), fx(widget::geometry), "pulled at the left edge, the right one stays");
    }

    /** A neighbour's edge attracts the edge that is pulled, but not into a window that is too narrow. */
    @Test void theEdgeOfANeighbourDoesNotMakeItTooNarrow() throws Exception {
        double least = fx(widget::leastWidth);
        fx(() -> {
            DockWidget neighbour = new DockWidget("Neuigkeiten", new StackPane(new Label("content")));
            pane.addWidget(neighbour);
            neighbour.setGeometry(new DockWidget.Geometry(300 + least - 8, 420, 300, 200));
            return null;
        });
        settle();
        pull(new Point2D(497, 150), -900);
        assertEquals(least, fx(widget::geometry).width(), 0.5);
    }

    /** Takes the edge at a place of the window and moves it sideways. */
    private void pull(Point2D place, double by) throws Exception {
        fx(() -> {
            Point2D from = widget.localToScene(place);
            widget.fireEvent(mouse(MouseEvent.MOUSE_MOVED, from, false));
            widget.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, from, true));
            for (int step = 1; step <= 5; step++) widget.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, from.add(by * step / 5, 0), true));
            widget.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, from.add(by, 0), false));
            return null;
        });
        settle();
    }

    /** The buttons somebody sees, from left to right, by their tooltips. */
    private static List<String> names(Node inside) throws Exception {
        return fx(() -> inside.lookupAll(".button").stream().filter(WindowButtonsTest::seen).map(ButtonBase.class::cast)
                .sorted(Comparator.comparingDouble(button -> button.localToScene(0, 0).getX()))
                .map(button -> button.getTooltip().getText()).map(text -> text.replace(" (in die Statusleiste)", "")).toList());
    }

    private static boolean seen(Node node) {
        if (!(node instanceof ButtonBase button) || !(node instanceof IconButton) && !node.getStyleClass().contains("win-btn")) return false;
        for (Node at = button; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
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
