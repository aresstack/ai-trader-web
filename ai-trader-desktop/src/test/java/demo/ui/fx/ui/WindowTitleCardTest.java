package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** What opens under a window's name: only for a mouse that rests there, and gone as soon as it has left. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowTitleCardTest {
    private Stage stage;
    private WindowTitle title;
    private Label content;
    private int asked;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        fx(() -> {
            content = new Label("Asien offen");
            title = new WindowTitle("Weltlage");
            title.setCard(() -> {
                asked++;
                return content;
            });
            BorderPane root = new BorderPane();
            root.setTop(title);
            stage = new Stage();
            stage.setScene(new Scene(root, 400, 300));
            stage.show();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            stage.close();
            return null;
        });
    }

    @Test void itOpensForAMouseThatRestsAndClosesWhenItHasLeft() throws Exception {
        mouse(name(), MouseEvent.MOUSE_ENTERED);
        assertFalse(shown(), "not at once: the mouse may only be passing");
        Thread.sleep(wait(1) + 250);
        assertTrue(shown());
        assertEquals(1, asked);
        // On the card itself it stays, however long.
        mouse(name(), MouseEvent.MOUSE_EXITED);
        mouse(frame(), MouseEvent.MOUSE_ENTERED);
        Thread.sleep(500);
        assertTrue(shown(), "the mouse has moved onto the card");
        mouse(frame(), MouseEvent.MOUSE_EXITED);
        Thread.sleep(500);
        assertFalse(shown());
    }

    @Test void whoeverOnlyPassesOrPressesSeesNothing() throws Exception {
        mouse(name(), MouseEvent.MOUSE_ENTERED);
        mouse(name(), MouseEvent.MOUSE_EXITED);
        Thread.sleep(wait(1) + 250);
        assertFalse(shown());
        assertEquals(0, asked, "what is not shown is not worked out");
        mouse(name(), MouseEvent.MOUSE_ENTERED);
        Thread.sleep(wait(1) + 250);
        assertTrue(shown());
        mouse(name(), MouseEvent.MOUSE_PRESSED);
        assertFalse(shown(), "a press moves the window; the card would lie over it");
    }

    private Node name() throws Exception {
        return fx(() -> title.getChildrenUnmodifiable().stream().filter(node -> node instanceof Label label && "Weltlage".equals(label.getText())).findFirst().orElseThrow());
    }

    private Node frame() throws Exception {
        return fx(content::getParent);
    }

    private static long wait(int times) {
        return Math.round(times * TooltipDelay.get().millis());
    }

    private boolean shown() throws Exception {
        return fx(() -> Window.getWindows().stream().anyMatch(window -> window instanceof Popup popup && popup.isShowing()
                && content.getScene() != null && content.getScene().getWindow() == popup));
    }

    private static void mouse(Node target, EventType<MouseEvent> type) throws Exception {
        fx(() -> {
            Event.fireEvent(target, new MouseEvent(type, 3, 3, 3, 3, type == MouseEvent.MOUSE_PRESSED ? MouseButton.PRIMARY : MouseButton.NONE, 0,
                    false, false, false, false, false, false, false, false, false, false, null));
            return null;
        });
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
