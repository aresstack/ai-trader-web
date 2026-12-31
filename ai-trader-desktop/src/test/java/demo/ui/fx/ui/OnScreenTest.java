package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether anybody can see a node depends on everything around it, wherever it is moved. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class OnScreenTest {
    private final Pane node = new Pane();
    private final StackPane window = new StackPane(node);
    private final StackPane front = new StackPane(window);
    private final StackPane back = new StackPane();
    private final StackPane root = new StackPane(back, front);
    private final List<Boolean> told = new ArrayList<>();

    @Test void whatIsAroundItCanHideIt() throws Exception {
        onFx(() -> {
            assertFalse(OnScreen.seen(node), "without a window nobody sees it");
            assertFalse(OnScreen.hidden(node), "but nothing hides it either");
            new Scene(root);
            assertTrue(OnScreen.seen(node));
            front.setVisible(false);
            assertTrue(OnScreen.hidden(node));
            assertFalse(OnScreen.seen(node));
        });
    }

    @Test void tellsEveryTimeItComesAndGoes() throws Exception {
        onFx(() -> {
            new Scene(root);
            OnScreen watched = OnScreen.follow(node, told::add);
            front.setVisible(false);
            window.setVisible(false);
            assertEquals(List.of(false), told, "hidden twice is hidden once");
            front.setVisible(true);
            assertEquals(List.of(false), told, "its own window is still folded");
            window.setVisible(true);
            assertEquals(List.of(false, true), told);
            watched.close();
            front.setVisible(false);
            assertEquals(List.of(false, true), told, "nothing more after the end");
        });
    }

    @Test void whatIsAskedForOutOfSightIsDoneOnceWhenItIsSeen() throws Exception {
        onFx(() -> {
            WhenSeen writing = new WhenSeen(node, () -> told.add(true));
            writing.run();
            assertEquals(List.of(), told, "in no window yet");
            new Scene(root);
            assertEquals(List.of(true), told);
            writing.run();
            assertEquals(List.of(true, true), told, "at once while it is seen");
            front.setVisible(false);
            writing.run();
            writing.run();
            assertEquals(2, told.size());
            front.setVisible(true);
            assertEquals(3, told.size(), "asked twice, done once");
            front.setVisible(false);
            front.setVisible(true);
            assertEquals(3, told.size(), "nothing new, nothing to do");
            front.setVisible(false);
            writing.run();
            writing.forget();
            front.setVisible(true);
            assertEquals(3, told.size(), "closed meanwhile");
        });
    }

    @Test void followsItToAnotherPlace() throws Exception {
        onFx(() -> {
            new Scene(root);
            back.setVisible(false);
            OnScreen.follow(node, told::add);
            front.getChildren().remove(window);
            assertEquals(List.of(false), told, "taken out of the window");
            back.getChildren().add(window);
            assertEquals(List.of(false), told, "its new place is in the background");
            front.setVisible(false);
            front.setVisible(true);
            assertEquals(List.of(false), told, "the old place has nothing to do with it any more");
            back.setVisible(true);
            assertEquals(List.of(false, true), told);
        });
    }

    private static void onFx(Runnable steps) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        FutureTask<Void> task = new FutureTask<>(steps, null);
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
