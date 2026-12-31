package demo.ui.fx.toolwindow;

import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two tool windows sharing the right column: they stay inside it and keep the sizes the user set. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ToolWindowLayoutTest {
    private static final ToolPlacement.Side RIGHT = ToolPlacement.Side.RIGHT;

    private final ToolWindowModel model = new ToolWindowModel();
    private final List<String> resizes = new ArrayList<>();
    private ToolWindowLayout layout;
    private Stage stage;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            // Wider than the column, like a news table with its filters.
            StackPane wide = new StackPane(new Label("wide"));
            wide.setMinWidth(480);
            model.register(new ToolWindow("chat", "Chat", Icons.CHAT, ToolPlacement.RIGHT_TOP, () -> new StackPane(new Label("chat"))));
            model.register(new ToolWindow("news", "News", Icons.NEWS, ToolPlacement.RIGHT_BOTTOM, () -> wide));
            model.register(new ToolWindow("notes", "Notes", Icons.NEWS, ToolPlacement.RIGHT_BOTTOM, () -> new StackPane(new Label("notes"))));
            model.setWidth(RIGHT, 385);
            model.setTopShare(RIGHT, 0.3);
            model.show("chat");
            model.show("news");
            model.onResize(changed -> resizes.add(changed.width(RIGHT) + "/" + changed.topShare(RIGHT)));
            layout = new ToolWindowLayout(model, new StackPane(new Label("centre")));
            stage = new Stage();
            stage.setScene(new Scene(layout, 1100, 800));
            stage.show();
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

    @Test void aWindowWithWideContentStaysInsideItsColumn() throws Exception {
        Bounds chat = fx(() -> bounds(pane("chat")));
        Bounds news = fx(() -> bounds(pane("news")));
        assertEquals(385, chat.getWidth(), 6);
        assertEquals(chat.getMinX(), news.getMinX(), 0.5, "both windows of a column start at the same edge");
        assertEquals(chat.getMaxX(), news.getMaxX(), 0.5, "both windows of a column end at the same edge");
        Bounds content = fx(() -> bounds(pane("news").content()));
        assertTrue(content.getMinX() >= news.getMinX() && content.getMaxX() <= news.getMaxX(),
                "the content gets the room of its window, not its own minimum: " + content);
    }

    @Test void theStoredSplitIsShownAndLayoutAloneNeverChangesIt() throws Exception {
        assertEquals(0.3, fx(this::shownTopShare), 0.02, "the stored share is on screen after opening");
        fx(() -> {
            stage.setHeight(500);
            stage.setWidth(1400);
            return null;
        });
        settle();
        fx(() -> {
            model.hide("news");
            model.show("news");
            return null;
        });
        settle();
        assertEquals(0.3, model.topShare(RIGHT), "resizing the main window and reopening is not a user choice");
        assertEquals(385, model.width(RIGHT));
        assertEquals(0.3, fx(this::shownTopShare), 0.02);
        assertEquals(385, fx(() -> bounds(pane("chat")).getWidth()), 6);
        assertTrue(resizes.isEmpty(), "nothing was reported as dragged: " + resizes);
    }

    @Test void draggedSizesAreReportedAndSurviveAContentChangeAndAWindowResize() throws Exception {
        fx(() -> {
            drag(divider(column()), 0, 150);
            return null;
        });
        settle();
        double share = model.topShare(RIGHT);
        assertTrue(share > 0.45 && share < 0.55, "the top window grew by 150 of about 790 pixels: " + share);
        assertEquals(1, resizes.size(), "one drag is one report: " + resizes);

        fx(() -> {
            drag(divider(outer()), -100, 0);
            return null;
        });
        settle();
        assertEquals(485, model.width(RIGHT), 6, "the column grew by 100 pixels");
        assertEquals(2, resizes.size(), "one drag is one report: " + resizes);
        double width = model.width(RIGHT);

        // Another window takes the bottom slot, then the main window changes its size.
        fx(() -> {
            model.show("notes");
            return null;
        });
        settle();
        fx(() -> {
            stage.setWidth(1500);
            stage.setHeight(600);
            return null;
        });
        settle();
        assertEquals(share, model.topShare(RIGHT));
        assertEquals(width, model.width(RIGHT));
        assertEquals(share, fx(this::shownTopShare), 0.02, "the split stays where the user put it");
        assertEquals(width, fx(() -> bounds(pane("chat")).getWidth()), 6, "the column keeps its width");
        assertEquals(2, resizes.size(), "nothing else counted as a drag: " + resizes);
    }

    @Test void aColumnNobodyDraggedTakesItsShareOfTheWindow() throws Exception {
        fx(() -> {
            model.setWidth(RIGHT, 0.32);
            model.hide("chat");
            model.show("chat");
            return null;
        });
        settle();
        assertEquals(352, fx(() -> bounds(pane("chat")).getWidth()), 26, "about a third of a small window, less the rail");
        fx(() -> {
            stage.setWidth(1800);
            return null;
        });
        settle();
        assertEquals(390, fx(() -> bounds(pane("chat")).getWidth()), 6, "a wide window gives its room to the middle");
        assertEquals(0.32, model.width(RIGHT), "and it is still a share");
        fx(() -> {
            drag(divider(outer()), -60, 0);
            return null;
        });
        settle();
        assertEquals(450, model.width(RIGHT), 6, "dragged once, it is as wide as the user wants it");
    }

    @Test void aWindowThatIsGoneBeforeItsTurnIsNeverBuilt() throws Exception {
        List<String> built = new ArrayList<>();
        fx(() -> {
            ToolWindowModel tools = new ToolWindowModel();
            Map<String, ToolPlacement> places = Map.of("hidden", ToolPlacement.LEFT_TOP, "closed", ToolPlacement.RIGHT_TOP, "stays", ToolPlacement.RIGHT_BOTTOM);
            places.forEach((id, place) -> {
                tools.register(new ToolWindow(id, id, Icons.NEWS, place, () -> {
                    built.add(id);
                    return new StackPane();
                }));
                tools.show(id);
            });
            Map<String, Runnable> turns = new LinkedHashMap<>();
            new ToolWindowLayout(tools, new StackPane(), null, turns::put);
            assertEquals(places.keySet(), turns.keySet(), "all of them wait");
            tools.hide("hidden");
            tools.unregister("closed");
            turns.values().forEach(Runnable::run);
            return null;
        });
        assertEquals(List.of("stays"), built);
    }

    private double shownTopShare() {
        Bounds column = bounds(column());
        return (bounds(pane("chat")).getMaxY() - column.getMinY()) / column.getHeight();
    }

    private ToolWindowPane pane(String id) {
        for (Node node : layout.lookupAll(".tool-window")) {
            if (node instanceof ToolWindowPane window && window.tool().id().equals(id)) return window;
        }
        throw new AssertionError("no open window " + id);
    }

    private SplitPane column() {
        return (SplitPane) layout.lookup(".tool-column");
    }

    private SplitPane outer() {
        return (SplitPane) layout.lookup(".tool-split");
    }

    private static Node divider(SplitPane owner) {
        return owner.getChildrenUnmodifiable().stream()
                .filter(node -> node.getStyleClass().contains("split-pane-divider")).findFirst().orElseThrow();
    }

    private static void drag(Node divider, double dx, double dy) {
        Bounds bounds = bounds(divider);
        Point2D from = new Point2D(bounds.getCenterX(), bounds.getCenterY());
        Point2D to = from.add(dx, dy);
        divider.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, from));
        divider.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, to));
        divider.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, to));
    }

    private static MouseEvent mouse(EventType<MouseEvent> type, Point2D scene) {
        return new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(), MouseButton.PRIMARY, 1,
                false, false, false, false, type != MouseEvent.MOUSE_RELEASED, false, false, true, false, false, null);
    }

    private static Bounds bounds(Node node) {
        return node.localToScene(node.getLayoutBounds());
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 3; pass++) {
            Thread.sleep(150);
            fx(() -> null);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
